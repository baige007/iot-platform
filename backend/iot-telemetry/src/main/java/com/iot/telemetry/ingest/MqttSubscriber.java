package com.iot.telemetry.ingest;

import com.iot.telemetry.config.MqttProperties;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MQTT 订阅端：把设备上报搬进 {@link IngestService}。
 *
 * <h3>三个必须做对的细节</h3>
 * <ol>
 *   <li><b>{@code cleanSession = true} + 重连后重新订阅</b>。
 *       用 cleanSession=true 时 Broker 不保留会话，重连后订阅关系全部失效；
 *       如果只在启动时 subscribe 一次，断网重连后服务看起来一切正常，
 *       但<b>再也收不到任何消息</b>——这类故障在监控上看就是「数据曲线莫名停了」。
 *       所以订阅动作放在 {@code connectComplete} 回调里，首次连接和每次重连都会执行。</li>
 *   <li><b>回调里不直接写库</b>。Paho 的回调线程只有一条，
 *       在它上面做 JDBC 会阻塞后续消息的确认，反过来把 Broker 的推送窗口压死。
 *       这里只把任务丢进队列，由独立线程池处理。</li>
 *   <li><b>队列满了用 CallerRunsPolicy</b>。宁可让回调线程自己跑（形成背压，
 *       让 Broker 少推一点），也不静默丢弃——数据丢了是查不回来的。</li>
 * </ol>
 *
 * @author iot-platform
 */
@Component
public class MqttSubscriber {

    private static final Logger log = LoggerFactory.getLogger(MqttSubscriber.class);

    /** 队列长度：按每秒 500 条、允许积压 40 秒估算 */
    private static final int QUEUE_CAPACITY = 20000;

    private final MqttProperties properties;

    private final IngestService ingestService;

    private final AtomicLong received = new AtomicLong();

    private volatile MqttClient client;

    /**
     * 处理线程池。
     *
     * <p>2 个线程就够：单条消息的处理是「一次批量 insert + 一次 update + 规则判断」，
     * 毫秒级。线程再多只会让 MySQL 连接池成为新的瓶颈。
     */
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(
            2, 2, 60, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(QUEUE_CAPACITY),
            r -> {
                Thread t = new Thread(r, "ingest-worker");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.CallerRunsPolicy());

    public MqttSubscriber(MqttProperties properties, IngestService ingestService) {
        this.properties = properties;
        this.ingestService = ingestService;
    }

    /**
     * 保持连接。
     *
     * <p>用定时任务而不是「启动时连一次、失败就抛异常退出」：
     * 本机开发时 EMQX 可能比服务晚起来几秒，直接退出会让人以为代码有问题。
     * 定时重试的另一个好处是 Broker 挂掉再恢复后能自己接上。
     */
    @Scheduled(fixedDelay = 15000, initialDelay = 1000)
    public void ensureConnected() {
        if (client != null && client.isConnected()) {
            return;
        }
        try {
            if (client == null) {
                client = new MqttClient(properties.getBrokerUrl(), properties.getClientId(), new MemoryPersistence());
                client.setCallback(callback());
            }
            MqttConnectOptions options = new MqttConnectOptions();
            options.setCleanSession(true);
            options.setAutomaticReconnect(true);
            options.setConnectionTimeout(properties.getConnectTimeoutSeconds());
            options.setKeepAliveInterval(properties.getKeepAliveSeconds());
            client.connect(options);
            // 首连也会走 connectComplete，订阅在那里统一处理
        } catch (Exception e) {
            log.warn("MQTT 连接失败（15 秒后重试）：{}", e.getMessage());
        }
    }

    private MqttCallbackExtended callback() {
        return new MqttCallbackExtended() {

            @Override
            public void connectComplete(boolean reconnect, String serverURI) {
                // 首次连接与每次重连都会进来，订阅必须放在这里
                try {
                    client.subscribe(properties.getTopic(), properties.getQos());
                    log.info("MQTT {} 成功，已订阅 {}（QoS {}）",
                            reconnect ? "重连" : "连接", properties.getTopic(), properties.getQos());
                } catch (Exception e) {
                    log.error("订阅 {} 失败：{}", properties.getTopic(), e.getMessage());
                }
            }

            @Override
            public void connectionLost(Throwable cause) {
                log.warn("MQTT 连接断开：{}", cause == null ? "未知原因" : cause.getMessage());
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                received.incrementAndGet();
                String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
                worker.execute(() -> handle(topic, payload));
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
                // 只订阅不发布，无需处理
            }
        };
    }

    /**
     * 主题解析：{@code iot/{deviceNo}/telemetry}。
     *
     * <p>设备编号从主题里取而不放在报文里，是 MQTT 的常规做法：
     * 主题可被 Broker 的 ACL 精确控制（每台设备只能往自己的主题发），
     * 报文里的编号是可以伪造的。
     */
    private void handle(String topic, String payload) {
        try {
            String[] parts = topic.split("/");
            if (parts.length < 2) {
                log.warn("主题格式不支持：{}", topic);
                return;
            }
            String deviceNo = parts[1];
            ingestService.ingest(deviceNo, payload, null);
        } catch (Exception e) {
            // 单条消息处理失败不能影响后续消息，异常必须在这里兜住
            log.error("处理上报失败 topic={}：{}", topic, e.getMessage(), e);
        }
    }

    public boolean isConnected() {
        return client != null && client.isConnected();
    }

    public String brokerUrl() {
        return properties.getBrokerUrl();
    }

    public long receivedCount() {
        return received.get();
    }

    public int queueSize() {
        return worker.getQueue().size();
    }

    @PreDestroy
    public void shutdown() {
        worker.shutdown();
        try {
            if (client != null) {
                if (client.isConnected()) {
                    client.disconnect();
                }
                client.close();
            }
        } catch (Exception e) {
            log.warn("关闭 MQTT 连接时出错：{}", e.getMessage());
        }
    }
}

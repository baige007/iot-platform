package com.iot.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 设备模拟器：按台账里真实存在的设备生成上报数据。
 *
 * <h3>关于 MQTT 连接数（本轮重构的重点）</h3>
 * 早期版本整个模拟器只有<b>一个</b> {@link MqttClient}，10 台设备共用这一条连接，
 * 只是发布时换成各自的 {@code iot/{deviceNo}/telemetry} 主题。
 * 业务上「数据是对的」，但在 Broker 眼里只有 1 个客户端：
 * <b>主题多 ≠ 连接多；消息多 ≠ 连接多</b>。EMQX 面板的「在线连接数」统计的是
 * 活着的 MQTT 链路数量，不是被模拟出来的设备台数。
 *
 * <p>现在改成<b>每台设备一条独立长连接</b>：
 * <ul>
 *   <li>ClientID = {@code sim.client-id-prefix} + {@code deviceNo}，全局唯一，
 *       而且在 EMQX 客户端列表里能直接看出是哪台设备。MQTT 不允许两个客户端共用
 *       同一个 ID，共用会被互相顶下线、永远只剩一条 —— 这是「连接数只有 1」最常见的原因。</li>
 *   <li>每条连接独立 {@code connect()}、独立 {@code MemoryPersistence}、独立 keepalive，
 *       进程存活期间一直保持长连，不「连上就断」。</li>
 *   <li>断线由 {@link #ensureConnections()} 每 15 秒统一检查并重建连接，
 *       不启用 Paho 的 {@code automaticReconnect}，避免两套重连逻辑互相打架。</li>
 * </ul>
 * 于是 EMQX 上的连接数 = 10 台模拟设备 + 1 个 {@code iot-telemetry-ingest-1} 订阅端
 * = <b>11</b>。面板不会只显示 10，因为后端接入服务本身也是一个 MQTT 客户端。
 * 若只想数设备，在「客户端列表」里按 {@code iot-simulator-*} 过滤即可。
 *
 * <h3>为什么从数据库读设备而不是写死一批</h3>
 * 写死的话，设备台账一改（改名、加设备、删设备），模拟器就和系统对不上了，
 * 上报会因为「设备未登记」被接入服务整条丢弃，而界面上只表现为「数据不动了」。
 * 从 {@code dev_device.last_metrics} 里读字段码，还能自动跟随物模型变化：
 * 给某台设备加了新指标，模拟器下一轮就会带上它。
 *
 * <h3>为什么要有「异常注入」</h3>
 * 纯正常数据跑一天也见不到一条告警，规则引擎和报警管理页就等于没被验证过。
 * 这里按概率把某个指标推到阈值之外并保持若干轮，既能让告警真的产生，
 * 又能验证「持续时长」过滤是否生效（只越界一轮不该告警）。
 *
 * @author iot-platform
 */
@Component
public class DeviceSimulator {

    private static final Logger log = LoggerFactory.getLogger(DeviceSimulator.class);

    /** 与订阅端保持一致：QoS 1 = 至少一次 */
    private static final int QOS = 1;

    /** 连接守护周期（秒）：断线后最多等这么久会被重新拨上 */
    private static final int RECONNECT_CHECK_SECONDS = 15;

    private final JdbcTemplate jdbc;

    private final SimProperties properties;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Random random = new Random();

    private final List<SimDevice> devices = new ArrayList<>();

    private final AtomicLong publishedMessages = new AtomicLong();

    private final AtomicLong injectedFaults = new AtomicLong();

    private ScheduledExecutorService scheduler;

    private long tickCount;

    public DeviceSimulator(JdbcTemplate jdbc, SimProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @PostConstruct
    void init() throws Exception {
        loadDevices();
        connectAll();
        if (properties.isOnce()) {
            // 联调用：发一轮、等落库、退出
            tick();
            log.info("--sim.once 已上报一轮，退出");
            close();
            System.exit(0);
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "simulator");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(this::safeTick, 0, properties.getIntervalSeconds(), TimeUnit.SECONDS);
        // 连接守护与上报共用同一个单线程调度器：两条任务串行执行，互不影响
        scheduler.scheduleAtFixedRate(this::safeEnsureConnections,
                RECONNECT_CHECK_SECONDS, RECONNECT_CHECK_SECONDS, TimeUnit.SECONDS);
        log.info("模拟器已启动：{} 台设备 / {} 条独立 MQTT 长连接，每 {} 秒一轮，异常注入概率 {}",
                devices.size(), connectedCount(), properties.getIntervalSeconds(), properties.getFaultRate());
    }

    /* ==================== 初始化与连接 ==================== */

    private void loadDevices() {
        String filter = properties.getDeviceNos() == null ? "" : properties.getDeviceNos().trim();
        StringBuilder sql = new StringBuilder(
                "SELECT device_no, last_metrics FROM dev_device WHERE del_flag = 0");
        List<Object> args = new ArrayList<>();
        if (!filter.isEmpty()) {
            String[] nos = filter.split(",");
            List<String> placeholders = new ArrayList<>(nos.length);
            for (String no : nos) {
                placeholders.add("?");
                args.add(no.trim());
            }
            sql.append(" AND device_no IN (").append(String.join(",", placeholders)).append(")");
        }
        sql.append(" ORDER BY id");

        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> row : rows) {
            String deviceNo = String.valueOf(row.get("device_no"));
            String metricsJson = (String) row.get("last_metrics");
            devices.add(new SimDevice(deviceNo, parseMetrics(metricsJson)));
        }
        if (devices.isEmpty()) {
            throw new IllegalStateException("台账里没有可模拟的设备，请先确认 dev_device 有数据");
        }
    }

    /**
     * 从历史快照里取字段码，作为要模拟的指标集合。
     */
    private Map<String, BigDecimal> parseMetrics(String json) {
        Map<String, BigDecimal> metrics = new LinkedHashMap<>();
        if (json == null || json.isBlank()) {
            metrics.put("pressure", new BigDecimal("0.40"));
            metrics.put("battery", new BigDecimal("13.60"));
            metrics.put("signal", new BigDecimal("40"));
            return metrics;
        }
        try {
            Map<?, ?> raw = objectMapper.readValue(json, Map.class);
            for (Map.Entry<?, ?> e : raw.entrySet()) {
                String key = String.valueOf(e.getKey());
                Object v = e.getValue();
                if (v instanceof Number n) {
                    metrics.put(key, new BigDecimal(n.toString()));
                }
            }
        } catch (Exception e) {
            log.warn("设备快照解析失败，改用默认指标集：{}", e.getMessage());
            metrics.put("pressure", new BigDecimal("0.40"));
        }
        return metrics;
    }

    /**
     * 逐台建连。单台失败只记日志、不抛异常中断启动 —— 否则 EMQX 比模拟器晚起几秒
     * 就会让整个进程退出，剩下的连接守护也没机会跑起来。
     */
    private void connectAll() {
        log.info("正在为 {} 台设备建立独立 MQTT 连接到 {}", devices.size(), properties.getBrokerUrl());
        for (SimDevice d : devices) {
            connectDevice(d);
        }
        log.info("连接建立完成：{}/{} 条在线（clientId = {}-<deviceNo>）",
                connectedCount(), devices.size(), properties.getClientIdPrefix());
    }

    /**
     * 给一台设备建立/重建它自己的 MQTT 长连接。
     *
     * <p>ClientID 用设备编号而不是随机数：EMQX 客户端列表里能直接对上台账，
     * 排障时一眼看出哪台掉线了。代价是同一时刻只能跑一个模拟器实例 ——
     * 多开时用 {@code --sim.client-id-prefix=xxx} 换个前缀即可。
     */
    private void connectDevice(SimDevice d) {
        if (d.client != null && d.client.isConnected()) {
            return;
        }
        closeQuietly(d.client);
        d.client = null;

        String clientId = properties.getClientIdPrefix() + "-" + d.deviceNo;
        MqttClient c = null;
        try {
            c = new MqttClient(properties.getBrokerUrl(), clientId, new MemoryPersistence());
            MqttConnectOptions options = new MqttConnectOptions();
            options.setCleanSession(true);
            // 不启用 Paho 自带的自动重连：统一交给 ensureConnections，
            // 避免「内部重连线程」和「守护线程重建 client」同时动同一个对象
            options.setAutomaticReconnect(false);
            options.setConnectionTimeout(10);
            options.setKeepAliveInterval(properties.getKeepAliveSeconds());
            c.connect(options);
            d.client = c;
            log.info("  设备 {} 已连接（clientId={}）", d.deviceNo, clientId);
        } catch (Exception e) {
            closeQuietly(c);
            log.warn("  设备 {} 连接失败，{} 秒后重试：{}", d.deviceNo,
                    RECONNECT_CHECK_SECONDS, e.getMessage());
        }
    }

    /**
     * 连接守护：只要有一条链路断了就重建它。
     * 上报循环本身不会主动拨号，所以这一步是保证「10 条长连一直在」的关键。
     */
    private void ensureConnections() {
        int before = connectedCount();
        for (SimDevice d : devices) {
            if (d.client == null || !d.client.isConnected()) {
                connectDevice(d);
            }
        }
        int after = connectedCount();
        if (after != before) {
            log.info("MQTT 连接守护：在线 {}/{} 条", after, devices.size());
        }
    }

    /** 定时任务里抛异常会让后续调度被静默取消，必须兜住 */
    private void safeEnsureConnections() {
        try {
            ensureConnections();
        } catch (Exception e) {
            log.warn("连接守护本轮失败：{}", e.getMessage());
        }
    }

    private int connectedCount() {
        int n = 0;
        for (SimDevice d : devices) {
            if (d.client != null && d.client.isConnected()) {
                n++;
            }
        }
        return n;
    }

    /* ==================== 上报循环 ==================== */

    private void safeTick() {
        try {
            tick();
        } catch (Exception e) {
            // 单轮失败不能让调度器停掉：调度器一旦抛出异常，后续任务会被静默取消
            log.error("本轮上报失败：{}", e.getMessage());
        }
    }

    private void tick() {
        tickCount++;
        int published = 0;
        for (SimDevice device : devices) {
            try {
                advance(device);
                publish(device);
                published++;
            } catch (Exception e) {
                log.warn("设备 {} 上报失败：{}", device.deviceNo, e.getMessage());
            }
        }
        publishedMessages.addAndGet(published);

        // 每 12 轮打一条心跳日志，避免把控制台刷满
        if (tickCount % 12 == 1) {
            log.info("第 {} 轮：已上报 {} 台设备，累计 {} 条消息，在线连接 {}/{}，注入异常 {} 次",
                    tickCount, published, publishedMessages.get(), connectedCount(),
                    devices.size(), injectedFaults.get());
        }
    }

    /**
     * 推进一台设备的指标值。
     */
    private void advance(SimDevice device) {
        // 1) 先决定是否注入异常
        if (device.fault == null && random.nextDouble() < properties.getFaultRate()) {
            startFault(device);
        }

        for (Map.Entry<String, BigDecimal> entry : device.metrics.entrySet()) {
            String key = entry.getKey();
            if (MetricRules.DERIVED.contains(key) || MetricRules.ACCUMULATIVE.contains(key)) {
                continue;
            }
            // 异常期内该指标被钉在极端值上，其余指标照常游走
            if (device.fault != null && key.equals(device.fault.key)) {
                entry.setValue(device.fault.value);
            } else {
                entry.setValue(MetricRules.next(key, entry.getValue(), random));
            }
        }

        // 2) 累计流量按「瞬时流量 × 时长」累加，保证物理意义自洽
        BigDecimal flow = device.metrics.get("instantFlow");
        BigDecimal total = device.metrics.get("positiveTotal");
        if (flow != null && total != null) {
            BigDecimal increment = flow.multiply(BigDecimal.valueOf(properties.getIntervalSeconds()))
                    .divide(BigDecimal.valueOf(3600), 4, RoundingMode.HALF_UP);
            device.metrics.put("positiveTotal", total.add(increment).setScale(2, RoundingMode.HALF_UP));
        }

        // 3) 状态位由测量值推导，不能各自随机，否则会出现「压力 0.9 但超压标志为 0」
        if (device.metrics.containsKey("overPressure")) {
            BigDecimal p = device.metrics.get("pressure");
            device.metrics.put("overPressure", p != null && p.compareTo(new BigDecimal("0.80")) > 0
                    ? BigDecimal.ONE : BigDecimal.ZERO);
        }
        if (device.metrics.containsKey("underVoltage")) {
            BigDecimal b = device.metrics.get("battery");
            device.metrics.put("underVoltage", b != null && b.compareTo(new BigDecimal("11")) < 0
                    ? BigDecimal.ONE : BigDecimal.ZERO);
        }

        // 4) 异常到期的清理
        if (device.fault != null) {
            device.fault.remaining--;
            if (device.fault.remaining <= 0) {
                log.info("设备 {} 的异常（{}={}）结束，恢复正常", device.deviceNo,
                        device.fault.key, device.fault.value);
                device.fault = null;
            }
        }
    }

    /**
     * 选定一个「有规则盯着」的指标，推到阈值之外。
     */
    private void startFault(SimDevice device) {
        List<String> candidates = new ArrayList<>();
        for (String key : device.metrics.keySet()) {
            if (MetricRules.extreme(key) != null) {
                candidates.add(key);
            }
        }
        if (candidates.isEmpty()) {
            return;
        }
        String key = candidates.get(random.nextInt(candidates.size()));
        device.fault = new Fault(key, MetricRules.extreme(key), properties.getFaultTicks());
        injectedFaults.incrementAndGet();
        log.warn("设备 {} 注入异常：{} = {}（持续 {} 轮）",
                device.deviceNo, key, device.fault.value, properties.getFaultTicks());
    }

    /**
     * 用这台设备<b>自己的</b>连接发布到自己的主题。
     * 若连接未就绪就抛错，由 tick 的兜底记日志，连接守护会在下一轮把它拨回来。
     */
    private void publish(SimDevice device) throws Exception {
        MqttClient c = device.client;
        if (c == null || !c.isConnected()) {
            throw new IllegalStateException("MQTT 连接未就绪");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ts", System.currentTimeMillis());
        payload.put("metrics", device.metrics);

        String topic = "iot/" + device.deviceNo + "/telemetry";
        byte[] body = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
        c.publish(topic, body, QOS, false);
    }

    @PreDestroy
    public void close() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        for (SimDevice d : devices) {
            closeQuietly(d.client);
            d.client = null;
        }
        log.info("模拟器已关闭，{} 条 MQTT 连接全部断开", devices.size());
    }

    private void closeQuietly(MqttClient c) {
        if (c == null) {
            return;
        }
        try {
            if (c.isConnected()) {
                c.disconnect();
            }
        } catch (Exception ignored) {
            // 退出时断开失败无需处理
        }
        try {
            c.close();
        } catch (Exception ignored) {
            // 释放资源失败也无需中断关闭流程
        }
    }

    /* ==================== 内部类型 ==================== */

    /**
     * 一台被模拟的设备 —— 关键是它<b>独占一条 MQTT 连接</b>。
     */
    private static final class SimDevice {

        private final String deviceNo;

        private final Map<String, BigDecimal> metrics;

        private Fault fault;

        /** 每台设备一个 MqttClient，不再全进程共用一个 */
        private MqttClient client;

        private SimDevice(String deviceNo, Map<String, BigDecimal> metrics) {
            this.deviceNo = deviceNo;
            this.metrics = metrics;
        }
    }

    /**
     * 进行中的异常注入。
     */
    private static final class Fault {

        private final String key;

        private final BigDecimal value;

        private int remaining;

        private Fault(String key, BigDecimal value, int remaining) {
            this.key = key;
            this.value = value;
            this.remaining = remaining;
        }
    }
}

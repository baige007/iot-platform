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
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 设备模拟器：按台账里真实存在的设备生成上报数据。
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

    private final JdbcTemplate jdbc;

    private final SimProperties properties;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Random random = new Random();

    private final List<SimDevice> devices = new ArrayList<>();

    private final AtomicLong publishedMessages = new AtomicLong();

    private final AtomicLong injectedFaults = new AtomicLong();

    private MqttClient client;

    private ScheduledExecutorService scheduler;

    private long tickCount;

    public DeviceSimulator(JdbcTemplate jdbc, SimProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @PostConstruct
    void init() throws Exception {
        loadDevices();
        connect();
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
        log.info("模拟器已启动：{} 台设备，每 {} 秒一轮，异常注入概率 {}",
                devices.size(), properties.getIntervalSeconds(), properties.getFaultRate());
    }

    /* ==================== 初始化 ==================== */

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

    private void connect() throws Exception {
        String clientId = properties.getClientIdPrefix() + "-" + UUID.randomUUID().toString().substring(0, 8);
        client = new MqttClient(properties.getBrokerUrl(), clientId, new MemoryPersistence());
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setConnectionTimeout(10);
        options.setKeepAliveInterval(30);
        client.connect(options);
        log.info("已连接 MQTT {}（clientId={}）", properties.getBrokerUrl(), clientId);

        for (SimDevice d : devices) {
            log.info("  模拟设备 {}（{} 个指标：{}）", d.deviceNo,
                    d.metrics.size(), String.join(",", d.metrics.keySet()));
        }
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
            log.info("第 {} 轮：已上报 {} 台设备，累计 {} 条消息，注入异常 {} 次",
                    tickCount, published, publishedMessages.get(), injectedFaults.get());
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

    private void publish(SimDevice device) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ts", System.currentTimeMillis());
        payload.put("metrics", device.metrics);

        String topic = "iot/" + device.deviceNo + "/telemetry";
        byte[] body = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
        client.publish(topic, body, 1, false);
    }

    @PreDestroy
    public void close() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        try {
            if (client != null && client.isConnected()) {
                client.disconnect();
            }
        } catch (Exception ignored) {
            // 退出时断开失败无需处理
        }
    }

    /* ==================== 内部类型 ==================== */

    /**
     * 一台被模拟的设备。
     */
    private static final class SimDevice {

        private final String deviceNo;

        private final Map<String, BigDecimal> metrics;

        private Fault fault;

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

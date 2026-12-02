package com.iot.telemetry.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iot.common.constant.RedisKeys;
import com.iot.telemetry.config.IngestProperties;
import com.iot.telemetry.domain.IngestDomain.AlarmRow;
import com.iot.telemetry.domain.IngestDomain.DeviceBrief;
import com.iot.telemetry.domain.IngestDomain.IngestResult;
import com.iot.telemetry.domain.IngestDomain.MetricPoint;
import com.iot.telemetry.mapper.IngestDeviceMapper;
import com.iot.telemetry.mapper.RuleMapper;
import com.iot.telemetry.mapper.TelemetryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 上报入库：一条 MQTT 消息进来之后的全部动作。
 *
 * <h3>处理顺序为什么是这样</h3>
 * <pre>
 *   解析 → 认设备 → 写时序 → 更新快照 → 置在线 → 判规则 → 写告警
 * </pre>
 * 时序数据先落库、告警后写：万一规则判断抛异常，至少原始数据还在，
 * 可以事后用离线脚本补算告警。反过来先写告警再写时序，一旦时序写失败，
 * 就会出现「有告警但查不到当时的数值」——这条告警等于废了。
 *
 * <h3>事务边界</h3>
 * 这里<b>不加 @Transactional</b>：一条上报写 1 次时序 + 1 次设备快照，
 * 两次写之间没有强一致要求（快照丢了下次上报会覆盖），
 * 而给每秒几百条的热路径套事务，连接池会先被打满。
 *
 * @author iot-platform
 */
@Service
public class IngestService {

    private static final Logger log = LoggerFactory.getLogger(IngestService.class);

    /** 指标快照在 Redis 里的存活时间：比离线判定阈值长一些，避免设备刚掉线就查不到最后值 */
    private static final Duration SNAPSHOT_TTL = Duration.ofMinutes(30);

    private final DeviceRegistry registry;

    private final TelemetryMapper telemetryMapper;

    private final IngestDeviceMapper deviceMapper;

    private final RuleMapper ruleMapper;

    private final RuleEngine ruleEngine;

    private final StringRedisTemplate redis;

    private final ObjectMapper objectMapper;

    private final IngestProperties properties;

    /* 运行时计数，供 /stats 接口展示，让「接入是不是真的在跑」一眼可见 */
    private final AtomicLong acceptedMessages = new AtomicLong();

    private final AtomicLong droppedMessages = new AtomicLong();

    private final AtomicLong insertedPoints = new AtomicLong();

    private final AtomicLong generatedAlarms = new AtomicLong();

    private volatile LocalDateTime lastIngestAt;

    public IngestService(DeviceRegistry registry,
                         TelemetryMapper telemetryMapper,
                         IngestDeviceMapper deviceMapper,
                         RuleMapper ruleMapper,
                         RuleEngine ruleEngine,
                         StringRedisTemplate redis,
                         ObjectMapper objectMapper,
                         IngestProperties properties) {
        this.registry = registry;
        this.telemetryMapper = telemetryMapper;
        this.deviceMapper = deviceMapper;
        this.ruleMapper = ruleMapper;
        this.ruleEngine = ruleEngine;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /**
     * 处理一条上报。
     *
     * @param deviceNo 主题里解析出的设备编号
     * @param payload  JSON 报文
     * @param clientIp 来源 IP，仅用于日志排查
     */
    public IngestResult ingest(String deviceNo, String payload, String clientIp) {
        DeviceBrief device = registry.byNo(deviceNo);
        if (device == null) {
            droppedMessages.incrementAndGet();
            log.warn("丢弃上报：设备 {} 不在台账中（client={}）", deviceNo, clientIp);
            return IngestResult.drop("设备未登记");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (Exception e) {
            droppedMessages.incrementAndGet();
            log.warn("丢弃上报：报文不是合法 JSON，设备={} 内容={}", deviceNo, abbreviate(payload));
            return IngestResult.drop("报文非法");
        }

        LocalDateTime occurAt = resolveTime(root);
        Map<String, BigDecimal> metrics = parseMetrics(root);
        if (metrics.isEmpty()) {
            droppedMessages.incrementAndGet();
            log.warn("丢弃上报：报文里没有可用的数值指标，设备={}", deviceNo);
            return IngestResult.drop("无有效指标");
        }

        List<MetricPoint> points = new ArrayList<>(metrics.size());
        metrics.forEach((k, v) -> points.add(new MetricPoint(k, v, 0)));
        telemetryMapper.insertBatch(device.getId(), occurAt, points);

        String snapshot = toJson(metrics);
        deviceMapper.touch(device.getId(), snapshot, occurAt);
        cacheSnapshot(device, snapshot);

        // 从「非在线」变成「在线」时写一条上下线流水，用于追溯设备什么时候上线
        if (device.getStatus() == null || device.getStatus() != 1) {
            deviceMapper.insertOnlineLog(device.getId(), 1, LocalDateTime.now(), clientIp, null);
            device.setStatus(1);
            log.info("设备上线 {}（{}）", deviceNo, clientIp);
        }
        device.setLastMetrics(snapshot);

        List<AlarmRow> alarms = ruleEngine.evaluate(device, metrics, occurAt);
        for (AlarmRow alarm : alarms) {
            ruleMapper.insertAlarm(alarm);
        }

        acceptedMessages.incrementAndGet();
        insertedPoints.addAndGet(points.size());
        generatedAlarms.addAndGet(alarms.size());
        lastIngestAt = LocalDateTime.now();

        return IngestResult.ok(points.size(), alarms.size());
    }

    /* ==================== 解析 ==================== */

    /**
     * 取采集时间。
     *
     * <p>优先用报文里的 {@code ts}（epoch 毫秒）——现场设备断网后会本地缓存一批数据，
     * 恢复连接时补传，用入库时间会把这批数据全挤在恢复的那一秒，曲线直接失真。
     *
     * <p>同时挡住了「设备时钟跑到 2035 年」的情况：与服务器时间相差超过 5 分钟就改用当前时间，
     * 否则一条错误的时间戳会把分区表写进未来分区，查询时怎么都查不到。
     */
    private LocalDateTime resolveTime(JsonNode root) {
        JsonNode tsNode = root.get("ts");
        if (tsNode != null && tsNode.isNumber()) {
            long millis = tsNode.asLong();
            LocalDateTime t = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault());
            LocalDateTime now = LocalDateTime.now();
            if (t.isAfter(now.plusMinutes(5)) || t.isBefore(now.minusDays(30))) {
                log.warn("报文时间 {} 与服务器时间偏差过大，已改用当前时间", t);
                return now;
            }
            return t;
        }
        return LocalDateTime.now();
    }

    /**
     * 提取数值指标。
     *
     * <p>兼容两种报文形状：
     * <pre>
     *   {"ts":1764490000000,"metrics":{"pressure":0.42,"battery":13.6}}   // 推荐
     *   {"pressure":0.42,"battery":13.6}                                   // 扁平
     * </pre>
     * 现场模组厂商各有各的习惯，接入层容忍这两种形状，比要求每家电厂改固件现实得多。
     *
     * <p>布尔值转 1/0：不少模组把 {@code vibration} 报成 true/false，
     * 而时序表的值是 decimal，不转换会整条丢进异常分支。
     */
    private Map<String, BigDecimal> parseMetrics(JsonNode root) {
        JsonNode node = root.has("metrics") && root.get("metrics").isObject() ? root.get("metrics") : root;
        Map<String, BigDecimal> metrics = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> {
            String key = entry.getKey();
            // ts 是报文元数据，不是指标
            if ("ts".equals(key) || "metrics".equals(key)) {
                return;
            }
            if (metrics.size() >= properties.getMaxMetricsPerMessage()) {
                return;
            }
            JsonNode v = entry.getValue();
            if (v == null || v.isNull()) {
                return;
            }
            if (v.isNumber()) {
                metrics.put(key, v.decimalValue());
            } else if (v.isBoolean()) {
                metrics.put(key, v.asBoolean() ? BigDecimal.ONE : BigDecimal.ZERO);
            }
            // 字符串等其他类型直接忽略：指标是测量值，文本没有入库意义
        });
        return metrics;
    }

    /* ==================== 缓存 ==================== */

    /**
     * 把最新快照写进 Redis，供地图气泡与设备列表直接读，避免回查时序表。
     */
    private void cacheSnapshot(DeviceBrief device, String snapshot) {
        try {
            redis.opsForValue().set(RedisKeys.deviceSnapshot(device.getId()), snapshot, SNAPSHOT_TTL);
            redis.opsForValue().set(RedisKeys.deviceOnline(device.getId()), "1",
                    Duration.ofSeconds(properties.getOfflineAfterSeconds()));
        } catch (Exception e) {
            // 缓存写失败不影响入库，只是这一轮地图气泡可能显示旧值
            log.warn("设备快照写缓存失败 id={}：{}", device.getId(), e.getMessage());
        }
    }

    private String toJson(Map<String, BigDecimal> metrics) {
        try {
            return objectMapper.writeValueAsString(metrics);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 120 ? text : text.substring(0, 120) + "…";
    }

    /* ==================== 统计 ==================== */

    public long acceptedMessages() {
        return acceptedMessages.get();
    }

    public long droppedMessages() {
        return droppedMessages.get();
    }

    public long insertedPoints() {
        return insertedPoints.get();
    }

    public long generatedAlarms() {
        return generatedAlarms.get();
    }

    public LocalDateTime lastIngestAt() {
        return lastIngestAt;
    }
}

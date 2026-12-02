package com.iot.telemetry.ingest;

import com.iot.common.constant.RedisKeys;
import com.iot.telemetry.domain.IngestDomain.AlarmRow;
import com.iot.telemetry.domain.IngestDomain.DeviceBrief;
import com.iot.telemetry.domain.IngestDomain.RuleRow;
import com.iot.telemetry.mapper.RuleMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 规则引擎：判断一次上报是否触发告警。
 *
 * <h3>三层过滤，缺一层都会导致告警风暴或漏报</h3>
 * <ol>
 *   <li><b>阈值</b>：{@code GT / LT / EQ} 与规则里的 threshold 比较；</li>
 *   <li><b>持续时长</b>：{@code duration_seconds}。规则要求「连续超阈值 60 秒」时，
 *       第一次越界只记录起点、不告警——否则传感器一次抖动就报一条，
 *       运维第二天就会把告警全关掉；</li>
 *   <li><b>静默期</b>：{@code silence_minutes}。同一设备同一规则在静默期内不重复报，
 *       但设备真的持续异常时，静默期一过会再报一条，不会「报一次就永远哑掉」。</li>
 * </ol>
 *
 * <h3>为什么状态放 Redis 而不是内存 Map</h3>
 * 「第一次越界时间」是跨消息的状态。接入服务一旦扩成多实例，
 * 两条相邻消息可能落在不同实例上，内存态会让「连续 60 秒」永远凑不满。
 * 放 Redis 后多实例共享同一份判断，也顺带获得了「服务重启状态不丢」。
 *
 * @author iot-platform
 */
@Component
public class RuleEngine {

    private static final Logger log = LoggerFactory.getLogger(RuleEngine.class);

    /**
     * 「越界起点」的兜底有效期。
     *
     * <p>设备一旦停止上报，这个 key 就再也没有机会被删除；
     * 给个 6 小时的 TTL，避免长期运行后 Redis 里堆满僵尸 key。
     */
    private static final Duration BREACH_TTL = Duration.ofHours(6);

    private final RuleMapper ruleMapper;

    private final StringRedisTemplate redis;

    /** 规则全量缓存，30 秒刷新一次：改完阈值最迟半分钟生效 */
    private volatile List<RuleRow> rules = List.of();

    public RuleEngine(RuleMapper ruleMapper, StringRedisTemplate redis) {
        this.ruleMapper = ruleMapper;
        this.redis = redis;
    }

    @PostConstruct
    public void init() {
        refreshRules();
    }

    @Scheduled(fixedDelay = 30000, initialDelay = 30000)
    public void refreshRules() {
        try {
            List<RuleRow> loaded = ruleMapper.selectEnabled();
            this.rules = loaded;
            log.info("告警规则已加载，共 {} 条", loaded.size());
        } catch (Exception e) {
            log.error("告警规则加载失败，继续使用旧规则：{}", e.getMessage());
        }
    }

    /**
     * 判断一次上报会触发哪些告警。
     *
     * @param device  设备档案
     * @param metrics 本次上报的指标
     * @param occurAt 采集时间，作为告警的发生时间（不是入库时间）
     * @return 待落库的告警列表，可能为空
     */
    public List<AlarmRow> evaluate(DeviceBrief device, Map<String, BigDecimal> metrics, LocalDateTime occurAt) {
        // 撤防期间不产生告警：布防/撤防是业务开关，施工检修时撤防就是为了别被报警电话打爆
        if (device.getArmStatus() != null && device.getArmStatus() == 0) {
            return List.of();
        }

        List<AlarmRow> fired = new ArrayList<>();
        long nowEpoch = Instant.now().getEpochSecond();

        for (RuleRow rule : rules) {
            // deviceTypeId 为空表示「对所有上报了该指标的类型生效」
            if (rule.getDeviceTypeId() != null && !rule.getDeviceTypeId().equals(device.getTypeId())) {
                continue;
            }
            BigDecimal value = metrics.get(rule.getMetricKey());
            if (value == null) {
                continue;
            }

            String breachKey = RedisKeys.alarmBreach(device.getId(), rule.getId());
            String silenceKey = RedisKeys.alarmSilence(device.getId(), rule.getId());

            if (!breach(value, rule)) {
                // 回到正常区间：清掉越界起点，下次要重新累计时长
                redis.delete(breachKey);
                continue;
            }

            // 静默期内不再报，但保留 breach 起点：静默结束后若仍异常，能立刻再报一条
            if (Boolean.TRUE.equals(redis.hasKey(silenceKey))) {
                continue;
            }

            if (rule.getDurationSeconds() > 0) {
                String first = redis.opsForValue().get(breachKey);
                if (first == null) {
                    redis.opsForValue().set(breachKey, String.valueOf(nowEpoch), BREACH_TTL);
                    log.debug("设备 {} 规则「{}」开始越界计时", device.getDeviceNo(), rule.getRuleName());
                    continue;
                }
                long elapsed = nowEpoch - parseLong(first, nowEpoch);
                if (elapsed < rule.getDurationSeconds()) {
                    continue;
                }
            }

            // 真正触发
            redis.delete(breachKey);
            if (rule.getSilenceMinutes() > 0) {
                redis.opsForValue().set(silenceKey, "1", Duration.ofMinutes(rule.getSilenceMinutes()));
            }

            AlarmRow alarm = new AlarmRow();
            alarm.setDeviceId(device.getId());
            alarm.setDeviceNo(device.getDeviceNo());
            alarm.setRuleId(rule.getId());
            alarm.setMetricKey(rule.getMetricKey());
            alarm.setMetricValue(value);
            alarm.setThreshold(rule.getThreshold());
            alarm.setLevel(rule.getLevel());
            alarm.setOccurTime(occurAt);
            fired.add(alarm);

            log.warn("告警触发 设备={} 规则={} {}={} 阈值{}{}",
                    device.getDeviceNo(), rule.getRuleName(), rule.getMetricKey(),
                    value, rule.getCompareOp(), rule.getThreshold());
        }
        return fired;
    }

    /**
     * 阈值比较。
     *
     * <p>未知运算符返回 false 而不是抛异常：一条规则配错不该让整条接入链路挂掉，
     * 但不告警本身就是异常，所以要打日志。
     */
    private boolean breach(BigDecimal value, RuleRow rule) {
        BigDecimal threshold = rule.getThreshold();
        if (threshold == null) {
            return false;
        }
        int cmp = value.compareTo(threshold);
        return switch (rule.getCompareOp() == null ? "GT" : rule.getCompareOp().toUpperCase()) {
            case "GT" -> cmp > 0;
            case "LT" -> cmp < 0;
            case "EQ" -> cmp == 0;
            case "GTE" -> cmp >= 0;
            case "LTE" -> cmp <= 0;
            default -> {
                log.warn("规则 {} 的运算符「{}」不支持，已跳过", rule.getId(), rule.getCompareOp());
                yield false;
            }
        };
    }

    private long parseLong(String text, long fallback) {
        try {
            return Long.parseLong(text.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    /** 供接口展示：当前加载了多少条规则 */
    public int ruleCount() {
        return rules.size();
    }
}

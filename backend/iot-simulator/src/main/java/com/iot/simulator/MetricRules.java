package com.iot.simulator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 指标取值规则。
 *
 * <p>模拟器的价值不在于「随机数」，而在于生成的数值<b>像真的</b>：
 * 压力在 0.4 附近小幅游走、累计流量只增不减、电池缓慢掉电、信号强度忽高忽低。
 * 如果每个指标都是独立均匀随机，曲线画出来是一条噪点带，一眼就能看出是假数据。
 *
 * <p>实现上按字段码给「区间 + 步长」，字段码不认识时退化成「在初值附近 ±1% 抖动」——
 * 这样以后加了新指标也不用改代码，先能跑通，再按需要补精确模型。
 *
 * @author iot-platform
 */
final class MetricRules {

    private MetricRules() {
    }

    /**
     * 缓慢累计型指标：只增不减，由调用方按流量累加。
     */
    static final List<String> ACCUMULATIVE = List.of("positiveTotal");

    /**
     * 由其他指标推导出来的状态位，不独立生成。
     */
    static final List<String> DERIVED = List.of("overPressure", "underVoltage");

    /**
     * 生成下一个值。
     *
     * @param key  指标字段码
     * @param prev 上一个值，可能为 null（首次生成）
     */
    static BigDecimal next(String key, BigDecimal prev, Random rnd) {
        BigDecimal base = prev == null ? initial(key) : prev;
        return switch (key) {
            // 管网压力：0.02–0.95，每步最多 0.02
            case "pressure" -> walk(base, 0.02, 0.95, 0.02, rnd);
            // 换热站一/二次侧压力
            case "pressureIn" -> walk(base, 0.85, 1.20, 0.03, rnd);
            case "pressureOut" -> walk(base, 0.60, 0.95, 0.03, rnd);
            // 瞬时流量
            case "instantFlow" -> walk(base, 0, 80, 1.5, rnd);
            // 累计流量只增不减，这里返回原值，增量由 DeviceSimulator 按流量算
            case "positiveTotal" -> base;
            case "reverseTotal" -> BigDecimal.ZERO;
            // 供热温度：供回水温差要合理，这里只保证在 60–95 之间游走
            case "temperature" -> walk(base, 60, 95, 0.4, rnd);
            // 液位
            case "level" -> walk(base, 0.30, 2.80, 0.04, rnd);
            // 电池：正常设备缓慢掉电；低于阈值的会在 10.2–11.3 之间游走
            // （跨过 11 这条线），模拟「换了电池/充上电后恢复」。
            // 如果让低位设备永远停在 10.x，跑几个小时之后所有设备都会欠压，
            // 曲线和告警都会失真——恢复过程本身就是规则验证的一部分。
            case "battery" -> base.compareTo(BigDecimal.valueOf(11)) < 0
                    ? walk(base, 10.20, 11.30, 0.02, rnd)
                    : walk(base, 11.50, 13.90, 0.01, rnd);
            // 信号强度 dBm，负值但库里存的是正值形式，这里用 15–60 表示强度等级
            case "signal" -> walk(base, 12, 60, 2, rnd);
            case "tilt" -> walk(base, 0, 2, 0.10, rnd);
            case "vibration" -> BigDecimal.ZERO;
            case "gasConcentration" -> walk(base, 0, 2, 0.15, rnd);
            case "humidity" -> walk(base, 30, 80, 1.0, rnd);
            case "co2" -> walk(base, 400, 1200, 15, rnd);
            // 未知字段：在初值附近 1% 抖动
            default -> walk(base, base.multiply(new BigDecimal("0.9")),
                    base.multiply(new BigDecimal("1.1")).max(base.add(BigDecimal.ONE)),
                    base.abs().multiply(new BigDecimal("0.01")).max(new BigDecimal("0.01")), rnd);
        };
    }

    /**
     * 异常注入用的极端值。
     *
     * <p>只对「有规则盯着」的几个指标定义，其余返回 null 表示这类指标不参与故障注入。
     */
    static BigDecimal extreme(String key) {
        return switch (key) {
            // 低于 0.10 会触发「管网压力低于下限」
            case "pressure" -> new BigDecimal("0.05");
            // 低于 11 会触发「电池欠压」
            case "battery" -> new BigDecimal("10.20");
            // 高于 0.80 会触发「管网压力超上限」
            case "pressureOut" -> new BigDecimal("0.92");
            case "level" -> new BigDecimal("2.75");
            default -> null;
        };
    }

    /**
     * 首次出现的字段给一个像样的初值，避免从 0 开始慢慢爬。
     */
    private static BigDecimal initial(String key) {
        return switch (key) {
            case "pressure" -> new BigDecimal("0.42");
            case "pressureIn" -> new BigDecimal("1.02");
            case "pressureOut" -> new BigDecimal("0.78");
            case "instantFlow" -> new BigDecimal("20");
            case "positiveTotal" -> new BigDecimal("30000");
            case "temperature" -> new BigDecimal("78");
            case "level" -> new BigDecimal("1.20");
            case "battery" -> new BigDecimal("13.60");
            case "signal" -> new BigDecimal("40");
            default -> BigDecimal.ONE;
        };
    }

    /**
     * 在 [min, max] 内随机游走一步。
     */
    private static BigDecimal walk(BigDecimal base, double min, double max, double step, Random rnd) {
        return walk(base, BigDecimal.valueOf(min), BigDecimal.valueOf(max), BigDecimal.valueOf(step), rnd);
    }

    private static BigDecimal walk(BigDecimal base, BigDecimal min, BigDecimal max,
                                   BigDecimal step, Random rnd) {
        double delta = (rnd.nextDouble() - 0.5) * 2 * step.doubleValue();
        BigDecimal next = base.add(BigDecimal.valueOf(delta));
        if (next.compareTo(min) < 0) {
            next = min.add(BigDecimal.valueOf(rnd.nextDouble() * step.doubleValue()));
        }
        if (next.compareTo(max) > 0) {
            next = max.subtract(BigDecimal.valueOf(rnd.nextDouble() * step.doubleValue()));
        }
        return next.setScale(3, RoundingMode.HALF_UP);
    }

    static Random random() {
        return ThreadLocalRandom.current();
    }
}

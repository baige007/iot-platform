package com.iot.telemetry.domain;

import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 接入链路上的轻量对象集合。
 *
 * <p>都做成内部类而不是各建一个文件：它们只在「MQTT 消息 → 入库 → 规则判断」这条链路里传递，
 * 加一个类就多一个要维护的文件，读者还得翻四个文件才能拼出一次上报的完整形状。
 *
 * @author iot-platform
 */
public final class IngestDomain {

    private IngestDomain() {
    }

    /**
     * 设备档案的内存视图。
     *
     * <p>接入服务每收到一条消息都要知道「这是哪台设备、什么类型、布没布防、电量阈值多少」，
     * 逐条查库在每秒几百条上报时撑不住。这里全量缓存（设备表是几百行的量级），
     * 60 秒刷新一次——设备信息变更（改类型、撤防）最迟一分钟后生效，这个延迟可以接受。
     *
     * <p>用可变对象而不是 record：{@code status} 要被接入线程就地改成「在线」，
     * 免得为了一次状态变更把整个缓存重建。
     */
    @Data
    public static class DeviceBrief {

        private Long id;

        private String deviceNo;

        private Long typeId;

        /** 1 布防 0 撤防；撤防期间不产生告警 */
        private Integer armStatus;

        /** 0 离线 1 在线 2 禁用 */
        private Integer status;

        /** 上一次上报的指标快照，用于判断「是不是从离线变在线」 */
        private String lastMetrics;

        /** 电量阈值，来自设备类型；为 null 表示该类型不关心电量 */
        private BigDecimal lowPowerThreshold;
    }

    /**
     * 一条待写入的遥测点。
     */
    public record MetricPoint(String key, BigDecimal value, int quality) {
    }

    /**
     * 一条启用中的告警规则。
     */
    @Data
    public static class RuleRow {

        private Long id;

        private String ruleName;

        /** 适用设备类型，null 表示全部类型 */
        private Long deviceTypeId;

        private String metricKey;

        /** GT / LT / EQ */
        private String compareOp;

        private BigDecimal threshold;

        /** 连续超阈值多少秒才告警，0 表示立即 */
        private int durationSeconds;

        /** 静默期（分钟），避免同一设备同一规则刷屏 */
        private int silenceMinutes;

        /** 1 提示 2 一般 3 严重 4 紧急 */
        private int level;
    }

    /**
     * 一条待落库的告警。
     */
    @Data
    public static class AlarmRow {

        private Long deviceId;

        private String deviceNo;

        private Long ruleId;

        private String metricKey;

        private BigDecimal metricValue;

        private BigDecimal threshold;

        private int level;

        private java.time.LocalDateTime occurTime;
    }

    /**
     * 一次上报的处理结果，用于日志与统计。
     *
     * @param accepted   是否入库
     * @param pointCount 入库的指标条数
     * @param alarmCount 触发的告警条数
     * @param reason     被丢弃时的原因
     */
    public record IngestResult(boolean accepted, int pointCount, int alarmCount, String reason) {

        public static IngestResult ok(int pointCount, int alarmCount) {
            return new IngestResult(true, pointCount, alarmCount, null);
        }

        public static IngestResult drop(String reason) {
            return new IngestResult(false, 0, 0, reason);
        }
    }
}

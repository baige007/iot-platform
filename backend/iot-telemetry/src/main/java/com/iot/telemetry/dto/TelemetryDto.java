package com.iot.telemetry.dto;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 数据服务 DTO。
 *
 * @author iot-platform
 */
public final class TelemetryDto {

    private TelemetryDto() {
    }

    /**
     * 接入链路自检。
     *
     * <p>这个接口的用途是回答一个问题：<b>「数据为什么不动了」是设备没发、还是服务没收、还是收了没写进去？</b>
     * 所以三组数字必须分开给：
     * <ul>
     *   <li>{@code receivedMessages}：MQTT 收到了多少条 —— 0 说明链路断了</li>
     *   <li>{@code acceptedMessages / droppedMessages}：入库成功与被丢弃的条数 —— 差值大说明报文或台账有问题</li>
     *   <li>{@code todayPoints}：时序表里今天真正的行数 —— 这一项为 0 才是「确实没写进去」</li>
     * </ul>
     */
    @Data
    public static class StatsVO {

        private boolean mqttConnected;

        private String brokerUrl;

        /** 本进程启动以来收到的 MQTT 消息条数 */
        private long receivedMessages;

        private long acceptedMessages;

        private long droppedMessages;

        private long insertedPoints;

        private long generatedAlarms;

        /** 当前待处理队列长度，持续增长说明入库跟不上 */
        private int queueSize;

        /** 时序表今日入库行数 */
        private long todayPoints;

        private LocalDateTime lastIngestAt;

        private int deviceCount;

        private int ruleCount;
    }

    /**
     * 指标趋势查询参数。
     */
    @Data
    public static class SeriesQuery {

        private Long deviceId;

        private String metric;

        @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        private LocalDateTime from;

        @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        private LocalDateTime to;

        /** 聚合粒度（秒），不传则按时间跨度自动选择 */
        private Long bucketSeconds;
    }

    /**
     * 指标趋势。
     */
    @Data
    public static class SeriesVO {

        private Long deviceId;

        private String metric;

        private LocalDateTime from;

        private LocalDateTime to;

        private long bucketSeconds;

        private List<Point> points;
    }

    /**
     * 一个聚合桶。
     */
    @Data
    public static class Point {

        private LocalDateTime time;

        private BigDecimal avg;

        private BigDecimal min;

        private BigDecimal max;

        private long count;
    }

    /**
     * 设备在线情况。
     *
     * <p>{@code minutes} 是「本次在线时长」：从最近一次上线事件算起，
     * 不是「距最后上报多久」。后者在设备正常上报时永远是 0，看不出任何信息。
     */
    @Data
    public static class PresenceVO {

        private boolean online;

        private LocalDateTime since;

        private Long minutes;

        /** 离线原因，来自 dev_online_log */
        private String reason;
    }
}

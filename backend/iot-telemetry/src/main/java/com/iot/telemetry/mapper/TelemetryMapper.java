package com.iot.telemetry.mapper;

import com.iot.telemetry.domain.IngestDomain.MetricPoint;
import lombok.Data;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 遥测时序表读写。
 *
 * @author iot-platform
 */
@Mapper
public interface TelemetryMapper {

    /**
     * 一条消息里的多个指标一次写进去。
     *
     * <p>不做成「for 循环逐条 insert」的原因很实际：一次上报常有 6 个指标，
     * 每秒 100 条上报就是 600 次 SQL；合成一条批量插入后是 100 次，
     * 数据库往返次数直接决定接入服务的吞吐上限。
     *
     * <p>注意 {@code ts_telemetry} 的主键是 {@code (id, ts)} 且按 {@code ts} 分区，
     * 批量插入时必须带上 {@code ts}，否则分区键缺失会直接报错。
     */
    @Insert("""
            <script>
            INSERT INTO ts_telemetry (device_id, metric_key, metric_value, quality, ts) VALUES
            <foreach collection="points" item="p" separator=",">
              (#{deviceId}, #{p.key}, #{p.value}, #{p.quality}, #{ts})
            </foreach>
            </script>
            """)
    int insertBatch(@Param("deviceId") Long deviceId,
                    @Param("ts") LocalDateTime ts,
                    @Param("points") List<MetricPoint> points);

    /**
     * 指标趋势：按时间桶聚合平均/最大/最小。
     *
     * <p>不用 {@code DATE_FORMAT} 拼字符串，而用
     * {@code FROM_UNIXTIME(FLOOR(UNIX_TIMESTAMP(ts)/N)*N)}：
     * 前者依赖会话的 sql_mode（个别环境会把 %i 当普通字符），后者是纯数值运算，
     * 换成 PostgreSQL 也只需要改这一个函数。
     *
     * <p><b>别名必须用下划线，不能写成 {@code AS maxValue}</b>：
     * {@code MAXVALUE} 是 MySQL 的保留字（分区语法 {@code VALUES LESS THAN (MAXVALUE)} 用到它），
     * 别名一撞，报的错是「line 4 附近语法错误」，完全指不到真正原因。
     *
     * <p>{@code bucketSeconds} 由调用方按「时间跨度 / 期望点数」算好后传入，
     * 保证一次查询最多返回几百个点——原始点一次可能几万个，浏览器画不动。
     */
    @Select("""
            SELECT FROM_UNIXTIME(FLOOR(UNIX_TIMESTAMP(ts) / #{bucketSeconds}) * #{bucketSeconds}) AS bucket_time,
                   AVG(metric_value) AS avg_value,
                   MIN(metric_value) AS min_value,
                   MAX(metric_value) AS max_value,
                   COUNT(*)          AS point_count
              FROM ts_telemetry
             WHERE device_id = #{deviceId}
               AND metric_key = #{metric}
               AND ts BETWEEN #{from} AND #{to}
             GROUP BY bucket_time
             ORDER BY bucket_time
            """)
    List<Bucket> selectSeries(@Param("deviceId") Long deviceId,
                              @Param("metric") String metric,
                              @Param("from") LocalDateTime from,
                              @Param("to") LocalDateTime to,
                              @Param("bucketSeconds") long bucketSeconds);

    /** 某个时间点之后入库的条数，用于「今日已接入多少条」 */
    @Select("SELECT COUNT(*) FROM ts_telemetry WHERE ts >= #{since}")
    long countSince(@Param("since") LocalDateTime since);

    /** 全表最新一条的时间，用于判断接入链路是否还在工作 */
    @Select("SELECT MAX(ts) FROM ts_telemetry")
    LocalDateTime selectLatestTs();

    /**
     * 聚合桶。
     */
    @Data
    class Bucket {

        /** 桶的起始时间；字段名与 SQL 别名 {@code bucket_time} 对应（下划线转驼峰） */
        private LocalDateTime bucketTime;

        private BigDecimal avgValue;

        private BigDecimal minValue;

        private BigDecimal maxValue;

        private long pointCount;
    }

    /**
     * 最近一条上下线事件。
     *
     * <p>只看最近一条而不是「找最后一次上线」：设备离线后又上线，最近一条就是上线，
     * 反之亦然。这样不用额外比较时间，逻辑只有一句判断。
     */
    @Select("""
            SELECT event_type AS event_type, event_time AS event_time, reason
              FROM dev_online_log
             WHERE device_id = #{deviceId}
             ORDER BY event_time DESC, id DESC
             LIMIT 1
            """)
    OnlineEvent selectLastOnlineEvent(@Param("deviceId") Long deviceId);

    /**
     * 一条上下线事件。
     */
    @Data
    class OnlineEvent {

        /** 1 上线 0 离线 */
        private Integer eventType;

        private LocalDateTime eventTime;

        private String reason;
    }

    /**
     * 设备当前在线状态（0 离线 / 1 在线 / 2 禁用）。
     *
     * <p>在线与否<b>以设备表为准</b>，不以流水表最后一条事件为准：
     * 流水是历史记录，可能因为手工修正数据、或服务重启前后的时序差，
     * 出现「最后一条是离线、但设备其实已经上报过」的矛盾状态。
     */
    @Select("SELECT status FROM dev_device WHERE id = #{deviceId} AND del_flag = 0")
    Integer selectDeviceStatus(@Param("deviceId") Long deviceId);
}

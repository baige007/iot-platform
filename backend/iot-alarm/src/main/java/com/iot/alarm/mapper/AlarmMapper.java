package com.iot.alarm.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.iot.alarm.dto.AlarmDto;
import com.iot.alarm.entity.AlarmRecord;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 告警数据访问。
 *
 * <p>列表<b>用 JOIN 出全部展示字段</b>，而不是像设备服务那样查回来再在内存里补名称。
 * 理由是量级不同：设备只有几十台，全量加载成 Map 很便宜；
 * 告警是只增不删的流水表，一年几十万行，且历史告警关联的设备可能已被删除，
 * 每页 10 行去补 4 张表的名称反而是 N+1。
 *
 * <p>四张表全部 LEFT JOIN：设备删除、规则停用、处置人离职都不该让告警行消失，
 * 所以用 {@code COALESCE(d.device_name, a.device_no)} 兜底——
 * 设备没了至少还能显示编号，比一行空白强。
 *
 * @author iot-platform
 */
@Mapper
public interface AlarmMapper extends BaseMapper<AlarmRecord> {

    /**
     * 分页查询告警。
     *
     * <p>注意 XML 转义：{@code >=} 必须写成 {@code &gt;=}，
     * 直接写会让 MyBatis 把注解内容当 XML 解析时报「元素内容必须由格式正确的字符数据组成」。
     */
    @Select("""
            <script>
            SELECT a.id, a.device_id, a.device_no,
                   COALESCE(d.device_name, a.device_no) AS device_name,
                   d.address                            AS device_address,
                   t.type_name                          AS type_name,
                   a.rule_id, r.rule_name,
                   a.metric_key, a.metric_value, a.threshold,
                   a.level, a.status,
                   a.occur_time, a.confirm_time, a.handle_time,
                   a.handler_id, u.real_name            AS handler_name,
                   a.handle_remark,
                   TIMESTAMPDIFF(MINUTE, a.occur_time, COALESCE(a.handle_time, NOW())) AS duration_minutes
              FROM alarm_record a
              LEFT JOIN dev_device      d ON d.id = a.device_id
              LEFT JOIN dev_device_type t ON t.id = d.type_id
              LEFT JOIN alarm_rule      r ON r.id = a.rule_id
              LEFT JOIN sys_user        u ON u.id = a.handler_id
             WHERE 1 = 1
            <if test="q.onlyOpen">
               AND a.status IN (0, 1)
            </if>
            <if test="!q.onlyOpen and q.status != null">
               AND a.status = #{q.status}
            </if>
            <if test="q.level != null">
               AND a.level = #{q.level}
            </if>
            <if test="q.deviceId != null">
               AND a.device_id = #{q.deviceId}
            </if>
            <if test="q.metricKey != null and q.metricKey != ''">
               AND a.metric_key = #{q.metricKey}
            </if>
            <if test="q.keyword != null and q.keyword != ''">
               AND (d.device_name LIKE CONCAT('%', #{q.keyword}, '%')
                    OR a.device_no LIKE CONCAT('%', #{q.keyword}, '%'))
            </if>
            <if test="q.startTime != null">
               AND a.occur_time &gt;= #{q.startTime}
            </if>
            <if test="q.endTime != null">
               AND a.occur_time &lt;= #{q.endTime}
            </if>
             ORDER BY a.occur_time DESC, a.id DESC
            </script>
            """)
    IPage<AlarmDto.AlarmVO> selectVOPage(IPage<AlarmDto.AlarmVO> page, @Param("q") AlarmDto.Query query);

    /**
     * 单条详情，字段与列表一致。
     */
    @Select("""
            SELECT a.id, a.device_id, a.device_no,
                   COALESCE(d.device_name, a.device_no) AS device_name,
                   d.address                            AS device_address,
                   t.type_name                          AS type_name,
                   a.rule_id, r.rule_name,
                   a.metric_key, a.metric_value, a.threshold,
                   a.level, a.status,
                   a.occur_time, a.confirm_time, a.handle_time,
                   a.handler_id, u.real_name            AS handler_name,
                   a.handle_remark,
                   TIMESTAMPDIFF(MINUTE, a.occur_time, COALESCE(a.handle_time, NOW())) AS duration_minutes
              FROM alarm_record a
              LEFT JOIN dev_device      d ON d.id = a.device_id
              LEFT JOIN dev_device_type t ON t.id = d.type_id
              LEFT JOIN alarm_rule      r ON r.id = a.rule_id
              LEFT JOIN sys_user        u ON u.id = a.handler_id
             WHERE a.id = #{id}
            """)
    AlarmDto.AlarmVO selectVOById(@Param("id") Long id);

    /**
     * 顶部统计卡。
     *
     * <p>{@code SUM(条件)} 一次扫表出全部计数，比 8 个独立 COUNT 快得多，
     * 也与设备服务的写法保持一致。
     *
     * <p>{@code avgHandleMinutes} 只统计已闭环（handle_time 非空）的样本：
     * 把未处置的算进去会让平均值随「积压多久」一起涨，指标就失去意义了。
     *
     * <p><b>注意与上面分页 SQL 的区别</b>：这条没有 {@code <script>} 包裹，
     * MyBatis 不会当 XML 解析，所以这里的 {@code >=} 要写裸符号。
     * 上面那条因为有 {@code <script>}，必须写成 {@code &gt;=}。
     * 两者写反的结果分别是「MySQL 语法错误」和「条件永远不生效」，都很难一眼看出来。
     */
    @Select("""
            SELECT
              COUNT(*)                                              AS total,
              COALESCE(SUM(status = 0), 0)                          AS pending,
              COALESCE(SUM(status = 1), 0)                          AS processing,
              COALESCE(SUM(status = 2), 0)                          AS handled,
              COALESCE(SUM(status = 3), 0)                          AS false_alarm,
              COALESCE(SUM(occur_time >= CURDATE()), 0)             AS today_new,
              COALESCE(SUM(level >= 3 AND status IN (0, 1)), 0)      AS severe_open,
              COUNT(DISTINCT CASE WHEN status IN (0, 1) THEN device_id END) AS open_device,
              COALESCE(ROUND(AVG(CASE WHEN handle_time IS NOT NULL
                                      THEN TIMESTAMPDIFF(MINUTE, occur_time, handle_time) END)), 0) AS avg_handle_minutes
            FROM alarm_record
            """)
    StatsRow selectStats();

    /**
     * 统计行的原始类型。
     *
     * <p>字段声明成 {@code Long}：MySQL 的 {@code SUM()} 返回 DECIMAL，
     * 但计数语义上就是整数，让 MyBatis 用 {@code getLong()} 读，避免前端拿到 3.0 这种值。
     */
    @Data
    class StatsRow {

        private Long total;

        private Long pending;

        private Long processing;

        private Long handled;

        private Long falseAlarm;

        private Long todayNew;

        private Long severeOpen;

        private Long openDevice;

        private Long avgHandleMinutes;
    }

    /**
     * 告警趋势：按固定时间桶聚合。
     *
     * <p>{@code fmt} 传 {@code %Y-%m-%d} 按天、{@code %Y-%m-%d %H:00:00} 按小时。
     *
     * <p><b>这里不能用 {@code FLOOR(UNIX_TIMESTAMP / N) * N}</b>：UNIX_TIMESTAMP 按 UTC 算，
     * 对 UTC+8 来说「按天取整」得到的是北京时间 08:00 而不是 00:00，
     * 与 Java 侧补齐的空桶（00:00）对不上，结果是<b>整张趋势图全是 0</b>。
     * 用 {@code DATE_FORMAT} + {@code STR_TO_DATE} 在数据库会话时区里取整，
     * 再转回 datetime，既避开时区偏移，返回类型也能直接映射成 {@code LocalDateTime}。
     *
     * <p><b>别名全部用下划线</b>：{@code MAXVALUE} 是 MySQL 保留字（分区语法），
     * 别名写成 {@code maxValue} 会报「line N 附近语法错误」，踩过一次。
     */
    @Select("""
            SELECT STR_TO_DATE(DATE_FORMAT(occur_time, #{fmt}), #{fmt}) AS bucket,
                   COUNT(*)                                     AS total,
                   COALESCE(SUM(status IN (0, 1)), 0)           AS open_count,
                   COALESCE(SUM(status = 2), 0)                 AS handled,
                   COALESCE(SUM(status = 3), 0)                 AS false_alarm
              FROM alarm_record
             WHERE occur_time >= #{since}
             GROUP BY bucket
             ORDER BY bucket
            """)
    List<AlarmDto.TrendPoint> selectTrend(@Param("since") LocalDateTime since,
                                          @Param("fmt") String fmt);

    /**
     * 高发设备排行。
     *
     * <p>{@code SUM(status IN (0,1))} 依赖 MySQL 把布尔表达式算成 0/1；
     * 换数据库时要改成 {@code CASE WHEN}。
     */
    @Select("""
            SELECT a.device_id,
                   a.device_no,
                   COALESCE(d.device_name, a.device_no) AS device_name,
                   COUNT(*)                              AS total,
                   COALESCE(SUM(a.status IN (0, 1)), 0)  AS open_count,
                   COALESCE(MAX(a.level), 1)             AS max_level
              FROM alarm_record a
              LEFT JOIN dev_device d ON d.id = a.device_id
             WHERE a.occur_time >= #{since}
             GROUP BY a.device_id, a.device_no, device_name
             ORDER BY open_count DESC, total DESC
             LIMIT #{limit}
            """)
    List<AlarmDto.TopDeviceVO> selectTopDevices(@Param("since") LocalDateTime since,
                                                @Param("limit") int limit);
}

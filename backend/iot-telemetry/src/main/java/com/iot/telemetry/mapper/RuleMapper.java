package com.iot.telemetry.mapper;

import com.iot.telemetry.domain.IngestDomain.AlarmRow;
import com.iot.telemetry.domain.IngestDomain.RuleRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 告警规则读取与告警落库。
 *
 * <p>为什么由接入服务直接写 {@code alarm_record}，而不是调告警服务的接口：
 * 接入是<b>同步热路径</b>，每条消息都要判一次规则，走 HTTP 会把链路从「本地判断」
 * 变成「依赖另一个服务的可用性」。MQTT 消息积压时，一次超时就会拖垮整个接入线程。
 *
 * <p>代价是告警服务与接入服务共享 {@code alarm_record} 这一张表。
 * 这是有意接受的取舍：本系统规模下（单库）完全够用；真要做严格的服务边界，
 * 应该改成「接入发消息到 MQTT/队列，告警服务消费并落库」——那一步等接入量上来再做。
 *
 * @author iot-platform
 */
@Mapper
public interface RuleMapper {

    /**
     * 取全部启用中的规则。
     *
     * <p>规则是几十行的配置数据，接入服务在内存里缓存后逐条比对，
     * 比每条消息都查一次库（每秒几百次）便宜得多。
     */
    @Select("""
            SELECT id, rule_name, device_type_id, metric_key, compare_op, threshold,
                   duration_seconds, silence_minutes, level
              FROM alarm_rule
             WHERE enabled = 1 AND del_flag = 0
            """)
    List<RuleRow> selectEnabled();

    /**
     * 写入一条告警。
     *
     * <p>{@code status} 固定为 0（待处理），{@code confirm_time / handle_time} 留空，
     * 交给报警管理页的处置流程去填。
     */
    @Insert("""
            INSERT INTO alarm_record
              (device_id, device_no, rule_id, metric_key, metric_value, threshold, level, status, occur_time)
            VALUES
              (#{a.deviceId}, #{a.deviceNo}, #{a.ruleId}, #{a.metricKey},
               #{a.metricValue}, #{a.threshold}, #{a.level}, 0, #{a.occurTime})
            """)
    int insertAlarm(@Param("a") AlarmRow alarm);
}

package com.iot.telemetry.mapper;

import com.iot.telemetry.domain.IngestDomain.DeviceBrief;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 接入服务侧的设备读写。
 *
 * <p>刻意不复用设备服务的 {@code DeviceMapper}：那是「台账管理」的视角
 * （分页、JOIN 名称、逻辑删除），这里是「接入」的视角
 * （全量取档案、只更新上报时间与快照、按时间扫离线）。
 * 两边的 SQL 形状完全不同，硬合到一起只会互相拖累。
 *
 * @author iot-platform
 */
@Mapper
public interface IngestDeviceMapper {

    /**
     * 全量设备档案，供内存缓存刷新。
     *
     * <p>不带 {@code LIMIT}：这是接入服务启动时的一次性全量加载，
     * 真实项目里几千台设备也就几千行；设备量到十万级时应改成分页 + 增量同步。
     */
    @Select("""
            SELECT d.id, d.device_no, d.type_id, d.arm_status, d.status, d.last_metrics,
                   t.low_power_threshold
              FROM dev_device d
              LEFT JOIN dev_device_type t ON t.id = d.type_id
             WHERE d.del_flag = 0
            """)
    List<DeviceBrief> selectAll();

    /**
     * 上报后更新快照、上报时间，并把状态置为在线。
     *
     * <p>状态用 {@code status = 1} 直接覆盖而不是 {@code IF(status = 2, 2, 1)}：
     * 禁用设备（status=2）也在上报，但禁用是人为决定的，不该被一条消息改回在线。
     * 所以这里加了 {@code status <> 2} 条件。
     */
    @Update("""
            UPDATE dev_device
               SET last_metrics = #{metrics},
                   last_report_at = #{ts},
                   status = 1
             WHERE id = #{id} AND status <> 2
            """)
    int touch(@Param("id") Long id, @Param("metrics") String metrics, @Param("ts") LocalDateTime ts);

    /**
     * 找出该判离线的设备。
     *
     * <p>先查再改，而不是一条 UPDATE 带子查询：需要逐个设备写上下线流水，
     * 只有拿到了 id 才能写日志。
     */
    @Select("""
            SELECT id FROM dev_device
             WHERE del_flag = 0
               AND status = 1
               AND (last_report_at IS NULL OR last_report_at < #{before})
            """)
    List<Long> selectOfflineCandidates(@Param("before") LocalDateTime before);

    @Update("UPDATE dev_device SET status = 0 WHERE id = #{id}")
    int markOffline(@Param("id") Long id);

    /**
     * 上下线流水。
     *
     * @param eventType 1 上线 0 离线
     */
    @Insert("""
            INSERT INTO dev_online_log (device_id, event_type, event_time, client_ip, reason)
            VALUES (#{deviceId}, #{eventType}, #{eventTime}, #{clientIp}, #{reason})
            """)
    int insertOnlineLog(@Param("deviceId") Long deviceId,
                        @Param("eventType") int eventType,
                        @Param("eventTime") LocalDateTime eventTime,
                        @Param("clientIp") String clientIp,
                        @Param("reason") String reason);
}

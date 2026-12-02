package com.iot.device.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iot.device.entity.DevDevice;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 设备数据访问。
 *
 * <p>普通的增删改查走 {@link BaseMapper}；统计这类「一条 SQL 出多个聚合值」的查询
 * 用注解 SQL 写，比在 Service 里循环查 8 次 COUNT 高效得多，
 * 也避免 8 个子查询各自走一次全表扫描。
 *
 * @author iot-platform
 */
@Mapper
public interface DeviceMapper extends BaseMapper<DevDevice> {

    /**
     * 一次查出首页 8 个统计卡需要的全部计数。
     *
     * <p>注意 {@code SUM(status = 1)} 的写法：MySQL 里布尔表达式返回 0/1，
     * 求和即计数。比 8 个 {@code COUNT(*) ... WHERE} 子查询快很多，
     * 因为只扫一遍表。代价是可读性略差，所以每个字段都写了注释。
     */
    @Select("""
            SELECT
              COUNT(*)                                        AS total,
              COALESCE(SUM(status = 1), 0)                    AS online,
              COALESCE(SUM(status = 0), 0)                    AS offline,
              COALESCE(SUM(status = 2), 0)                    AS disabled,
              COALESCE(SUM(calibrate_flag = 1), 0)            AS needCalibrate,
              COALESCE(SUM(arm_status = 0), 0)                AS disarmed,
              COALESCE(SUM(create_time >= CURDATE()), 0)      AS todayAdded,
              COALESCE(SUM(last_report_at >= NOW() - INTERVAL 24 HOUR), 0) AS active24h
            FROM dev_device
            WHERE del_flag = 0
            """)
    StatsRow selectStats();

    /**
     * 存在未处置告警（待处理 / 处置中）的设备数量。
     *
     * <p>单独一条 SQL 而不是并进上面：告警表是另一张表，
     * 并进去会变成笛卡尔积，计数直接失真。
     */
    @Select("""
            SELECT COUNT(DISTINCT a.device_id)
              FROM alarm_record a
              JOIN dev_device d ON d.id = a.device_id AND d.del_flag = 0
             WHERE a.status IN (0, 1)
            """)
    long countAlarmDevices();

    /**
     * 有未处置告警的设备 id 列表，供地图点位标红。
     */
    @Select("""
            SELECT DISTINCT a.device_id
              FROM alarm_record a
              JOIN dev_device d ON d.id = a.device_id AND d.del_flag = 0
             WHERE a.status IN (0, 1)
            """)
    List<Long> selectAlarmDeviceIds();

    /**
     * 按分组统计设备数（只统计直接挂在该分组下的）。
     *
     * <p>分组树的「含子节点总数」由 Service 用物化路径在内存里累加，
     * 一条 SQL 解决，避免每个节点各查一次。
     */
    @Select("""
            SELECT group_id AS groupId, COUNT(*) AS cnt
              FROM dev_device
             WHERE del_flag = 0 AND group_id IS NOT NULL
             GROUP BY group_id
            """)
    List<GroupCount> countByGroup();

    /**
     * 分组计数投影。
     */
    @Data
    class GroupCount {
        private Long groupId;
        private Long cnt;
    }

    /**
     * 统计一行：字段名与 SQL 别名一一对应。
     */
    @Data
    class StatsRow {
        private Long total;
        private Long online;
        private Long offline;
        private Long disabled;
        private Long needCalibrate;
        private Long disarmed;
        private Long todayAdded;
        private Long active24h;
    }
}

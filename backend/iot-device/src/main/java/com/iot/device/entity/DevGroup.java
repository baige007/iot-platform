package com.iot.device.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 设备分组，对应 dev_group。
 *
 * <h3>两种维度共用一张表</h3>
 * {@code groupType} 区分「行业分组」与「区域分组」：图上按区域筛选、台账按行业归类，
 * 是同一棵树的两种视角。共用表结构可以避免两套几乎一样的 CRUD。
 *
 * <h3>path 物化路径</h3>
 * 形如 {@code /2/7/}，查「排水行业下的所有设备」只需
 * {@code WHERE path LIKE '/2/%'}，不必递归查子节点。
 * 代价是移动节点时要批量更新子孙的 path——本项目的分组层级浅、变动少，这个代价可以接受；
 * 若层级深且频繁移动，应换 closure table 或 MySQL 8 的递归 CTE。
 *
 * @author iot-platform
 */
@Data
@TableName("dev_group")
public class DevGroup {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 父节点，0 表示根 */
    private Long parentId;

    private String groupName;

    /** 1 行业分组 2 区域分组 */
    private Integer groupType;

    private Integer sortNo;

    /** 物化路径，如 /2/7/ */
    private String path;

    private LocalDateTime createTime;

    @TableLogic
    private Integer delFlag;
}

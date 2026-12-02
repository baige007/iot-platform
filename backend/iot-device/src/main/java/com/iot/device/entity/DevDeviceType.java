package com.iot.device.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 设备类型，对应 dev_device_type。
 *
 * <p>类型决定设备在图上的图标与电量口径：{@code iconOnline / iconOffline / iconAlarm}
 * 三个图标路径、{@code lowPowerThreshold} 低电阈值与 {@code powerFieldCode}
 * 取哪个指标做电量判断。这样「井盖」和「路灯」的低电告警逻辑可以共用一套代码。
 *
 * @author iot-platform
 */
@Data
@TableName("dev_device_type")
public class DevDeviceType {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 类型编码，唯一，如 manhole / street_lamp */
    private String typeCode;

    private String typeName;

    private Integer sortNo;

    private String iconOnline;

    private String iconOffline;

    private String iconAlarm;

    private BigDecimal lowPowerThreshold;

    private String powerFieldCode;

    private String remark;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer delFlag;
}

package com.iot.device.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 设备厂商，对应 dev_vendor。
 *
 * <p>厂商与设备是一对多，设备台账里只存 vendorId。
 * 换厂商不影响设备，换联系人只改一处——这是最基础但最容易被省掉的一层规范化。
 *
 * @author iot-platform
 */
@Data
@TableName("dev_vendor")
public class DevVendor {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String vendorCode;

    private String vendorName;

    private String contact;

    private String phone;

    private String address;

    private String remark;

    private LocalDateTime createTime;

    @TableLogic
    private Integer delFlag;
}

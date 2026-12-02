package com.iot.device.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iot.device.entity.DevVendor;
import org.apache.ibatis.annotations.Mapper;

/**
 * 设备厂商数据访问。
 *
 * @author iot-platform
 */
@Mapper
public interface VendorMapper extends BaseMapper<DevVendor> {
}

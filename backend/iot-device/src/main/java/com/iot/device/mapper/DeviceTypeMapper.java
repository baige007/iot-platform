package com.iot.device.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iot.device.entity.DevDeviceType;
import org.apache.ibatis.annotations.Mapper;

/**
 * 设备类型数据访问。
 *
 * @author iot-platform
 */
@Mapper
public interface DeviceTypeMapper extends BaseMapper<DevDeviceType> {
}

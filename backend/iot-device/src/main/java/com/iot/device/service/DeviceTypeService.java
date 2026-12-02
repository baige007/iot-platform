package com.iot.device.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.iot.common.api.ResultCode;
import com.iot.common.exception.BizException;
import com.iot.device.dto.DeviceDto;
import com.iot.device.entity.DevDevice;
import com.iot.device.entity.DevDeviceType;
import com.iot.device.mapper.DeviceMapper;
import com.iot.device.mapper.DeviceTypeMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 设备类型业务逻辑。
 *
 * @author iot-platform
 */
@Service
public class DeviceTypeService {

    private static final Logger log = LoggerFactory.getLogger(DeviceTypeService.class);

    private final DeviceTypeMapper typeMapper;

    private final DeviceMapper deviceMapper;

    public DeviceTypeService(DeviceTypeMapper typeMapper, DeviceMapper deviceMapper) {
        this.typeMapper = typeMapper;
        this.deviceMapper = deviceMapper;
    }

    public List<DevDeviceType> list() {
        return typeMapper.selectList(Wrappers.<DevDeviceType>lambdaQuery()
                .orderByAsc(DevDeviceType::getSortNo)
                .orderByAsc(DevDeviceType::getId));
    }

    public Long create(DeviceDto.TypeSaveRequest request) {
        ensureCodeAvailable(request.getTypeCode(), null);

        DevDeviceType type = new DevDeviceType();
        type.setTypeCode(request.getTypeCode().trim());
        type.setTypeName(request.getTypeName().trim());
        type.setSortNo(request.getSortNo() == null ? 0 : request.getSortNo());
        type.setLowPowerThreshold(request.getLowPowerThreshold());
        type.setPowerFieldCode(request.getPowerFieldCode());
        type.setRemark(request.getRemark());
        typeMapper.insert(type);

        log.info("新增设备类型 id={} code={}", type.getId(), type.getTypeCode());
        return type.getId();
    }

    public void update(Long id, DeviceDto.TypeSaveRequest request) {
        DevDeviceType exists = typeMapper.selectById(id);
        if (exists == null) {
            throw new BizException(ResultCode.NOT_FOUND, "设备类型不存在或已被删除");
        }
        ensureCodeAvailable(request.getTypeCode(), id);

        DevDeviceType type = new DevDeviceType();
        type.setId(id);
        type.setTypeCode(request.getTypeCode().trim());
        type.setTypeName(request.getTypeName().trim());
        type.setSortNo(request.getSortNo() == null ? 0 : request.getSortNo());
        type.setLowPowerThreshold(request.getLowPowerThreshold());
        type.setPowerFieldCode(request.getPowerFieldCode());
        type.setRemark(request.getRemark());
        typeMapper.updateById(type);
    }

    public void delete(Long id) {
        DevDeviceType exists = typeMapper.selectById(id);
        if (exists == null) {
            throw new BizException(ResultCode.NOT_FOUND, "设备类型不存在或已被删除");
        }
        Long devices = deviceMapper.selectCount(Wrappers.<DevDevice>lambdaQuery()
                .eq(DevDevice::getTypeId, id));
        if (devices != null && devices > 0) {
            throw new BizException(ResultCode.DATA_REFERENCED,
                    "该类型下还有 " + devices + " 台设备，请先调整设备类型再删除");
        }
        typeMapper.deleteById(id);
        log.info("删除设备类型 id={} code={}", id, exists.getTypeCode());
    }

    private void ensureCodeAvailable(String typeCode, Long excludeId) {
        Long count = typeMapper.selectCount(Wrappers.<DevDeviceType>lambdaQuery()
                .eq(DevDeviceType::getTypeCode, typeCode.trim())
                .ne(excludeId != null, DevDeviceType::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(ResultCode.DATA_DUPLICATED, "类型编码已存在：" + typeCode);
        }
    }
}

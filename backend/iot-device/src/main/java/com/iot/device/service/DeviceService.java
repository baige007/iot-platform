package com.iot.device.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iot.common.api.PageResult;
import com.iot.common.api.ResultCode;
import com.iot.common.constant.RedisKeys;
import com.iot.common.exception.BizException;
import com.iot.device.dto.DeviceDto;
import com.iot.device.entity.DevDevice;
import com.iot.device.entity.DevDeviceType;
import com.iot.device.entity.DevGroup;
import com.iot.device.entity.DevVendor;
import com.iot.device.mapper.DeviceMapper;
import com.iot.device.mapper.DeviceTypeMapper;
import com.iot.device.mapper.GroupMapper;
import com.iot.device.mapper.VendorMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 设备台账业务逻辑。
 *
 * @author iot-platform
 */
@Service
public class DeviceService {

    private static final Logger log = LoggerFactory.getLogger(DeviceService.class);

    /** 导出的最大行数：再大就不是「导出」而是「全量拉库」，应该走异步任务 */
    private static final int EXPORT_LIMIT = 20000;

    /** 统计缓存 TTL，与前端概览页的自动刷新节奏对齐 */
    private static final long STATS_TTL_SECONDS = 30;

    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DeviceMapper deviceMapper;

    private final DeviceTypeMapper typeMapper;

    private final GroupMapper groupMapper;

    private final VendorMapper vendorMapper;

    private final GroupService groupService;

    private final StringRedisTemplate redis;

    private final ObjectMapper objectMapper;

    public DeviceService(DeviceMapper deviceMapper,
                         DeviceTypeMapper typeMapper,
                         GroupMapper groupMapper,
                         VendorMapper vendorMapper,
                         GroupService groupService,
                         StringRedisTemplate redis,
                         ObjectMapper objectMapper) {
        this.deviceMapper = deviceMapper;
        this.typeMapper = typeMapper;
        this.groupMapper = groupMapper;
        this.vendorMapper = vendorMapper;
        this.groupService = groupService;
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    /* ==================== 查询 ==================== */

    /**
     * 分页查询设备。
     */
    public PageResult<DeviceDto.DeviceVO> page(DeviceDto.Query query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), 200);

        LambdaQueryWrapper<DevDevice> wrapper = buildWrapper(query);
        if (wrapper == null) {
            // 按分组过滤但该分组下没有任何设备，直接返回空页，不必查库
            return PageResult.empty(pageNum, pageSize);
        }

        IPage<DevDevice> page = deviceMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<DeviceDto.DeviceVO> records = enrich(page.getRecords());
        return PageResult.of(page.getTotal(), pageNum, pageSize, records);
    }

    /**
     * 设备详情（含类型/分组/厂商名称与告警标记）。
     */
    public DeviceDto.DeviceVO detail(Long id) {
        DevDevice device = deviceMapper.selectById(id);
        if (device == null) {
            throw new BizException(ResultCode.NOT_FOUND, "设备不存在或已被删除");
        }
        return enrich(List.of(device)).get(0);
    }

    /**
     * 地图点位。字段精简，只给画图需要的部分。
     *
     * @param minLng  视口最小经度，可空
     * @param maxLng  视口最大经度，可空
     * @param minLat  视口最小纬度，可空
     * @param maxLat  视口最大纬度，可空
     * @param typeId  设备类型，可空
     * @param groupId 分组，可空（自动包含子分组）
     * @param status  设备状态，可空
     */
    public List<DeviceDto.MapPoint> mapPoints(Double minLng, Double maxLng, Double minLat, Double maxLat,
                                              Long typeId, Long groupId, Integer status) {
        LambdaQueryWrapper<DevDevice> wrapper = Wrappers.<DevDevice>lambdaQuery()
                .select(DevDevice::getId, DevDevice::getDeviceNo, DevDevice::getDeviceName,
                        DevDevice::getLongitude, DevDevice::getLatitude, DevDevice::getStatus,
                        DevDevice::getLastMetrics, DevDevice::getLastReportAt)
                .ge(minLng != null, DevDevice::getLongitude, minLng)
                .le(maxLng != null, DevDevice::getLongitude, maxLng)
                .ge(minLat != null, DevDevice::getLatitude, minLat)
                .le(maxLat != null, DevDevice::getLatitude, maxLat)
                .eq(typeId != null, DevDevice::getTypeId, typeId)
                .eq(status != null, DevDevice::getStatus, status);

        if (groupId != null) {
            List<Long> ids = groupService.descendantIds(groupId);
            if (ids.isEmpty()) {
                return List.of();
            }
            wrapper.in(DevDevice::getGroupId, ids);
        }

        // 地图不需要稳定排序，但需要上限保护：一次返回几万个点，浏览器先崩
        wrapper.last("LIMIT 3000");
        List<DevDevice> list = deviceMapper.selectList(wrapper);

        Set<Long> alarmIds = Set.copyOf(deviceMapper.selectAlarmDeviceIds());
        List<DeviceDto.MapPoint> points = new ArrayList<>(list.size());
        for (DevDevice d : list) {
            DeviceDto.MapPoint p = new DeviceDto.MapPoint();
            p.setId(d.getId());
            p.setDeviceNo(d.getDeviceNo());
            p.setDeviceName(d.getDeviceName());
            p.setLng(d.getLongitude() == null ? 0 : d.getLongitude().doubleValue());
            p.setLat(d.getLatitude() == null ? 0 : d.getLatitude().doubleValue());
            p.setStatus(d.getStatus());
            p.setAlarm(alarmIds.contains(d.getId()));
            p.setMetrics(parseMetrics(d.getLastMetrics()));
            p.setLastReportAt(d.getLastReportAt());
            points.add(p);
        }
        return points;
    }

    /**
     * 首页统计。
     *
     * <p>8 个聚合值要扫全表，而概览页每进一次就查一次，加了 30 秒缓存；
     * 所有写操作都会主动清掉它，保证改完设备立刻能看到数字变化。
     */
    public DeviceDto.StatsVO stats() {
        String cached = redis.opsForValue().get(RedisKeys.deviceStats());
        if (cached != null) {
            try {
                return objectMapper.readValue(cached, DeviceDto.StatsVO.class);
            } catch (Exception e) {
                log.warn("设备统计缓存解析失败，改为查库：{}", e.getMessage());
            }
        }

        DeviceMapper.StatsRow row = deviceMapper.selectStats();
        DeviceDto.StatsVO vo = new DeviceDto.StatsVO();
        vo.setTotal(orZero(row == null ? null : row.getTotal()));
        vo.setOnline(orZero(row == null ? null : row.getOnline()));
        vo.setOffline(orZero(row == null ? null : row.getOffline()));
        vo.setDisabled(orZero(row == null ? null : row.getDisabled()));
        vo.setNeedCalibrate(orZero(row == null ? null : row.getNeedCalibrate()));
        vo.setDisarmed(orZero(row == null ? null : row.getDisarmed()));
        vo.setTodayAdded(orZero(row == null ? null : row.getTodayAdded()));
        vo.setActive24h(orZero(row == null ? null : row.getActive24h()));
        vo.setAlarmDevice(deviceMapper.countAlarmDevices());
        vo.setOnlineRate(vo.getTotal() == 0 ? 0D : (double) vo.getOnline() / vo.getTotal());

        try {
            redis.opsForValue().set(RedisKeys.deviceStats(),
                    objectMapper.writeValueAsString(vo), STATS_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            // 缓存写失败不影响业务，只是下一次还会查库
            log.warn("设备统计写缓存失败：{}", e.getMessage());
        }
        return vo;
    }

    /* ==================== 写入 ==================== */

    public Long create(DeviceDto.SaveRequest request) {
        ensureDeviceNoAvailable(request.getDeviceNo(), null);
        ensureTypeExists(request.getTypeId());
        if (request.getGroupId() != null) {
            groupService.mustExist(request.getGroupId());
        }

        DevDevice device = new DevDevice();
        copyForSave(request, device);
        // 新建设备的默认值是「未上报过的离线设备」，不是「在线」：
        // 刚录进系统还没心跳就把绿灯点亮，会让人误以为设备已工作
        device.setStatus(request.getStatus() == null ? 0 : request.getStatus());
        device.setArmStatus(request.getArmStatus() == null ? 1 : request.getArmStatus());
        device.setCalibrateFlag(request.getCalibrateFlag() == null ? 0 : request.getCalibrateFlag());

        deviceMapper.insert(device);
        evictStats();
        log.info("新增设备 id={} no={} name={}", device.getId(), device.getDeviceNo(), device.getDeviceName());
        return device.getId();
    }

    public void update(Long id, DeviceDto.SaveRequest request) {
        DevDevice exists = deviceMapper.selectById(id);
        if (exists == null) {
            throw new BizException(ResultCode.NOT_FOUND, "设备不存在或已被删除");
        }
        ensureDeviceNoAvailable(request.getDeviceNo(), id);
        ensureTypeExists(request.getTypeId());
        if (request.getGroupId() != null) {
            groupService.mustExist(request.getGroupId());
        }

        DevDevice device = new DevDevice();
        device.setId(id);
        copyForSave(request, device);
        device.setStatus(request.getStatus());
        device.setArmStatus(request.getArmStatus());
        device.setCalibrateFlag(request.getCalibrateFlag());

        deviceMapper.updateById(device);
        evictStats();
        log.info("修改设备 id={} no={}", id, request.getDeviceNo());
    }

    /**
     * 批量删除（逻辑删除）。
     */
    public int delete(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BizException(ResultCode.PARAM_INVALID, "请选择要删除的设备");
        }
        int deleted = deviceMapper.deleteBatchIds(ids);
        evictStats();
        log.info("删除设备 {} 台，ids={}", deleted, ids);
        return deleted;
    }

    /**
     * 设备替换：现场换了新的物理表，编号变了但要保留历史数据。
     *
     * <p>实现上<b>直接改原记录的编号</b>，而不是新建一条再迁移数据：
     * 时序数据、告警记录都按 device_id 关联，id 不变历史天然连续。
     * 代价是旧编号不再可查——所以这里清空指标快照与上报时间，
     * 避免新表还没上报就显示着旧表的数据。
     */
    public void replace(Long id, DeviceDto.ReplaceRequest request) {
        DevDevice exists = deviceMapper.selectById(id);
        if (exists == null) {
            throw new BizException(ResultCode.NOT_FOUND, "设备不存在或已被删除");
        }
        if (exists.getDeviceNo().equals(request.getNewDeviceNo())) {
            throw new BizException(ResultCode.PARAM_INVALID, "新编号与当前编号相同");
        }
        ensureDeviceNoAvailable(request.getNewDeviceNo(), id);

        deviceMapper.update(null, Wrappers.<DevDevice>lambdaUpdate()
                .eq(DevDevice::getId, id)
                .set(DevDevice::getDeviceNo, request.getNewDeviceNo())
                .set(DevDevice::getStatus, 0)
                .set(DevDevice::getLastMetrics, null)
                .set(DevDevice::getLastReportAt, null));

        evictStats();
        log.info("设备替换 id={} 旧编号={} 新编号={} 备注={}", id, exists.getDeviceNo(),
                request.getNewDeviceNo(), request.getRemark());
    }

    /* ==================== 导出 ==================== */

    /**
     * 导出 CSV。
     *
     * <p>用 CSV 而不是 xlsx：不需要引入 POI（一个 10MB 的依赖），
     * Excel 双击也能直接打开。开头写 UTF-8 BOM，否则中文在 Excel 里是乱码——
     * 这是个只在 Windows + Excel 组合下才暴露、但一定会被用户投诉的问题。
     */
    public byte[] exportCsv(DeviceDto.Query query) {
        LambdaQueryWrapper<DevDevice> wrapper = buildWrapper(query);
        if (wrapper == null) {
            return csvHeader().getBytes(StandardCharsets.UTF_8);
        }
        wrapper.last("LIMIT " + EXPORT_LIMIT);
        List<DevDevice> list = deviceMapper.selectList(wrapper);
        List<DeviceDto.DeviceVO> rows = enrich(list);

        StringBuilder sb = new StringBuilder(csvHeader());
        for (DeviceDto.DeviceVO r : rows) {
            sb.append(csvCell(r.getDeviceNo())).append(',')
                    .append(csvCell(r.getDeviceName())).append(',')
                    .append(csvCell(r.getTypeName())).append(',')
                    .append(csvCell(r.getGroupName())).append(',')
                    .append(statusText(r.getStatus())).append(',')
                    .append(r.getArmStatus() != null && r.getArmStatus() == 1 ? "布防" : "撤防").append(',')
                    .append(r.getCalibrateFlag() != null && r.getCalibrateFlag() == 1 ? "需校准" : "正常").append(',')
                    .append(r.getLongitude()).append(',')
                    .append(r.getLatitude()).append(',')
                    .append(csvCell(r.getAddress())).append(',')
                    .append(r.getLastReportAt() == null ? "" : r.getLastReportAt().format(CSV_TIME))
                    .append("\r\n");
        }
        // BOM + 内容
        byte[] content = sb.toString().getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[content.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(content, 0, withBom, 3, content.length);
        return withBom;
    }

    /* ==================== 内部方法 ==================== */

    /**
     * 构造查询条件。返回 null 表示「条件自相矛盾」，调用方直接返回空结果。
     */
    private LambdaQueryWrapper<DevDevice> buildWrapper(DeviceDto.Query query) {
        LambdaQueryWrapper<DevDevice> wrapper = Wrappers.lambdaQuery();

        if (StringUtils.hasText(query.getKeyword())) {
            String kw = query.getKeyword().trim();
            // 三个字段 OR，必须用 and(...) 包起来，
            // 否则会和后面的 status 条件形成「A or B or (C and D)」，条件互相污染
            wrapper.and(w -> w.like(DevDevice::getDeviceName, kw)
                    .or().like(DevDevice::getDeviceNo, kw)
                    .or().like(DevDevice::getAddress, kw));
        }
        wrapper.eq(query.getTypeId() != null, DevDevice::getTypeId, query.getTypeId());
        wrapper.eq(query.getStatus() != null, DevDevice::getStatus, query.getStatus());
        wrapper.eq(query.getArmStatus() != null, DevDevice::getArmStatus, query.getArmStatus());
        wrapper.eq(query.getCalibrateFlag() != null, DevDevice::getCalibrateFlag, query.getCalibrateFlag());

        if (query.getGroupId() != null) {
            List<Long> groupIds = query.isIncludeSubGroup()
                    ? groupService.descendantIds(query.getGroupId())
                    : List.of(query.getGroupId());
            if (groupIds.isEmpty()) {
                return null;
            }
            wrapper.in(DevDevice::getGroupId, groupIds);
        }

        wrapper.orderByDesc(DevDevice::getId);
        return wrapper;
    }

    /**
     * 填充类型名、分组名、厂商名与告警标记。
     *
     * <p>这四张表都是小表（几十行），一次全量查回来在内存里映射，
     * 比在 SQL 里 JOIN 四张表更简单；设备量大到 JOIN 有压力时再改。
     */
    private List<DeviceDto.DeviceVO> enrich(List<DevDevice> devices) {
        if (devices == null || devices.isEmpty()) {
            return List.of();
        }

        Map<Long, DevDeviceType> typeMap = typeMapper.selectList(null).stream()
                .collect(Collectors.toMap(DevDeviceType::getId, Function.identity(), (a, b) -> a));
        Map<Long, DevGroup> groupMap = groupMapper.selectList(null).stream()
                .collect(Collectors.toMap(DevGroup::getId, Function.identity(), (a, b) -> a));
        Map<Long, DevVendor> vendorMap = vendorMapper.selectList(null).stream()
                .collect(Collectors.toMap(DevVendor::getId, Function.identity(), (a, b) -> a));
        Set<Long> alarmIds = Set.copyOf(deviceMapper.selectAlarmDeviceIds());

        List<DeviceDto.DeviceVO> result = new ArrayList<>(devices.size());
        for (DevDevice d : devices) {
            DeviceDto.DeviceVO vo = new DeviceDto.DeviceVO();
            vo.setId(d.getId());
            vo.setDeviceNo(d.getDeviceNo());
            vo.setDeviceName(d.getDeviceName());
            vo.setTypeId(d.getTypeId());
            vo.setGroupId(d.getGroupId());
            vo.setVendorId(d.getVendorId());
            vo.setLongitude(d.getLongitude());
            vo.setLatitude(d.getLatitude());
            vo.setAddress(d.getAddress());
            vo.setStatus(d.getStatus());
            vo.setArmStatus(d.getArmStatus());
            vo.setCalibrateFlag(d.getCalibrateFlag());
            vo.setInstallDate(d.getInstallDate());
            vo.setLastReportAt(d.getLastReportAt());
            vo.setCreateTime(d.getCreateTime());
            vo.setMetrics(parseMetrics(d.getLastMetrics()));
            vo.setAlarm(alarmIds.contains(d.getId()));

            DevDeviceType type = typeMap.get(d.getTypeId());
            if (type != null) {
                vo.setTypeName(type.getTypeName());
            }
            DevGroup group = groupMap.get(d.getGroupId());
            if (group != null) {
                vo.setGroupName(group.getGroupName());
                vo.setGroupPath(group.getPath());
                vo.setGroupFullName(resolveGroupFullName(group, groupMap));
            }
            DevVendor vendor = vendorMap.get(d.getVendorId());
            if (vendor != null) {
                vo.setVendorName(vendor.getVendorName());
            }
            result.add(vo);
        }
        return result;
    }


    /**
     * 把 {@code path} 里的 id 路径翻成「父分组 / 子分组」。
     *
     * <p>分组表里 {@code path} 存的是 {@code /4/5/} 这种 id 链，直接显示给用户是一串数字。
     * 这里用已经查回来的 groupMap 做映射，不额外查库。
     */
    private String resolveGroupFullName(DevGroup group, Map<Long, DevGroup> groupMap) {
        String path = group.getPath();
        if (!StringUtils.hasText(path)) {
            return group.getGroupName();
        }
        List<String> names = new ArrayList<>();
        for (String segment : path.split("/")) {
            if (segment.isBlank()) {
                continue;
            }
            try {
                DevGroup node = groupMap.get(Long.parseLong(segment.trim()));
                if (node != null) {
                    names.add(node.getGroupName());
                }
            } catch (NumberFormatException ignored) {
                // path 里出现非数字说明数据不规范，跳过这一段即可，不必让整个列表 500
            }
        }
        return names.isEmpty() ? group.getGroupName() : String.join(" / ", names);
    }

    private void copyForSave(DeviceDto.SaveRequest r, DevDevice device) {
        device.setDeviceNo(r.getDeviceNo().trim());
        device.setDeviceName(r.getDeviceName().trim());
        device.setTypeId(r.getTypeId());
        device.setProductId(r.getProductId());
        device.setGroupId(r.getGroupId());
        device.setVendorId(r.getVendorId());
        device.setLongitude(r.getLongitude());
        device.setLatitude(r.getLatitude());
        device.setAddress(r.getAddress());
        device.setInstallDate(r.getInstallDate());
    }

    private void ensureDeviceNoAvailable(String deviceNo, Long excludeId) {
        Long count = deviceMapper.selectCount(Wrappers.<DevDevice>lambdaQuery()
                .eq(DevDevice::getDeviceNo, deviceNo.trim())
                .ne(excludeId != null, DevDevice::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(ResultCode.DATA_DUPLICATED, "设备编号已存在：" + deviceNo);
        }
    }

    private void ensureTypeExists(Long typeId) {
        if (typeId == null || typeMapper.selectById(typeId) == null) {
            throw new BizException(ResultCode.PARAM_INVALID, "设备类型不存在，请重新选择");
        }
    }

    private void evictStats() {
        redis.delete(RedisKeys.deviceStats());
    }

    /**
     * 解析指标快照。脏数据不抛异常：一条坏 JSON 不该让整个列表 500。
     */
    private Map<String, Object> parseMetrics(String json) {
        if (!StringUtils.hasText(json)) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            log.debug("设备指标快照解析失败，已忽略：{}", json);
            return Collections.emptyMap();
        }
    }

    private String statusText(Integer status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case 1 -> "在线";
            case 2 -> "禁用";
            default -> "离线";
        };
    }

    private String csvHeader() {
        return "设备编号,设备名称,设备类型,所属分组,状态,布防,校准,经度,纬度,安装地址,最后上报\r\n";
    }

    /**
     * CSV 字段转义：含逗号/引号/换行的值必须包在双引号里，内部引号翻倍。
     */
    private String csvCell(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }

    private long orZero(Long value) {
        return value == null ? 0L : value;
    }
}

package com.iot.device.controller;

import com.iot.common.api.PageResult;
import com.iot.common.api.R;
import com.iot.common.constant.AuthHeaders;
import com.iot.device.dto.DeviceDto;
import com.iot.device.service.DeviceService;
import com.iot.device.support.RoleGuard;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 设备台账接口。
 *
 * <p>全部经网关访问（9000），路径前缀 {@code /api/v1/devices}。
 * 方法内不写 try-catch：异常统一由 {@code GlobalExceptionHandler} 转成 R 结构。
 *
 * @author iot-platform
 */
@RestController
@RequestMapping("/api/v1/devices")
public class DeviceController {

    private final DeviceService deviceService;

    public DeviceController(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    /**
     * 分页查询。支持关键字、类型、分组（含子分组）、状态、布防、校准筛选。
     */
    @GetMapping
    public R<PageResult<DeviceDto.DeviceVO>> page(DeviceDto.Query query) {
        return R.ok(deviceService.page(query));
    }

    /**
     * 首页 8 个统计卡。
     *
     * <p>注意路径在 {@code {id}} 之前不会被误匹配：Spring 的路径匹配器会优先选择
     * 字面量更精确的映射，{@code /stats} 不会被当成 id=stats。
     */
    @GetMapping("/stats")
    public R<DeviceDto.StatsVO> stats() {
        return R.ok(deviceService.stats());
    }

    /**
     * 设备地图点位。
     *
     * @param minLng  视口最小经度（可选，按视口查询避免一次拉全量）
     * @param maxLng  视口最大经度
     * @param minLat  视口最小纬度
     * @param maxLat  视口最大纬度
     * @param typeId  设备类型（可选）
     * @param groupId 分组（可选，自动包含子分组）
     * @param status  状态（可选）
     */
    @GetMapping("/map")
    public R<List<DeviceDto.MapPoint>> map(@RequestParam(required = false) Double minLng,
                                           @RequestParam(required = false) Double maxLng,
                                           @RequestParam(required = false) Double minLat,
                                           @RequestParam(required = false) Double maxLat,
                                           @RequestParam(required = false) Long typeId,
                                           @RequestParam(required = false) Long groupId,
                                           @RequestParam(required = false) Integer status) {
        return R.ok(deviceService.mapPoints(minLng, maxLng, minLat, maxLat, typeId, groupId, status));
    }

    /**
     * 导出 CSV。前端用 {@code <a download>} 或 blob 下载。
     */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(DeviceDto.Query query) {
        byte[] content = deviceService.exportCsv(query);
        String filename = "设备台账-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv";
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"devices.csv\"; filename*=UTF-8''" + encoded)
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(content);
    }

    @GetMapping("/{id}")
    public R<DeviceDto.DeviceVO> detail(@PathVariable Long id) {
        return R.ok(deviceService.detail(id));
    }

    /**
     * 新增设备。仅管理员可操作。
     *
     * <p>角色校验放在方法体第一行。注意 {@code @Valid} 由 Spring 在<b>进入方法体之前</b>执行，
     * 所以非管理员提交一个字段不合法的请求时，拿到的是 400「设备编号不能为空」而不是 403。
     * 这在实践中可以接受（泄漏的只是「哪些字段必填」这类公开规则，不是数据），
     * 但要知道顺序：<b>参数校验 → 角色校验</b>。若要求严格先判角色，
     * 必须去掉 {@code @Valid} 并手工调用校验器。
     */
    @PostMapping
    public R<Long> create(@Valid @RequestBody DeviceDto.SaveRequest request,
                          @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "新增设备");
        return R.ok(deviceService.create(request), "新增成功");
    }

    /**
     * 修改设备。仅管理员可操作。
     */
    @PutMapping("/{id}")
    public R<Void> update(@PathVariable Long id,
                          @Valid @RequestBody DeviceDto.SaveRequest request,
                          @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "修改设备");
        deviceService.update(id, request);
        return R.ok(null, "保存成功");
    }

    /**
     * 批量删除。仅管理员可操作。
     */
    @PostMapping("/batch-delete")
    public R<Integer> batchDelete(@Valid @RequestBody DeviceDto.IdsRequest request,
                                  @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "删除设备");
        return R.ok(deviceService.delete(request.getIds()), "已删除");
    }

    /**
     * 单条删除。仅管理员可操作。
     */
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id,
                          @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "删除设备");
        deviceService.delete(List.of(id));
        return R.ok(null, "已删除");
    }

    /**
     * 设备替换：换物理表但保留历史数据。仅管理员可操作。
     *
     * <p>这是最容易漏的一类写接口——语义上叫「替换」，本质是改台账主键关联，
     * 影响面比普通编辑更大，权限收口不能因为它路径长得不像 CRUD 就漏掉。
     */
    @PostMapping("/{id}/replace")
    public R<Void> replace(@PathVariable Long id,
                           @Valid @RequestBody DeviceDto.ReplaceRequest request,
                           @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "设备替换");
        deviceService.replace(id, request);
        return R.ok(null, "替换成功，新编号已生效");
    }
}

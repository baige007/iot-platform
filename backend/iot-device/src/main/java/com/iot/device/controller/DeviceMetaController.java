package com.iot.device.controller;

import com.iot.common.api.R;
import com.iot.common.constant.AuthHeaders;
import com.iot.device.dto.DeviceDto;
import com.iot.device.support.RoleGuard;
import com.iot.device.service.DeviceTypeService;
import com.iot.device.service.GroupService;
import com.iot.device.entity.DevDeviceType;
import com.iot.device.entity.DevVendor;
import com.iot.device.mapper.VendorMapper;
import jakarta.validation.Valid;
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

import java.util.List;

/**
 * 设备类型、分组、厂商等「字典类」接口。
 *
 * <p>和台账接口分开放：这些是小表、低频写、几乎全量返回，
 * 与设备列表的分页查询是完全不同的访问模式，混在一个 Controller 里只会越写越乱。
 *
 * <p><b>读接口开放给所有已登录用户，写接口一律 ADMIN</b>：类型和分组是全局共享的字典，
 * 运维改一个类型名会同时影响所有引用它的设备，属于「影响面被低估」的写操作。
 *
 * @author iot-platform
 */
@RestController
@RequestMapping("/api/v1")
public class DeviceMetaController {

    private final DeviceTypeService typeService;

    private final GroupService groupService;

    private final VendorMapper vendorMapper;

    public DeviceMetaController(DeviceTypeService typeService,
                                GroupService groupService,
                                VendorMapper vendorMapper) {
        this.typeService = typeService;
        this.groupService = groupService;
        this.vendorMapper = vendorMapper;
    }

    /* ---------------- 设备类型 ---------------- */

    @GetMapping("/device-types")
    public R<List<DevDeviceType>> types() {
        return R.ok(typeService.list());
    }

    @PostMapping("/device-types")
    public R<Long> createType(@Valid @RequestBody DeviceDto.TypeSaveRequest request,
                              @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "新增设备类型");
        return R.ok(typeService.create(request), "新增成功");
    }

    @PutMapping("/device-types/{id}")
    public R<Void> updateType(@PathVariable Long id,
                              @Valid @RequestBody DeviceDto.TypeSaveRequest request,
                              @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "修改设备类型");
        typeService.update(id, request);
        return R.ok(null, "保存成功");
    }

    @DeleteMapping("/device-types/{id}")
    public R<Void> deleteType(@PathVariable Long id,
                              @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "删除设备类型");
        typeService.delete(id);
        return R.ok(null, "已删除");
    }

    /* ---------------- 分组树 ---------------- */

    /**
     * 分组树。
     *
     * @param groupType 1 行业分组 / 2 区域分组；不传返回两种混排（仅调试）
     */
    @GetMapping("/device-groups/tree")
    public R<List<DeviceDto.GroupNode>> groupTree(@RequestParam(required = false) Integer groupType) {
        return R.ok(groupService.tree(groupType));
    }

    @PostMapping("/device-groups")
    public R<Long> createGroup(@Valid @RequestBody DeviceDto.GroupSaveRequest request,
                               @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "新增设备分组");
        return R.ok(groupService.create(request), "新增成功");
    }

    @PutMapping("/device-groups/{id}")
    public R<Void> updateGroup(@PathVariable Long id,
                               @Valid @RequestBody DeviceDto.GroupSaveRequest request,
                               @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "修改设备分组");
        groupService.update(id, request);
        return R.ok(null, "保存成功");
    }

    @DeleteMapping("/device-groups/{id}")
    public R<Void> deleteGroup(@PathVariable Long id,
                               @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        RoleGuard.requireAdmin(roles, "删除设备分组");
        groupService.delete(id);
        return R.ok(null, "已删除");
    }

    /* ---------------- 厂商 ---------------- */

    @GetMapping("/vendors")
    public R<List<DevVendor>> vendors() {
        return R.ok(vendorMapper.selectList(null));
    }
}

package com.iot.alarm.controller;

import com.iot.alarm.dto.AlarmDto;
import com.iot.alarm.service.AlarmService;
import com.iot.alarm.support.OperatorSupport;
import com.iot.common.api.PageResult;
import com.iot.common.api.R;
import com.iot.common.constant.AuthHeaders;
import jakarta.validation.Valid;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 告警管理接口。
 *
 * <p>全部经网关访问（9000），路径前缀 {@code /api/v1/alarms}——
 * 网关里这条路由在步骤 1 就预留了（{@code iot-alarm} 服务名），本次把服务填上即通。
 *
 * <p>没有 DELETE 接口：告警是审计数据，只允许状态流转，不允许删除（理由见 AlarmRecord 注释）。
 *
 * @author iot-platform
 */
@RestController
@RequestMapping("/api/v1/alarms")
public class AlarmController {

    private final AlarmService alarmService;

    public AlarmController(AlarmService alarmService) {
        this.alarmService = alarmService;
    }

    /**
     * 分页查询。
     *
     * <p>支持级别、状态、未闭环、设备、指标、关键字、时间范围。
     * 条件全部是可选，不传即不过滤。
     */
    @GetMapping
    public R<PageResult<AlarmDto.AlarmVO>> page(AlarmDto.Query query) {
        return R.ok(alarmService.page(query));
    }

    /**
     * 顶部统计卡。
     *
     * <p>路径顺序上放在 {@code /{id}} 之前：Spring 的路径匹配优先精确字面量，
     * 所以 {@code /stats} 不会被当成 id=stats 解析。
     */
    @GetMapping("/stats")
    public R<AlarmDto.StatsVO> stats() {
        return R.ok(alarmService.stats());
    }

    @GetMapping("/{id}")
    public R<AlarmDto.AlarmVO> detail(@PathVariable Long id) {
        return R.ok(alarmService.detail(id));
    }

    /**
     * 确认告警：待处理 → 处置中。
     */
    @PostMapping("/{id}/confirm")
    public R<Void> confirm(@PathVariable Long id,
                           @RequestHeader(value = AuthHeaders.USER_ID, required = false) String userId) {
        alarmService.confirm(id, OperatorSupport.requireUserId(userId));
        return R.ok(null, "已确认，告警进入处置中");
    }

    /**
     * 处置完成：→ 已处置。必须填写处置说明。
     */
    @PostMapping("/{id}/handle")
    public R<Void> handle(@PathVariable Long id,
                          @Valid @RequestBody AlarmDto.HandleRequest request,
                          @RequestHeader(value = AuthHeaders.USER_ID, required = false) String userId) {
        alarmService.handle(id, request.getRemark(), OperatorSupport.requireUserId(userId));
        return R.ok(null, "处置完成");
    }

    /**
     * 标记误报：→ 误报。仅管理员可操作。
     */
    @PostMapping("/{id}/false-alarm")
    public R<Void> markFalseAlarm(@PathVariable Long id,
                                  @Valid @RequestBody AlarmDto.HandleRequest request,
                                  @RequestHeader(value = AuthHeaders.USER_ID, required = false) String userId,
                                  @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        OperatorSupport.requireAdmin(roles, "标记误报");
        alarmService.markFalseAlarm(id, request.getRemark(), OperatorSupport.requireUserId(userId));
        return R.ok(null, "已标记为误报");
    }

    /**
     * 单条复原：已处置 / 误报 → 待处理。仅管理员可操作。
     *
     * <p>与批量复原共用 {@link AlarmService#restore}，保证单条和批量走的是同一套规则。
     */
    @PostMapping("/{id}/restore")
    public R<Void> restore(@PathVariable Long id,
                           @RequestHeader(value = AuthHeaders.USER_ID, required = false) String userId,
                           @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        OperatorSupport.requireAdmin(roles, "复原告警");
        alarmService.restore(id, OperatorSupport.requireUserId(userId));
        return R.ok(null, "已复原为待处理");
    }

    /**
     * 批量处理：确认 / 处置 / 标记误报 / 复原，一次请求处理最多 200 条。
     *
     * <p>权限不在这里统一收口，而是按 {@code action} 下沉到 Service：
     * 确认与处置对登录用户开放，标记误报与复原仅 ADMIN。
     * 返回一个逐条结果列表，前端能把「哪几条没成功、为什么」直接展示出来。
     *
     * <p>注意顺序仍是「参数校验 → 业务逻辑」：{@code @Valid} 在进入方法体前执行，
     * 所以非管理员提交非法 ids 时拿到的是 400 而不是 403（与设备模块同一口径）。
     */
    @PostMapping("/batch")
    public R<AlarmDto.BatchResult> batch(@Valid @RequestBody AlarmDto.BatchRequest request,
                                         @RequestHeader(value = AuthHeaders.USER_ID, required = false) String userId,
                                         @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        return R.ok(alarmService.batch(request,
                OperatorSupport.requireUserId(userId),
                OperatorSupport.isAdmin(roles)), "批量处理完成");
    }

    /**
     * 告警趋势：供监测概览的折线图使用。
     *
     * @param days 回溯天数，默认 7
     * @param unit day（按天）或 hour（按小时）
     */
    @GetMapping("/trend")
    public R<List<AlarmDto.TrendPoint>> trend(@RequestParam(defaultValue = "7") int days,
                                              @RequestParam(defaultValue = "day") String unit) {
        return R.ok(alarmService.trend(days, unit));
    }

    /**
     * 高发设备排行。
     */
    @GetMapping("/top-devices")
    public R<List<AlarmDto.TopDeviceVO>> topDevices(@RequestParam(defaultValue = "7") int days,
                                                    @RequestParam(defaultValue = "8") int limit) {
        return R.ok(alarmService.topDevices(days, limit));
    }
}

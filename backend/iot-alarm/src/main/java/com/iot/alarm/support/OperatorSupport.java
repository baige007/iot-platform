package com.iot.alarm.support;

import com.iot.common.api.ResultCode;
import com.iot.common.constant.AuthHeaders;
import com.iot.common.exception.BizException;

/**
 * 从网关透传的身份头里取当前操作人。
 *
 * <p>告警的每一次状态变更都要记「谁做的」，所以取不到用户 id 时直接拒绝，
 * 而不是写个 null 混过去——一条不知道谁处置的告警，等于没有处置记录。
 *
 * <p>为什么不复用设备服务的 {@code RoleGuard}：那是设备模块的 internal 类，
 * 跨服务直接依赖会把「删设备要 ADMIN」这种设备侧的授权规则带到告警侧。
 * 授权规则应该跟着业务走，两个服务各留一份，差异可以各自演进。
 *
 * @author iot-platform
 */
public final class OperatorSupport {

    private OperatorSupport() {
    }

    /**
     * 取当前用户 id，取不到抛 401。
     *
     * <p>正常情况下网关必然注入该头；取不到只有两种可能：
     * 有人绕过网关直接访问服务端口，或网关配置被改坏了。
     * 两种情况都应该拒绝，而不是放行。
     */
    public static Long requireUserId(String header) {
        if (header == null || header.isBlank()) {
            throw new BizException(ResultCode.UNAUTHORIZED, "无法识别当前操作人，请重新登录");
        }
        try {
            return Long.parseLong(header.trim());
        } catch (NumberFormatException e) {
            throw new BizException(ResultCode.UNAUTHORIZED, "身份信息格式异常，请重新登录");
        }
    }

    /**
     * 是否管理员。
     */
    public static boolean isAdmin(String rolesHeader) {
        if (rolesHeader == null || rolesHeader.isBlank()) {
            return false;
        }
        for (String role : rolesHeader.split(",")) {
            if ("ADMIN".equalsIgnoreCase(role.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 要求管理员。
     *
     * <p>用在「标记误报」上：误报会进入统计口径，并成为调整阈值的依据，
     * 属于影响全局判断的动作，普通运维不能单方面否定一条告警。
     */
    public static void requireAdmin(String rolesHeader, String action) {
        if (!isAdmin(rolesHeader)) {
            throw new BizException(ResultCode.FORBIDDEN, "没有权限执行「" + action + "」，请联系管理员");
        }
    }
}

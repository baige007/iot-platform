package com.iot.device.support;

import com.iot.common.api.ResultCode;
import com.iot.common.constant.AuthHeaders;
import com.iot.common.exception.BizException;

/**
 * 基于网关透传角色的轻量授权。
 *
 * <h3>为什么不用 Spring Security</h3>
 * 本项目已经由网关完成「认证」（验签 + 白名单 + 吊销校验），服务端只需要
 * 「授权」这一小步。引入 Spring Security 会带来过滤器链、SecurityContext、
 * 与 WebFlux 的兼容等一堆代价，而这里真正需要判断的只有一句话：
 * 这个角色能不能做这件事。
 *
 * <h3>权限码怎么用</h3>
 * 种子数据里角色带 {@code device:read / device:write / device:delete} 这样的权限码。
 * 当前实现按<b>角色</b>判断（删除仅限 ADMIN），原因是权限码目前只写进了登录响应，
 * 没有进 JWT；若要做按钮级权限，正确做法是把权限码也放进 token 的 claims，
 * 由网关注入 {@code X-User-Perms} 头，这里再按权限码判断。
 *
 * @author iot-platform
 */
public final class RoleGuard {

    private RoleGuard() {
    }

    /**
     * 是否管理员。角色头由网关注入，多个角色用逗号分隔。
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
     * 要求管理员，否则抛 403。
     *
     * @param rolesHeader 网关注入的 {@link AuthHeaders#ROLES}
     * @param action      操作名，用于拼提示语
     */
    public static void requireAdmin(String rolesHeader, String action) {
        if (!isAdmin(rolesHeader)) {
            throw new BizException(ResultCode.FORBIDDEN, "没有权限执行「" + action + "」，请联系管理员");
        }
    }

    /**
     * 取当前用户 id（可能为 null，用于审计日志）。
     */
    public static Long userId(String userIdHeader) {
        if (userIdHeader == null || userIdHeader.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(userIdHeader.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

package com.iot.common.api;

/**
 * 统一响应码。
 *
 * <p>编码规则：<b>前三位对齐 HTTP 语义，后两位为业务细分</b>。
 * 例如 {@code 40101} 表示 HTTP 401（未认证）下的第 1 个细分场景「口令错误」。
 * 这样前端可以在拦截器里用 {@code code / 100 == 4} 做粗粒度判断，
 * 又能在具体页面用完整 code 做精确提示，不必维护两套枚举。
 *
 * <p>约定：{@code 0} 为成功，其余均为失败。不要用 200 当成功码，
 * 否则「HTTP 200 但业务失败」与「HTTP 200 业务成功」在前端无法区分。
 *
 * @author iot-platform
 */
public enum ResultCode {

    /* ---------------- 成功 ---------------- */
    SUCCESS(0, "操作成功"),

    /* ---------------- 通用错误 4xx ---------------- */
    PARAM_INVALID(400, "请求参数不合法"),
    UNAUTHORIZED(401, "未登录或登录已过期"),
    FORBIDDEN(403, "没有操作权限"),
    NOT_FOUND(404, "请求的资源不存在"),
    METHOD_NOT_ALLOWED(405, "请求方法不支持"),
    TOO_MANY_REQUESTS(429, "请求过于频繁，请稍后再试"),

    /* ---------------- 认证细分 401xx ---------------- */
    LOGIN_FAILED(40101, "用户名或口令错误"),
    ACCOUNT_DISABLED(40102, "账号已被停用"),
    ACCOUNT_LOCKED(40103, "账号已被锁定，请稍后再试"),
    CAPTCHA_INVALID(40104, "滑块验证未通过，请重试"),
    TOKEN_INVALID(40105, "登录凭证无效"),

    /* ---------------- 业务冲突 409xx ---------------- */
    DATA_DUPLICATED(40901, "数据已存在"),
    DATA_REFERENCED(40902, "数据被引用，无法删除"),
    /**
     * 状态已变更：并发场景专用。
     *
     * <p>典型例子是两个人同时点「确认」，或用户开着旧页面点了处置而告警已被别人闭环。
     * 这种情况既不是参数错（400），也不是服务端错（500），
     * 单独给一个码，前端才能提示「请刷新」而不是「系统繁忙」。
     */
    STATE_CONFLICT(40903, "数据状态已变更，请刷新后重试"),

    /* ---------------- 国密 500xx ---------------- */
    SM_ENCRYPT_FAILED(50001, "国密加密失败"),
    SM_DECRYPT_FAILED(50002, "国密解密失败"),
    SM_VERIFY_FAILED(50003, "国密验签未通过"),

    /* ---------------- 服务端 5xx ---------------- */
    BIZ_ERROR(500, "业务处理失败"),
    SYSTEM_ERROR(50000, "系统繁忙，请稍后重试"),
    REMOTE_CALL_FAILED(50004, "依赖服务调用失败");

    private final int code;
    private final String message;

    ResultCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}

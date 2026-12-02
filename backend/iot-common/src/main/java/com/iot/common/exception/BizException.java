package com.iot.common.exception;

import com.iot.common.api.ResultCode;

/**
 * 业务异常。
 *
 * <p>用于表达「用户能看懂、且不需要排查代码」的失败，例如：
 * 设备编号重复、账号被锁定、滑块验证失败。
 *
 * <p>约定：
 * <ul>
 *   <li>抛出本异常 → 全局异常处理器直接取 {@code code} 与 {@code message} 返回，
 *       不打印堆栈，不打 error 日志（避免业务校验刷爆日志）；</li>
 *   <li>程序缺陷、依赖超时等「需要人排查」的问题，抛出普通 {@code RuntimeException} 或
 *       让框架异常自然上抛，由兜底 handler 记录 error 日志。</li>
 * </ul>
 *
 * <p>不要用它做流程控制（例如「查不到就抛异常」，然后在外层 catch 里当作 if 用），
 * 这是最常见的滥用方式，会污染异常栈、拖慢性能。
 *
 * @author iot-platform
 */
public class BizException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 业务码，见 {@link ResultCode} */
    private final int code;

    public BizException(ResultCode resultCode) {
        super(resultCode.getMessage());
        this.code = resultCode.getCode();
    }

    public BizException(ResultCode resultCode, String message) {
        super(message);
        this.code = resultCode.getCode();
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public BizException(ResultCode resultCode, String message, Throwable cause) {
        super(message, cause);
        this.code = resultCode.getCode();
    }

    public int getCode() {
        return code;
    }

    /**
     * 业务异常不需要堆栈：它表达的是可预期的分支，不是缺陷。
     * 关掉堆栈填充能显著降低高频抛出的开销（实测单次从微秒级降到纳秒级）。
     */
    @Override
    public synchronized Throwable fillInStackTrace() {
        return this;
    }

    /* ---------------- 快捷构造 ---------------- */

    public static BizException of(ResultCode resultCode) {
        return new BizException(resultCode);
    }

    public static BizException of(ResultCode resultCode, String message) {
        return new BizException(resultCode, message);
    }

    public static BizException paramInvalid(String message) {
        return new BizException(ResultCode.PARAM_INVALID, message);
    }

    public static BizException unauthorized(String message) {
        return new BizException(ResultCode.UNAUTHORIZED, message);
    }

    public static BizException forbidden(String message) {
        return new BizException(ResultCode.FORBIDDEN, message);
    }
}

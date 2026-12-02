package com.iot.common.api;

import java.io.Serializable;

/**
 * 统一响应体。
 *
 * <p>所有 HTTP 接口（网关、认证、设备、数据、告警）一律返回本结构，
 * 前端只需写一个通用拦截器，不需要为每个接口判断字段名。
 *
 * <pre>
 * {
 *   "code": 0,
 *   "message": "操作成功",
 *   "data": { ... },
 *   "timestamp": 1764489600000
 * }
 * </pre>
 *
 * <p>设计取舍：业务失败也返回 HTTP 200，失败信息放在 {@code code} 里。
 * 理由是 HTTP 状态码表达的是「HTTP 语义」，而「设备编号已存在」属于业务语义，
 * 硬塞进 4xx 会让前端无法区分「网络/网关层错误」与「业务校验失败」。
 * 真正的 401 / 403 由网关在鉴权阶段直接拦截并返回对应状态码。
 *
 * @param <T> 业务数据类型
 * @author iot-platform
 */
public class R<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 业务码，0 表示成功 */
    private int code;

    /** 提示信息，可直接展示给用户 */
    private String message;

    /** 业务数据，失败时为 null */
    private T data;

    /** 服务端时间戳（毫秒），便于前端排查时钟与缓存问题 */
    private long timestamp;

    public R() {
        this.timestamp = System.currentTimeMillis();
    }

    public R(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
        this.timestamp = System.currentTimeMillis();
    }

    /* ---------------- 成功 ---------------- */

    public static <T> R<T> ok() {
        return new R<>(ResultCode.SUCCESS.getCode(), ResultCode.SUCCESS.getMessage(), null);
    }

    public static <T> R<T> ok(T data) {
        return new R<>(ResultCode.SUCCESS.getCode(), ResultCode.SUCCESS.getMessage(), data);
    }

    public static <T> R<T> ok(T data, String message) {
        return new R<>(ResultCode.SUCCESS.getCode(), message, data);
    }

    /* ---------------- 失败 ---------------- */

    public static <T> R<T> fail(ResultCode resultCode) {
        return new R<>(resultCode.getCode(), resultCode.getMessage(), null);
    }

    public static <T> R<T> fail(ResultCode resultCode, String message) {
        return new R<>(resultCode.getCode(), message, null);
    }

    public static <T> R<T> fail(int code, String message) {
        return new R<>(code, message, null);
    }

    /**
     * 是否成功。
     */
    public boolean isSuccess() {
        return this.code == ResultCode.SUCCESS.getCode();
    }

    /* ---------------- getter / setter ---------------- */

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    @Override
    public String toString() {
        return "R{code=" + code + ", message='" + message + "', timestamp=" + timestamp + '}';
    }
}

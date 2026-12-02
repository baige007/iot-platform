package com.iot.common.exception;

import com.iot.common.api.R;
import com.iot.common.api.ResultCode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

/**
 * 全局异常处理器。
 *
 * <p>把散落在各 Controller 的 try-catch 收敛到一处，保证：
 * <ol>
 *   <li>响应结构永远一致，前端拦截器只需处理一种格式；</li>
 *   <li>堆栈只记在服务端，绝不返回给前端（防止泄露表名、SQL、内网路径）；</li>
 *   <li>业务校验类异常不记 error 日志，避免正常用户操作把日志刷爆。</li>
 * </ol>
 *
 * <h3>状态码策略</h3>
 * <ul>
 *   <li>业务异常（{@link BizException}）→ HTTP 200，失败原因在 {@code code}；</li>
 *   <li>参数校验失败 → HTTP 400，便于网关与监控直接按状态码统计；</li>
 *   <li>未预期异常 → HTTP 500，同时打 error 日志并带堆栈。</li>
 * </ul>
 *
 * <p>注意：本类依赖 Spring MVC。若某服务使用 WebFlux（如网关），
 * 不要扫到本包，否则启动时因缺少 MVC 上下文而报错。
 *
 * @author iot-platform
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 业务异常。
     */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<R<Void>> handleBizException(BizException e) {
        // 业务异常是可预期分支，用 warn 级别留痕即可，不打印堆栈
        log.warn("业务异常 code={} message={}", e.getCode(), e.getMessage());
        return ResponseEntity.ok(R.fail(e.getCode(), e.getMessage()));
    }

    /**
     * @RequestBody 参数校验失败（@Valid 修饰的对象）。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<R<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(this::formatFieldError)
                .collect(Collectors.joining("；"));
        log.warn("参数校验失败：{}", detail);
        return ResponseEntity.badRequest()
                .body(R.fail(ResultCode.PARAM_INVALID, detail.isEmpty() ? ResultCode.PARAM_INVALID.getMessage() : detail));
    }

    /**
     * 表单 / Query 对象绑定校验失败。
     */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<R<Void>> handleBindException(BindException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(this::formatFieldError)
                .collect(Collectors.joining("；"));
        log.warn("参数绑定失败：{}", detail);
        return ResponseEntity.badRequest()
                .body(R.fail(ResultCode.PARAM_INVALID, detail.isEmpty() ? ResultCode.PARAM_INVALID.getMessage() : detail));
    }

    /**
     * 方法参数上的约束校验失败（@Validated + @NotBlank 等直接标在参数上）。
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<R<Void>> handleConstraintViolation(ConstraintViolationException e) {
        String detail = e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("；"));
        log.warn("参数约束校验失败：{}", detail);
        return ResponseEntity.badRequest()
                .body(R.fail(ResultCode.PARAM_INVALID, detail.isEmpty() ? ResultCode.PARAM_INVALID.getMessage() : detail));
    }

    /**
     * 缺少必填请求参数。
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<R<Void>> handleMissingParam(MissingServletRequestParameterException e) {
        String msg = "缺少必填参数：" + e.getParameterName();
        log.warn(msg);
        return ResponseEntity.badRequest().body(R.fail(ResultCode.PARAM_INVALID, msg));
    }

    /**
     * 参数类型不匹配，例如把 {@code abc} 传给 Long 型 deviceId。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<R<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        String msg = "参数类型不正确：" + e.getName();
        log.warn("{}，实际值={}", msg, e.getValue());
        return ResponseEntity.badRequest().body(R.fail(ResultCode.PARAM_INVALID, msg));
    }

    /**
     * 请求体不是合法 JSON。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<R<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败：{}", e.getMessage());
        return ResponseEntity.badRequest().body(R.fail(ResultCode.PARAM_INVALID, "请求体格式错误，请检查 JSON 结构"));
    }

    /**
     * 请求方法不支持，例如用 GET 调 POST 接口。
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<R<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持：{}", e.getMessage());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(R.fail(ResultCode.METHOD_NOT_ALLOWED));
    }

    /**
     * 路径不存在。
     *
     * <p>Spring Boot 3.2 起，未匹配到任何 Controller 的请求会抛
     * {@code NoResourceFoundException}（它继承自 ServletException，不是 ErrorResponseException）。
     * 如果只写一个 {@code @ExceptionHandler(Exception.class)} 兜底，
     * 这些 404 会被当成「未预期异常」返回 500 + 「系统繁忙」——
     * 前端把拼错的接口路径当成服务端故障，排查方向从一开始就是错的。
     */
    @ExceptionHandler({
            org.springframework.web.servlet.resource.NoResourceFoundException.class,
            org.springframework.web.servlet.NoHandlerFoundException.class
    })
    public ResponseEntity<R<Void>> handleNotFound(Exception e) {
        log.warn("请求的路径不存在：{}", e.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(R.fail(ResultCode.NOT_FOUND));
    }

    /**
     * 兜底：任何未预期异常。
     *
     * <p>对外统一返回「系统繁忙」，具体异常只进日志。
     * 这是安全底线——不要把 {@code e.getMessage()} 直接返回给前端，
     * 它可能包含 SQL 片段、绝对路径、内网 IP。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<R<Void>> handleException(Exception e) {
        log.error("未预期异常，需要人工排查", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(R.fail(ResultCode.SYSTEM_ERROR));
    }

    /**
     * 字段错误格式化：{@code 字段名: 提示}，前端可直接展示。
     */
    private String formatFieldError(FieldError fieldError) {
        return fieldError.getField() + ": " + fieldError.getDefaultMessage();
    }
}

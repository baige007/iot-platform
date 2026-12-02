package com.iot.gateway.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iot.common.api.R;
import com.iot.common.api.ResultCode;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * 网关内的统一响应输出。
 *
 * <p>为什么不复用 {@code iot-common} 的 {@code GlobalExceptionHandler}：
 * 那个类基于 Spring MVC 的 {@code @RestControllerAdvice}，而网关是 WebFlux 技术栈，
 * 两者不兼容。网关的失败响应必须在过滤器里直接写出去。
 *
 * <p><b>手工补 CORS 头的原因</b>（这一条很容易被忽略，但会直接卡住前端联调）：
 * 浏览器的跨域请求如果被网关以 401 拒绝，而响应里没有
 * {@code Access-Control-Allow-Origin}，前端看到的报错是
 * <i>"CORS policy: No 'Access-Control-Allow-Origin' header"</i>，
 * 而不是 401。开发者会误以为是跨域配置写错，实际是鉴权失败。
 * Spring Cloud Gateway 的 {@code globalcors} 只对正常路由生效，
 * 全局过滤器里直接写出的响应不经过它，所以这里必须手动补上。
 *
 * @author iot-platform
 */
public final class GatewayResponses {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private GatewayResponses() {
    }

    /**
     * 401：未登录 / 凭证无效 / 凭证已失效。
     *
     * @param exchange 当前交换
     * @param code     细分错误码（40105 凭证无效等）
     * @param message  给用户看的提示
     */
    public static Mono<Void> unauthorized(ServerWebExchange exchange, ResultCode code, String message) {
        return write(exchange, HttpStatus.UNAUTHORIZED, code, message);
    }

    /**
     * 把 {@link R} 结构写入响应体。
     *
     * @param exchange 当前交换
     * @param status   HTTP 状态码
     * @param code     业务码
     * @param message  提示信息
     */
    public static Mono<Void> write(ServerWebExchange exchange,
                                   HttpStatus status,
                                   ResultCode code,
                                   String message) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            // 下游已经开始回写数据，再写会抛 IllegalStateException。这种情况无解，只能放弃
            return Mono.empty();
        }

        response.setStatusCode(status);
        HttpHeaders headers = response.getHeaders();
        headers.setContentType(new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8));
        // 鉴权失败的结果绝不能缓存，否则用户重新登录后仍会拿到旧的 401
        headers.setCacheControl("no-store");

        // 跨域场景下补上 CORS 头，否则前端只能看到 CORS 报错，看不到 401
        String origin = exchange.getRequest().getHeaders().getOrigin();
        if (origin != null && !origin.isBlank()) {
            headers.set(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin);
            headers.set(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
            headers.set(HttpHeaders.VARY, HttpHeaders.ORIGIN);
        }

        byte[] bytes;
        try {
            bytes = MAPPER.writeValueAsBytes(R.fail(code, message));
        } catch (JsonProcessingException e) {
            // 序列化一个固定结构的对象不该失败；真失败了也要让客户端拿到可读内容
            bytes = ("{\"code\":" + code.getCode() + ",\"message\":\"" + message + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }
}

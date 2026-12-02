package com.iot.gateway.filter;

import com.iot.common.api.ResultCode;
import com.iot.common.constant.AuthHeaders;
import com.iot.common.constant.RedisKeys;
import com.iot.common.security.JwtUtil;
import com.iot.gateway.config.GatewayAuthProperties;
import com.iot.gateway.support.GatewayResponses;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 全局 JWT 鉴权过滤器。
 *
 * <h3>一个请求经历的完整判定</h3>
 * <pre>
 *   白名单路径 ────────────────► 直接放行
 *   OPTIONS 预检 ──────────────► 直接放行（浏览器预检不带 Authorization）
 *   无 token ──────────────────► 401 未登录
 *   验签失败 / 已过期 ─────────► 401 凭证无效 / 已过期
 *   Redis 白名单无此 jti ──────► 401 凭证已失效（退出登录、被踢下线走这里）
 *   全部通过 ──────────────────► 注入身份头，转发给下游服务
 * </pre>
 *
 * <h3>为什么过滤器要「先删头再写头」</h3>
 * 客户端完全可以在请求里自己塞一个 {@code X-User-Id: 1}。如果网关只是「追加」头，
 * 下游拿到两个同名头，取值顺序取决于实现，攻击者就有机会冒充管理员。
 * 因此无论走不走白名单，先把这几个头一律删掉，通过鉴权后再由网关写入可信值。
 *
 * <h3>Redis 不可用时的策略：拒绝（fail-closed）</h3>
 * 白名单查不到就无法判断 token 是否被吊销，此时放行等于让「已退出的 token」复活。
 * 管理后台的用户量是几十到几百级，Redis 抖动时宁可让用户看到「鉴权服务不可用」，
 * 也不要让一个本该失效的凭证继续操作设备。若将来接入的是海量 C 端设备，
 * 这个取舍需要重新评估（可以降级为「只验签、跳过白名单」并告警）。
 *
 * @author iot-platform
 */
@Component
public class JwtAuthFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtUtil jwtUtil;

    private final ReactiveStringRedisTemplate redis;

    private final AntPathMatcher pathMatcher;

    private final GatewayAuthProperties properties;

    public JwtAuthFilter(JwtUtil jwtUtil,
                         ReactiveStringRedisTemplate redis,
                         AntPathMatcher pathMatcher,
                         GatewayAuthProperties properties) {
        this.jwtUtil = jwtUtil;
        this.redis = redis;
        this.pathMatcher = pathMatcher;
        this.properties = properties;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getPath().pathWithinApplication().value();

        // 1. CORS 预检直接放行。浏览器发 OPTIONS 时不会带 Authorization，
        //    如果这里拦下来，所有跨域请求都会在前端表现为 CORS 错误
        if (HttpMethod.OPTIONS.equals(request.getMethod())) {
            return chain.filter(exchange);
        }

        // 2. 无论后续是否鉴权，先清掉客户端可能伪造的身份头
        ServerHttpRequest.Builder builder = request.mutate()
                .headers(headers -> {
                    for (String name : AuthHeaders.ALL) {
                        headers.remove(name);
                    }
                });

        // 3. 白名单
        if (isWhitelisted(path)) {
            return chain.filter(exchange.mutate().request(builder.build()).build());
        }

        // 4. 取 token
        String token = resolveToken(request);
        if (token == null || token.isBlank()) {
            log.debug("拒绝匿名访问 path={}", path);
            return GatewayResponses.unauthorized(exchange, ResultCode.UNAUTHORIZED, "未登录或登录已过期");
        }

        // 5. 验签。过期与非法分开提示：前端对「过期」的处理是静默刷新或跳登录，
        //    对「非法」应该直接清空本地 token 并提示重新登录
        Claims claims;
        try {
            claims = jwtUtil.parse(token);
        } catch (ExpiredJwtException e) {
            log.debug("token 已过期 path={}", path);
            return GatewayResponses.unauthorized(exchange, ResultCode.UNAUTHORIZED, "登录已过期，请重新登录");
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("token 验签失败 path={} 原因={}", path, e.getMessage());
            return GatewayResponses.unauthorized(exchange, ResultCode.TOKEN_INVALID, "登录凭证无效，请重新登录");
        }

        String jti = claims.getId();
        String userId = asString(claims.get(JwtUtil.CLAIM_USER_ID));
        if (jti == null || userId == null) {
            return GatewayResponses.unauthorized(exchange, ResultCode.TOKEN_INVALID, "登录凭证不完整，请重新登录");
        }

        // 6. 查白名单：退出登录、被管理员踢下线、改密码后吊销，都体现为这里查不到
        return redis.hasKey(RedisKeys.token(jti))
                .defaultIfEmpty(Boolean.FALSE)
                .flatMap(exists -> {
                    if (!Boolean.TRUE.equals(exists)) {
                        log.info("token 已失效（不在白名单） path={} jti={} userId={}", path, jti, userId);
                        return GatewayResponses.unauthorized(exchange, ResultCode.TOKEN_INVALID,
                                "登录已失效，请重新登录");
                    }
                    ServerHttpRequest authenticated = builder
                            .header(AuthHeaders.USER_ID, userId)
                            // 用户名可能是中文，而 HTTP 头按 RFC 只允许 ASCII，
                            // 直接写会触发 Netty 的 IllegalArgumentException，因此统一 URL 编码
                            .header(AuthHeaders.USERNAME, encode(claims.getSubject()))
                            .header(AuthHeaders.ROLES, String.join(",", JwtUtil.rolesOf(claims)))
                            .header(AuthHeaders.JTI, jti)
                            .build();
                    return chain.filter(exchange.mutate().request(authenticated).build());
                })
                .onErrorResume(e -> {
                    // Redis 连不上。若下游已经开始回写数据，就不该再试图改响应
                    if (exchange.getResponse().isCommitted()) {
                        return Mono.error(e);
                    }
                    log.error("鉴权时访问 Redis 失败 path={}", path, e);
                    return GatewayResponses.write(exchange,
                            org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                            ResultCode.SYSTEM_ERROR, "鉴权服务暂时不可用，请稍后重试");
                });
    }

    /**
     * 路径是否在白名单内。
     */
    private boolean isWhitelisted(String path) {
        List<String> whitelist = properties.getWhitelist();
        if (whitelist == null || whitelist.isEmpty()) {
            return false;
        }
        for (String pattern : whitelist) {
            if (pathMatcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 从 Authorization 头取 token，兼容不带 Bearer 前缀的写法（方便 curl 测试）。
     */
    private String resolveToken(ServerHttpRequest request) {
        String authorization = request.getHeaders().getFirst("Authorization");
        if (authorization == null || authorization.isBlank()) {
            // 兼容部分前端把 token 放在自定义头里的写法
            authorization = request.getHeaders().getFirst("token");
        }
        if (authorization == null || authorization.isBlank()) {
            return null;
        }
        return authorization.startsWith(BEARER_PREFIX)
                ? authorization.substring(BEARER_PREFIX.length()).trim()
                : authorization.trim();
    }

    /**
     * 数字型 claim 经 JSON 反序列化后可能是 Integer / Long / BigInteger，
     * 统一转成字符串，避免按固定类型强转时抛 ClassCastException。
     */
    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private String encode(String value) {
        return value == null ? "" : URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * 顺序说明：必须早于 {@code RouteToRequestUrlFilter}（10000）之前执行，
     * 但也应晚于 {@code RemoveCachedBodyFilter}（-2147483647）。
     * 取 -100 是一个常见选择：足够早，又不与内置过滤器的边界值冲突。
     */
    @Override
    public int getOrder() {
        return -100;
    }
}

package com.iot.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * JWT 签发与校验。
 *
 * <p>为什么放在 common 而不是 auth 服务里：网关需要在每个请求上验签，
 * 认证服务需要签发。两边必须用同一份实现和同一个密钥，
 * 各写一份最容易出现「网关验不过自己签出来的 token」这种极难排查的问题。
 *
 * <h3>为什么是「JWT + Redis 白名单」而不是纯 JWT</h3>
 * 纯 JWT 是无状态的，签出去就收不回来——用户被停用、改了密码、管理员踢人，
 * 旧 token 在过期前依然有效。本系统在 Redis 里存一份 jti（JWT ID）白名单：
 * <ul>
 *   <li>验签通过后还要查 Redis，查不到即视为已失效；</li>
 *   <li>退出登录 = 从 Redis 删掉 jti，token 立刻作废；</li>
 *   <li>代价是每个请求多一次 Redis 读，量级在万级 QPS 内可忽略。</li>
 * </ul>
 * 这是业内最常见的折中：保留 JWT 免查库的好处，同时拿到可撤销能力。
 *
 * <p>密钥长度：HS256 要求至少 256 bit（32 字节）。配置里的 secret 太短会在启动时直接抛异常，
 * 这是故意的——宁可启动失败，也不要签出弱签名的 token。
 *
 * @author iot-platform
 */
public class JwtUtil {

    /** 载荷中的用户主键字段 */
    public static final String CLAIM_USER_ID = "uid";

    /** 载荷中的用户名段 */
    public static final String CLAIM_USERNAME = "uname";

    /**
     * 载荷中的角色码数组。
     *
     * <p>角色写进 token 而不是每次查库，是为了让网关能在转发请求时直接带上角色，
     * 下游做 {@code @PreAuthorize("hasRole('ADMIN')")} 时无需再连数据库。
     * 代价是「改了角色要等 token 过期才生效」；本系统用 Redis 白名单兜底，
     * 管理员调整角色时会删掉该用户的 jti，下一次请求即被拒绝。
     */
    public static final String CLAIM_ROLES = "roles";

    private final SecretKey secretKey;

    private final long ttlSeconds;

    /**
     * @param secret     签名密钥，至少 32 字节
     * @param ttlSeconds 有效期（秒）
     */
    public JwtUtil(String secret, long ttlSeconds) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT 密钥长度不得少于 32 字节（256 bit）");
        }
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttlSeconds = ttlSeconds;
    }

    /**
     * 签发不带角色的 token，等价于 {@code issue(userId, username, List.of())}。
     *
     * <p>保留这个重载是给「不需要角色判定的场景（如设备侧令牌）」用的，
     * 业务用户登录请走三参数版本。
     *
     * @param userId   用户主键，写进自定义字段 uid
     * @param username 用户名，写进标准 subject
     * @return 签发结果
     */
    public IssuedToken issue(Long userId, String username) {
        return issue(userId, username, List.of());
    }

    /**
     * 签发 token。
     *
     * @param userId   用户主键，写进自定义字段 uid
     * @param username 用户名，写进标准 subject
     * @param roles    角色码列表，写进自定义字段 roles
     * @return 签发结果
     */
    public IssuedToken issue(Long userId, String username, List<String> roles) {
        String jti = UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        Instant exp = now.plusSeconds(ttlSeconds);
        String token = Jwts.builder()
                .id(jti)
                .subject(username)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_USERNAME, username)
                .claim(CLAIM_ROLES, roles == null ? List.of() : roles)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(secretKey)
                .compact();
        return new IssuedToken(token, jti, ttlSeconds, exp.toEpochMilli());
    }

    /**
     * 从载荷中取角色列表。
     *
     * <p>jjwt 反序列化后是 {@code ArrayList<String>}，但类型擦除后写成 {@code List.class}
     * 取回来的是原始类型，这里显式转成字符串列表，避免调用方拿到 {@code List<Object>} 后强转报错。
     *
     * @param claims 载荷
     * @return 角色码列表，缺失时返回空列表（不返回 null，调用方省掉判空）
     */
    @SuppressWarnings("unchecked")
    public static List<String> rolesOf(Claims claims) {
        if (claims == null) {
            return List.of();
        }
        Object raw = claims.get(CLAIM_ROLES);
        if (raw instanceof Collection<?> collection) {
            return collection.stream()
                    .filter(Objects::nonNull)
                    .map(String::valueOf)
                    .toList();
        }
        return List.of();
    }

    /**
     * 解析并验签。签名不对、已过期、格式非法都会抛 {@link JwtException}。
     *
     * @param token token 字符串
     * @return 载荷
     */
    public Claims parse(String token) {
        if (token == null || token.isBlank()) {
            throw new JwtException("token 为空");
        }
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * 宽松解析：任何异常都返回 null，供过滤器判断用。
     */
    public Claims parseQuietly(String token) {
        try {
            return parse(token);
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }

    /**
     * 签发结果。
     *
     * @param token      token 字符串
     * @param jti        JWT ID，Redis 白名单的 key
     * @param expiresIn  有效期（秒）
     * @param expiresAt  过期时间戳（毫秒）
     */
    public record IssuedToken(String token, String jti, long expiresIn, long expiresAt) {
    }
}

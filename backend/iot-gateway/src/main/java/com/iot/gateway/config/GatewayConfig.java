package com.iot.gateway.config;

import com.iot.common.security.JwtUtil;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.AntPathMatcher;
import reactor.core.publisher.Mono;

/**
 * 网关 Bean 装配。
 *
 * @author iot-platform
 */
@Configuration
@EnableConfigurationProperties(GatewayAuthProperties.class)
public class GatewayConfig {

    /**
     * JWT 工具。
     *
     * <p>密钥必须与认证服务<b>完全一致</b>，否则会出现「登录成功但每个接口都 401」。
     * 生产环境两者都从配置中心（Nacos）的同一个 dataId 读取，
     * 避免改了一边忘了另一边；本机开发先各自写在 application.yml 里。
     */
    @Bean
    public JwtUtil jwtUtil(org.springframework.core.env.Environment env) {
        return new JwtUtil(
                env.getRequiredProperty("iot.jwt.secret"),
                Long.parseLong(env.getProperty("iot.jwt.ttl-seconds", "7200")));
    }

    /**
     * Ant 风格路径匹配器，供白名单判断使用。
     *
     * <p>自己 new 一个而不是注入 Spring 容器里的实例：白名单匹配是低频操作（每请求一次），
     * 用独立实例可以避免与 MVC 的路径匹配共享状态带来的干扰。
     */
    @Bean
    public AntPathMatcher antPathMatcher() {
        return new AntPathMatcher();
    }

    /**
     * 限流维度：按客户端 IP。
     *
     * <p>取 {@code X-Forwarded-For} 的第一个地址，没有则退化到直连地址。
     * 注意这个头是客户端可伪造的——真正部署在 Nginx / SLB 后面时，
     * 必须由边缘代理覆写该头、并且只信任它的值，否则攻击者换个头就绕过限流。
     * 本机演示没有反向代理，直接取直连 IP 更可靠。
     */
    @Bean
    public KeyResolver ipKeyResolver() {
        return exchange -> {
            String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return Mono.just(forwarded.split(",")[0].trim());
            }
            var remote = exchange.getRequest().getRemoteAddress();
            return Mono.just(remote == null ? "unknown" : remote.getAddress().getHostAddress());
        };
    }
}

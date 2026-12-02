package com.iot.auth.config;

import com.iot.common.crypto.Sm2Util;
import com.iot.common.security.JwtUtil;
import org.mybatis.spring.annotation.MapperScan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 认证服务的 Bean 装配。
 *
 * @author iot-platform
 */
@Configuration
@MapperScan("com.iot.auth.mapper")
public class AuthConfig {

    private static final Logger log = LoggerFactory.getLogger(AuthConfig.class);

    /**
     * JWT 工具。密钥与有效期来自配置，生产环境必须走配置中心或环境变量。
     */
    @Bean
    public JwtUtil jwtUtil(@Value("${iot.jwt.secret}") String secret,
                           @Value("${iot.jwt.ttl-seconds:7200}") long ttlSeconds) {
        return new JwtUtil(secret, ttlSeconds);
    }

    /**
     * SM2 密钥对。
     *
     * <p><b>当前实现：进程启动时随机生成，重启即换新。</b>
     * 好处是密钥不落盘、不入库，演示和答辩时讲得通；
     * 代价是重启后前端缓存的公钥失效，正在输入的口令会解不开（前端收到解密失败后刷新即可）。
     *
     * <p>生产环境应改为从密钥管理系统（HSM / KMS）加载，并支持密钥轮换与新旧并存，
     * 否则一次重启就会把正在登录的用户全部踢出去。
     */
    @Bean
    public Sm2Util.KeyPairHex sm2KeyPair() {
        Sm2Util.KeyPairHex keyPair = Sm2Util.generateKeyPair();
        log.info("SM2 密钥对已生成，公钥指纹={}", fingerprint(keyPair.publicKey()));
        return keyPair;
    }

    /**
     * 公钥指纹：取首尾各 8 位，既不泄露完整公钥，又能肉眼确认是否轮换过。
     */
    private String fingerprint(String publicKey) {
        return publicKey.substring(0, 12) + "..." + publicKey.substring(publicKey.length() - 8);
    }
}

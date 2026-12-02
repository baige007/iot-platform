package com.iot.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 认证服务启动类。
 *
 * <p>{@code scanBasePackages = "com.iot"} 是为了把 {@code com.iot.common} 下的
 * {@code GlobalExceptionHandler} 一起扫进来——所有 MVC 服务都靠它统一异常出口，
 * 每个服务各自写一份 try-catch 是最容易失控的重复代码。
 *
 * @author iot-platform
 */
@SpringBootApplication(scanBasePackages = "com.iot")
public class AuthApplication {

    public static void main(String[] args) {
        SpringApplication.run(AuthApplication.class, args);
    }
}

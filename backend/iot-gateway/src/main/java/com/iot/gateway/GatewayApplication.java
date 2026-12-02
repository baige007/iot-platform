package com.iot.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 网关启动类。
 *
 * <p>注意这里<b>没有</b>写 {@code scanBasePackages = "com.iot"}：
 * 网关是 WebFlux 技术栈，而 {@code com.iot.common.exception.GlobalExceptionHandler}
 * 依赖 Spring MVC 的注解与类。一旦把它扫进网关的容器，启动时会因为
 * 找不到 {@code ResponseBody} / {@code ExceptionHandler} 相关类型而直接失败。
 *
 * <p>网关自己的鉴权失败、限流响应，用 {@code ErrorWebExceptionHandler} 单独实现，
 * 不复用 MVC 的全局异常处理器。
 *
 * @author iot-platform
 */
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}

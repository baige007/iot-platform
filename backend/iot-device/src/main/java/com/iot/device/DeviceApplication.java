package com.iot.device;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 设备服务启动类：设备台账、设备类型、行业/区域分组、厂商。
 *
 * <p>{@code scanBasePackages = "com.iot"} 把 {@code com.iot.common} 的
 * 全局异常处理器一并扫进来，保证所有业务服务共用同一个异常出口。
 *
 * <p>{@code @MapperScan} 显式指定 Mapper 包：新同事新增 Mapper 时忘了加
 * {@code @Mapper} 也不会出现「本地能跑、换台机器就报找不到 Bean」的问题。
 *
 * @author iot-platform
 */
@SpringBootApplication(scanBasePackages = "com.iot")
@MapperScan("com.iot.device.mapper")
public class DeviceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeviceApplication.class, args);
    }
}

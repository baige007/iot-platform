package com.iot.telemetry;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 数据服务启动类：MQTT 接入、遥测入库、监测详情查询、概览统计。
 *
 * <p>需要 {@code @EnableScheduling}：离线巡检、规则缓存刷新、MQTT 断线重连
 * 都靠定时任务驱动，漏了这个注解会表现为「服务起来了但一个消息都不收」。
 *
 * @author iot-platform
 */
@EnableScheduling
@SpringBootApplication(scanBasePackages = "com.iot")
public class TelemetryApplication {

    public static void main(String[] args) {
        SpringApplication.run(TelemetryApplication.class, args);
    }
}

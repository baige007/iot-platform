package com.iot.alarm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 告警服务启动类：规则匹配、告警生成与处置流转。
 *
 * @author iot-platform
 */
@SpringBootApplication(scanBasePackages = "com.iot")
public class AlarmApplication {

    public static void main(String[] args) {
        SpringApplication.run(AlarmApplication.class, args);
    }
}

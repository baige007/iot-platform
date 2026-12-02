package com.iot.simulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 设备模拟器启动类。
 *
 * <p>它不是业务服务：不注册 Nacos、不对外提供接口，就是一个「会发 MQTT 的进程」。
 * 单独成模块而不是塞进 iot-telemetry，是为了保证<b>生产包里不会混进造数据的代码</b>——
 * 演示脚本和业务代码混在一起的后果，是某天有人误在生产上把它拉起来了。
 *
 * @author iot-platform
 */
@SpringBootApplication
public class SimulatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(SimulatorApplication.class, args);
    }
}

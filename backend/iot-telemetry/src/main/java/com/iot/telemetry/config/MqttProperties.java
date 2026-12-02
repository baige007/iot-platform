package com.iot.telemetry.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * MQTT 接入配置。
 *
 * <p>用 {@code @ConfigurationProperties} 而不是散落的 {@code @Value}：
 * 一组相关配置集中在一个类里，改错字段名时启动就报「无法绑定」，
 * 而 {@code @Value("${iot.mqtt.topic}")} 写错 key 只会在运行时拿到 null，
 * 表现为「服务正常启动但收不到任何消息」——这种问题很难查。
 *
 * @author iot-platform
 */
@Data
@Component
@ConfigurationProperties(prefix = "iot.mqtt")
public class MqttProperties {

    /** Broker 地址，如 tcp://127.0.0.1:1883 */
    private String brokerUrl = "tcp://127.0.0.1:1883";

    /** 客户端 id，多实例部署时必须各不相同 */
    private String clientId = "iot-telemetry-ingest";

    /** 订阅的主题过滤串，默认 iot/{deviceNo}/telemetry */
    private String topic = "iot/+/telemetry";

    /** QoS，1 = 至少一次。设备上报允许重复（入库按时间点幂等性由业务容忍），但不能丢 */
    private int qos = 1;

    private int keepAliveSeconds = 30;

    private int connectTimeoutSeconds = 10;
}

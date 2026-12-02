package com.iot.simulator;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 模拟器配置。
 *
 * <p>全部可以在启动时用命令行覆盖，例如：
 * <pre>
 *   java -jar iot-simulator-1.0.0.jar --sim.interval-seconds=2 --sim.fault-rate=0.3
 * </pre>
 * 答辩演示时把频率调快、故障率调高，几十秒就能看到告警冒出来。
 *
 * @author iot-platform
 */
@Data
@Component
@ConfigurationProperties(prefix = "sim")
public class SimProperties {

    private String brokerUrl = "tcp://127.0.0.1:1883";

    /**
     * 客户端 id 前缀，实际 ClientID = 前缀 + 设备编号。
     *
     * <p>每台设备一条独立连接，编号本身保证唯一；不要在这里拼随机串，
     * 否则 EMQX 客户端列表里就看不出是哪台设备了。
     * 需要同时跑多个模拟器实例时，用 {@code --sim.client-id-prefix=other} 换前缀，
     * 避免相同 ClientID 互相顶下线。
     */
    private String clientIdPrefix = "iot-simulator";

    /** MQTT 心跳（秒）：每条连接独立计时，超时由 Broker 判定离线 */
    private int keepAliveSeconds = 30;

    /** 上报周期（秒）。现场设备通常 30–300 秒，演示用 5 秒 */
    private int intervalSeconds = 5;

    /**
     * 每个设备每轮触发「异常注入」的概率。
     *
     * <p>默认 0.02：10 台设备 × 每 5 秒一轮 → 平均约 4 分钟出一次异常。
     * 设 0 则全程正常运行，适合演示「设备都在线、无告警」的平静状态。
     */
    private double faultRate = 0.02;

    /**
     * 一次异常持续几轮。
     *
     * <p>必须大于规则里的 {@code duration_seconds / interval}：
     * 「管网压力低于下限」要求连续 60 秒越界，5 秒一轮就是 12 轮。
     * 只越界一轮的话永远不会告警——这不是 bug，正是持续时长过滤在起作用。
     */
    private int faultTicks = 24;

    /** 只上报一轮就退出，用于联调时验证链路 */
    private boolean once = false;

    /** 限定只模拟这些设备编号，逗号分隔；为空表示台账里全部设备 */
    private String deviceNos = "";
}

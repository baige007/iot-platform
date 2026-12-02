package com.iot.telemetry.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 接入行为配置。
 *
 * @author iot-platform
 */
@Data
@Component
@ConfigurationProperties(prefix = "iot.ingest")
public class IngestProperties {

    /**
     * 超过多少秒没上报判定离线。
     *
     * <p>为什么是 5 分钟而不是 1 分钟：现场 4G 模组丢包、基站切换导致的一两分钟空档很常见，
     * 阈值太激进会天天误报离线，运维很快就会对这个指标失去信任。
     */
    private int offlineAfterSeconds = 300;

    /** 离线巡检间隔 */
    private long offlineScanIntervalMs = 60000L;

    /** 单条消息最多接受的指标个数，防止异常报文撑爆一次批量插入 */
    private int maxMetricsPerMessage = 32;
}

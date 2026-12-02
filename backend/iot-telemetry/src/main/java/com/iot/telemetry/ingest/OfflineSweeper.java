package com.iot.telemetry.ingest;

import com.iot.common.constant.RedisKeys;
import com.iot.telemetry.config.IngestProperties;
import com.iot.telemetry.domain.IngestDomain.DeviceBrief;
import com.iot.telemetry.mapper.IngestDeviceMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 离线判定。
 *
 * <h3>为什么离线要靠「扫」而不是靠「断开连接事件」</h3>
 * 设备挂掉的方式有很多种：正常关机、断电、断网、模组死机。
 * 前三种 Broker 能感知，但<b>后两种在 TCP 层面往往没有 FIN</b>，
 * 要等 keepalive 超时（默认 1.5 倍心跳）才发现，而且有的模组会保留半开连接很久。
 * 与其依赖连接事件，不如统一按「多久没上报」判断——这条规则对所有故障方式都成立。
 *
 * <p>同理，接入服务重启后也不需要补偿逻辑：重启时用 {@code last_report_at} 一扫，
 * 该离线的自然就被标离线了。
 *
 * @author iot-platform
 */
@Component
public class OfflineSweeper {

    private static final Logger log = LoggerFactory.getLogger(OfflineSweeper.class);

    private final IngestDeviceMapper deviceMapper;

    private final DeviceRegistry registry;

    private final StringRedisTemplate redis;

    private final IngestProperties properties;

    public OfflineSweeper(IngestDeviceMapper deviceMapper,
                          DeviceRegistry registry,
                          StringRedisTemplate redis,
                          IngestProperties properties) {
        this.deviceMapper = deviceMapper;
        this.registry = registry;
        this.redis = redis;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${iot.ingest.offline-scan-interval-ms:60000}", initialDelay = 45000)
    public void sweep() {
        LocalDateTime before = LocalDateTime.now().minusSeconds(properties.getOfflineAfterSeconds());
        List<Long> candidates;
        try {
            candidates = deviceMapper.selectOfflineCandidates(before);
        } catch (Exception e) {
            log.error("离线巡检查询失败：{}", e.getMessage());
            return;
        }
        if (candidates.isEmpty()) {
            return;
        }

        int changed = 0;
        for (Long id : candidates) {
            try {
                deviceMapper.markOffline(id);
                deviceMapper.insertOnlineLog(id, 0, LocalDateTime.now(), null,
                        "超过 " + properties.getOfflineAfterSeconds() + " 秒未上报");
                DeviceBrief brief = registry.byId(id);
                if (brief != null) {
                    // 同步改内存缓存，否则下一次上报会因为「缓存里还是在线」而不写上线流水
                    brief.setStatus(0);
                }
                redis.delete(RedisKeys.deviceOnline(id));
                changed++;
            } catch (Exception e) {
                log.warn("标记设备 {} 离线失败：{}", id, e.getMessage());
            }
        }
        if (changed > 0) {
            log.warn("离线巡检：{} 台设备超时未上报，已置为离线", changed);
        }
    }
}

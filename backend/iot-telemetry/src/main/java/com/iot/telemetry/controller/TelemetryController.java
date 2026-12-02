package com.iot.telemetry.controller;

import com.iot.common.api.R;
import com.iot.telemetry.dto.TelemetryDto;
import com.iot.telemetry.ingest.DeviceRegistry;
import com.iot.telemetry.ingest.IngestService;
import com.iot.telemetry.ingest.MqttSubscriber;
import com.iot.telemetry.ingest.RuleEngine;
import com.iot.telemetry.mapper.TelemetryMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 数据服务接口：接入自检与指标趋势。
 *
 * <p>路径前缀 {@code /api/v1/telemetry}，网关在步骤 1 就配好了路由。
 *
 * @author iot-platform
 */
@RestController
@RequestMapping("/api/v1/telemetry")
public class TelemetryController {

    /** 一次趋势查询最多返回的桶数：再多浏览器也画不出来，而且没有必要 */
    private static final int MAX_BUCKETS = 500;

    private final IngestService ingestService;

    private final MqttSubscriber subscriber;

    private final DeviceRegistry registry;

    private final RuleEngine ruleEngine;

    private final TelemetryMapper telemetryMapper;

    public TelemetryController(IngestService ingestService,
                               MqttSubscriber subscriber,
                               DeviceRegistry registry,
                               RuleEngine ruleEngine,
                               TelemetryMapper telemetryMapper) {
        this.ingestService = ingestService;
        this.subscriber = subscriber;
        this.registry = registry;
        this.ruleEngine = ruleEngine;
        this.telemetryMapper = telemetryMapper;
    }

    /**
     * 接入自检。
     *
     * <p>{@code todayPoints} 每次都查库（走 idx_ts 索引，毫秒级），
     * 不缓存：这个接口就是用来确认「刚才那条到底写进去没有」的，缓存会骗人。
     */
    @GetMapping("/stats")
    public R<TelemetryDto.StatsVO> stats() {
        TelemetryDto.StatsVO vo = new TelemetryDto.StatsVO();
        vo.setMqttConnected(subscriber.isConnected());
        vo.setBrokerUrl(subscriber.brokerUrl());
        vo.setReceivedMessages(subscriber.receivedCount());
        vo.setAcceptedMessages(ingestService.acceptedMessages());
        vo.setDroppedMessages(ingestService.droppedMessages());
        vo.setInsertedPoints(ingestService.insertedPoints());
        vo.setGeneratedAlarms(ingestService.generatedAlarms());
        vo.setQueueSize(subscriber.queueSize());
        vo.setLastIngestAt(ingestService.lastIngestAt());
        vo.setDeviceCount(registry.size());
        vo.setRuleCount(ruleEngine.ruleCount());
        vo.setTodayPoints(telemetryMapper.countSince(LocalDate.now().atStartOfDay()));
        return R.ok(vo);
    }

    /**
     * 指标趋势。
     *
     * <p>聚合粒度不传时按跨度自动选：跨度 / 300 向上取整到「好读的整数」，
     * 保证返回点数不超过 {@value #MAX_BUCKETS}。
     * 让前端自己算粒度，很容易出现「选了 30 天还按分钟返回」把浏览器卡死。
     */
    @GetMapping("/series")
    public R<TelemetryDto.SeriesVO> series(TelemetryDto.SeriesQuery query) {
        LocalDateTime to = query.getTo() == null ? LocalDateTime.now() : query.getTo();
        LocalDateTime from = query.getFrom() == null ? to.minusHours(6) : query.getFrom();
        long bucket = query.getBucketSeconds() != null && query.getBucketSeconds() > 0
                ? query.getBucketSeconds()
                : autoBucket(from, to);

        List<TelemetryMapper.Bucket> rows =
                telemetryMapper.selectSeries(query.getDeviceId(), query.getMetric(), from, to, bucket);

        List<TelemetryDto.Point> points = new ArrayList<>(rows.size());
        for (TelemetryMapper.Bucket b : rows) {
            TelemetryDto.Point p = new TelemetryDto.Point();
            p.setTime(b.getBucketTime());
            p.setAvg(b.getAvgValue());
            p.setMin(b.getMinValue());
            p.setMax(b.getMaxValue());
            p.setCount(b.getPointCount());
            points.add(p);
        }

        TelemetryDto.SeriesVO vo = new TelemetryDto.SeriesVO();
        vo.setDeviceId(query.getDeviceId());
        vo.setMetric(query.getMetric());
        vo.setFrom(from);
        vo.setTo(to);
        vo.setBucketSeconds(bucket);
        vo.setPoints(points);
        return R.ok(vo);
    }

    /**
     * 自动选择聚合粒度：把跨度切成不超过 300 个桶，再向上取整到便于阅读的档位。
     */
    private long autoBucket(LocalDateTime from, LocalDateTime to) {
        long seconds = Math.max(1, Duration.between(from, to).getSeconds());
        long raw = Math.max(1, seconds / 300);
        long[] steps = {60, 300, 600, 1800, 3600, 21600, 43200, 86400};
        for (long step : steps) {
            if (raw <= step) {
                return step;
            }
        }
        return Math.min(raw, steps[steps.length - 1]);
    }

    /**
     * 设备在线情况：本次在线时长与离线原因。
     */
    @GetMapping("/presence")
    public R<TelemetryDto.PresenceVO> presence(@RequestParam Long deviceId) {
        TelemetryDto.PresenceVO vo = new TelemetryDto.PresenceVO();
        TelemetryMapper.OnlineEvent event = telemetryMapper.selectLastOnlineEvent(deviceId);
        Integer status = telemetryMapper.selectDeviceStatus(deviceId);

        // 在线与否以设备表为准；流水表只用来回答「这次是什么时候上线的」
        boolean online = status != null && status == 1;
        vo.setOnline(online);

        if (!online) {
            vo.setReason(event != null && event.getEventType() != null && event.getEventType() == 0
                    ? event.getReason() : null);
            return R.ok(vo);
        }
        // 只有最后一条事件确实是「上线」，它的时间才能当作本次在线起点
        if (event != null && event.getEventType() != null && event.getEventType() == 1) {
            vo.setSince(event.getEventTime());
            vo.setMinutes(Duration.between(event.getEventTime(), LocalDateTime.now()).toMinutes());
        }
        return R.ok(vo);
    }
}

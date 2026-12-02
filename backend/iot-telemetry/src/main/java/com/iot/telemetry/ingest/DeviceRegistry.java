package com.iot.telemetry.ingest;

import com.iot.telemetry.domain.IngestDomain.DeviceBrief;
import com.iot.telemetry.mapper.IngestDeviceMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 设备档案内存缓存。
 *
 * <p>每收到一条上报都要回答「这是哪台设备、什么类型、布没布防」，
 * 逐条查库在每秒几百条时报文量下就是几百次 QPS，纯属浪费。
 * 设备表只有几百行，全量装进内存，60 秒刷新一次。
 *
 * <p>为什么不用 Caffeine：只有「全量 + 定时刷新」一种访问模式，
 * 引入一个缓存框架来解决一个 HashMap 能解决的问题，反而增加理解成本。
 *
 * @author iot-platform
 */
@Component
public class DeviceRegistry {

    private static final Logger log = LoggerFactory.getLogger(DeviceRegistry.class);

    private final IngestDeviceMapper deviceMapper;

    /** 按主键索引，规则判断后要拿 id 写时序表 */
    private volatile Map<Long, DeviceBrief> byId = Map.of();

    /** 按设备编号索引，MQTT 主题里带的是编号 */
    private volatile Map<String, DeviceBrief> byNo = Map.of();

    public DeviceRegistry(IngestDeviceMapper deviceMapper) {
        this.deviceMapper = deviceMapper;
    }

    @PostConstruct
    public void init() {
        refresh();
    }

    /**
     * 全量刷新。
     *
     * <p>构建两个新 Map 后整体替换引用，而不是 clear 再 put：
     * 接入线程可能正在读旧 Map，clear 会让它在遍历时拿到一半的数据。
     * 引用替换是原子的，读线程要么看到旧的完整视图，要么看到新的完整视图。
     */
    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    public void refresh() {
        try {
            List<DeviceBrief> all = deviceMapper.selectAll();
            Map<Long, DeviceBrief> idMap = new HashMap<>(all.size() * 2);
            Map<String, DeviceBrief> noMap = new HashMap<>(all.size() * 2);
            for (DeviceBrief d : all) {
                idMap.put(d.getId(), d);
                noMap.put(d.getDeviceNo(), d);
            }
            this.byId = idMap;
            this.byNo = noMap;
            log.info("设备档案已刷新，共 {} 台", all.size());
        } catch (Exception e) {
            // 刷新失败保留旧缓存：让接入继续用一分钟前的数据，比直接停摆好
            log.error("设备档案刷新失败，继续使用旧缓存：{}", e.getMessage());
        }
    }

    public DeviceBrief byNo(String deviceNo) {
        return byNo.get(deviceNo);
    }

    public DeviceBrief byId(Long id) {
        return byId.get(id);
    }

    public int size() {
        return byNo.size();
    }
}

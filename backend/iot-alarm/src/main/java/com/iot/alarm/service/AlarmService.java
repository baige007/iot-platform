package com.iot.alarm.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iot.alarm.dto.AlarmDto;
import com.iot.alarm.entity.AlarmRecord;
import com.iot.alarm.mapper.AlarmMapper;
import com.iot.common.api.PageResult;
import com.iot.common.api.ResultCode;
import com.iot.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 告警业务逻辑：查询、统计与处置流转。
 *
 * <h3>并发怎么处理</h3>
 * 所有状态变更都用<b>带条件的 UPDATE</b>，而不是「先查状态再改」：
 * <pre>
 *   UPDATE alarm_record SET status = 1 ... WHERE id = ? AND status = 0
 * </pre>
 * 两个人同时点确认时，第二条的影响行数是 0，据此返回「已被他人处理」。
 * 如果写成「先 select 判断再 update」，中间的时间窗足够让两个请求都通过检查，
 * 于是同一条告警被处置两次、处置人互相覆盖——这是这类后台最典型的数据错乱来源。
 *
 * <h3>「确认」与「处置」为什么分开</h3>
 * 确认 = 我看到了、我认领了（进入处置中）；处置 = 我修好了、写清做了什么（进入已处置）。
 * 合成一步的话，「谁在看、谁在修」就查不出来，值班交接时完全接不上。
 *
 * @author iot-platform
 */
@Service
public class AlarmService {

    private static final Logger log = LoggerFactory.getLogger(AlarmService.class);

    private final AlarmMapper alarmMapper;

    public AlarmService(AlarmMapper alarmMapper) {
        this.alarmMapper = alarmMapper;
    }

    /* ==================== 查询 ==================== */

    /**
     * 分页查询。
     *
     * <p>{@code onlyOpen} 与 {@code status} 互斥，同时传时以 onlyOpen 为准，
     * 这个优先级写在 SQL 的 {@code <if>} 顺序里，不在 Java 里再判一次——
     * 两处都判容易出现「界面选了状态、后端按未闭环过滤」的对不上。
     */
    public PageResult<AlarmDto.AlarmVO> page(AlarmDto.Query query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), 200);
        if (StringUtils.hasText(query.getKeyword())) {
            query.setKeyword(query.getKeyword().trim());
        }

        IPage<AlarmDto.AlarmVO> page =
                alarmMapper.selectVOPage(new Page<>(pageNum, pageSize), query);
        return PageResult.of(page.getTotal(), pageNum, pageSize, page.getRecords());
    }

    /**
     * 顶部统计卡。
     *
     * <p>不加缓存：告警表是流水表但总量小（本系统十万级以内），
     * 一条聚合 SQL 走 idx_status / idx_occur 索引是毫秒级；
     * 加了缓存反而会出现「刚处置完数字不动」的困惑。
     */
    public AlarmDto.StatsVO stats() {
        AlarmMapper.StatsRow row = alarmMapper.selectStats();
        AlarmDto.StatsVO vo = new AlarmDto.StatsVO();
        if (row == null) {
            return vo;
        }
        vo.setTotal(orZero(row.getTotal()));
        vo.setPending(orZero(row.getPending()));
        vo.setProcessing(orZero(row.getProcessing()));
        vo.setHandled(orZero(row.getHandled()));
        vo.setFalseAlarm(orZero(row.getFalseAlarm()));
        vo.setTodayNew(orZero(row.getTodayNew()));
        vo.setSevereOpen(orZero(row.getSevereOpen()));
        vo.setOpenDevice(orZero(row.getOpenDevice()));
        vo.setAvgHandleMinutes(orZero(row.getAvgHandleMinutes()));
        return vo;
    }

    public AlarmDto.AlarmVO detail(Long id) {
        AlarmDto.AlarmVO vo = alarmMapper.selectVOById(id);
        if (vo == null) {
            throw new BizException(ResultCode.NOT_FOUND, "告警不存在");
        }
        return vo;
    }

    /* ==================== 处置流转 ==================== */

    /**
     * 确认告警：待处理 → 处置中。
     *
     * <p>确认动作同时把 {@code handler_id} 置为当前用户，表示「我认领了」。
     * 表里只有一个处置人字段，无法分别记录确认人与最终处置人；
     * 最终处置时会覆盖为实际处置人。若要做完整审计，应加 {@code confirm_by} 字段。
     */
    public void confirm(Long id, Long userId) {
        AlarmRecord record = mustExist(id);
        if (record.getStatus() != AlarmRecord.STATUS_PENDING) {
            throw new BizException(ResultCode.STATE_CONFLICT, stateHint(record.getStatus(), "确认"));
        }

        int affected = alarmMapper.update(null, Wrappers.<AlarmRecord>lambdaUpdate()
                .eq(AlarmRecord::getId, id)
                .eq(AlarmRecord::getStatus, AlarmRecord.STATUS_PENDING)
                .set(AlarmRecord::getStatus, AlarmRecord.STATUS_PROCESSING)
                .set(AlarmRecord::getConfirmTime, LocalDateTime.now())
                .set(AlarmRecord::getHandlerId, userId));
        ensureAffected(affected, "确认");
        log.info("告警确认 id={} 处置人={}", id, userId);
    }

    /**
     * 处置完成：待处理 / 处置中 → 已处置。
     *
     * <p>允许从「待处理」直接闭环：现场往往是一边打电话一边就修好了，
     * 强制先点确认再点处置只会让人多点一次。
     */
    public void handle(Long id, String remark, Long userId) {
        AlarmRecord record = mustExist(id);
        if (isClosed(record.getStatus())) {
            throw new BizException(ResultCode.STATE_CONFLICT, stateHint(record.getStatus(), "处置"));
        }

        LocalDateTime now = LocalDateTime.now();
        int affected = alarmMapper.update(null, Wrappers.<AlarmRecord>lambdaUpdate()
                .eq(AlarmRecord::getId, id)
                .in(AlarmRecord::getStatus, List.of(AlarmRecord.STATUS_PENDING, AlarmRecord.STATUS_PROCESSING))
                .set(AlarmRecord::getStatus, AlarmRecord.STATUS_HANDLED)
                .set(AlarmRecord::getHandleTime, now)
                // 未确认直接处置时补上确认时间，否则时间线里会出现「没确认就处置了」的断点
                .set(record.getConfirmTime() == null, AlarmRecord::getConfirmTime, now)
                .set(AlarmRecord::getHandlerId, userId)
                .set(AlarmRecord::getHandleRemark, remark.trim()));
        ensureAffected(affected, "处置");
        log.info("告警处置完成 id={} 处置人={} 说明={}", id, userId, remark);
    }

    /**
     * 标记误报：待处理 / 处置中 → 误报。
     *
     * <p>误报不走删除，也不并入「已处置」：误报率高说明阈值设得不对，
     * 这个数字要单独看得见，否则调规则时没有任何依据。
     */
    public void markFalseAlarm(Long id, String remark, Long userId) {
        AlarmRecord record = mustExist(id);
        if (isClosed(record.getStatus())) {
            throw new BizException(ResultCode.STATE_CONFLICT, stateHint(record.getStatus(), "标记误报"));
        }

        LocalDateTime now = LocalDateTime.now();
        int affected = alarmMapper.update(null, Wrappers.<AlarmRecord>lambdaUpdate()
                .eq(AlarmRecord::getId, id)
                .in(AlarmRecord::getStatus, List.of(AlarmRecord.STATUS_PENDING, AlarmRecord.STATUS_PROCESSING))
                .set(AlarmRecord::getStatus, AlarmRecord.STATUS_FALSE)
                .set(AlarmRecord::getHandleTime, now)
                .set(record.getConfirmTime() == null, AlarmRecord::getConfirmTime, now)
                .set(AlarmRecord::getHandlerId, userId)
                .set(AlarmRecord::getHandleRemark, remark.trim()));
        ensureAffected(affected, "标记误报");
        log.info("告警标记误报 id={} 操作人={} 说明={}", id, userId, remark);
    }

    /* ==================== 复原与批量处理 ==================== */

    /**
     * 批量复原（终态回退）：已处置 / 误报 → 待处理。
     *
     * <p>这是整个状态机里唯一允许「往回走」的动作，专用于纠正误操作
     * （点错了处置完成、把真实告警标成误报）。约束有三条：
     * <ol>
     *   <li>只对终态 2 / 3 生效，待处理 / 处置中的记录会被拒绝，避免把正常的
     *       处置流程打断；</li>
     *   <li>调用方必须是 ADMIN（在 Controller / batch 里校验）；</li>
     *   <li>清空确认时间、处置时间、处置人、处置说明——只改 status 会留下一条
     *       「现在是待处理，但时间线上写着已处置」的自相矛盾记录。</li>
     * </ol>
     * 记 WARN 而不是 INFO：这是改写历史的操作，日志里要能被单独筛出来。
     */
    public void restore(Long id, Long userId) {
        AlarmRecord record = mustExist(id);
        if (!isClosed(record.getStatus())) {
            throw new BizException(ResultCode.STATE_CONFLICT, "该告警尚未闭环，无需复原");
        }

        int affected = alarmMapper.update(null, Wrappers.<AlarmRecord>lambdaUpdate()
                .eq(AlarmRecord::getId, id)
                .in(AlarmRecord::getStatus, List.of(AlarmRecord.STATUS_HANDLED, AlarmRecord.STATUS_FALSE))
                .set(AlarmRecord::getStatus, AlarmRecord.STATUS_PENDING)
                .set(AlarmRecord::getConfirmTime, null)
                .set(AlarmRecord::getHandleTime, null)
                .set(AlarmRecord::getHandlerId, null)
                .set(AlarmRecord::getHandleRemark, null));
        ensureAffected(affected, "复原");
        log.warn("告警复原（终态回退）id={} 原状态={} 操作人={}", id, record.getStatus(), userId);
    }

    /**
     * 批量处理：确认 / 处置 / 标记误报 / 复原。
     *
     * <h3>为什么不加 {@code @Transactional}</h3>
     * 批量场景下「整批回滚」是错误语义：用户勾了 20 条，其中 3 条已被别人抢先处置，
     * 正确结果是 <b>17 条成功 + 3 条明确告知原因</b>；如果包在一个事务里，
     * 第 18 条抛异常会让前面 17 条全部回滚，用户看到的是「一条都没处理」，
     * 而且完全不知道该重选哪些。
     *
     * <p>逐条复用上面四个单条方法，每条都是「带条件的 UPDATE」自身原子，
     * 不需要事务也已经保证并发安全；代价是 N 条记录 2N 次 SQL（先查存在与状态，再更新），
     * 在上限 200 条的约束下完全可接受，换来的是<b>与单条操作完全一致的状态语义</b>——
     * 不会出现「单条点处置能过、批量点同一条却被放过」这种两套规则。
     *
     * @param request 动作、ids 与可选说明
     * @param userId  操作人（网关注入）
     * @param admin   是否管理员，由网关角色头判定
     */
    public AlarmDto.BatchResult batch(AlarmDto.BatchRequest request, Long userId, boolean admin) {
        String action = request.getAction() == null ? "" : request.getAction().trim().toLowerCase(Locale.ROOT);
        boolean confirm = "confirm".equals(action);
        boolean handle = "handle".equals(action);
        boolean falseAlarm = "false-alarm".equals(action);
        boolean restore = "restore".equals(action);
        if (!(confirm || handle || falseAlarm || restore)) {
            throw new BizException(ResultCode.PARAM_INVALID,
                    "不支持的批量操作：" + request.getAction());
        }

        // 权限按动作粒度判定，所以放在这里而不是 Controller：
        // 确认 / 处置沿用单条接口的口径（登录用户即可），误报 / 复原收口到 ADMIN
        if ((falseAlarm || restore) && !admin) {
            String label = falseAlarm ? "批量标记误报" : "批量复原";
            throw new BizException(ResultCode.FORBIDDEN, "没有权限执行「" + label + "」，请联系管理员");
        }

        String remark = request.getRemark() == null ? "" : request.getRemark().trim();
        if ((handle || falseAlarm) && !StringUtils.hasText(remark)) {
            throw new BizException(ResultCode.PARAM_INVALID, "批量处置 / 标记误报必须填写说明");
        }

        // 去重且保序：前端重复勾选、手工拼 ids 都不该让同一条被处理两次；
        // 顺便丢掉 null，避免 selectById(null) 抛框架异常打断整批
        Set<Long> unique = new LinkedHashSet<>();
        for (Long id : request.getIds()) {
            if (id != null && id > 0) {
                unique.add(id);
            }
        }
        if (unique.isEmpty()) {
            throw new BizException(ResultCode.PARAM_INVALID, "请选择有效的告警");
        }

        List<AlarmDto.BatchItem> items = new ArrayList<>(unique.size());
        int success = 0;
        for (Long id : unique) {
            AlarmDto.BatchItem item = new AlarmDto.BatchItem();
            item.setId(id);
            try {
                if (confirm) {
                    confirm(id, userId);
                } else if (handle) {
                    handle(id, remark, userId);
                } else if (falseAlarm) {
                    markFalseAlarm(id, remark, userId);
                } else {
                    restore(id, userId);
                }
                item.setSuccess(true);
                item.setMessage("成功");
                success++;
            } catch (BizException e) {
                // 业务失败（状态冲突 / 不存在 / 权限）逐条记录，不打断其余记录
                item.setSuccess(false);
                item.setMessage(e.getMessage());
            } catch (Exception e) {
                log.error("告警批量处理异常 action={} id={}", action, id, e);
                item.setSuccess(false);
                item.setMessage("处理失败，请稍后重试");
            }
            items.add(item);
        }

        AlarmDto.BatchResult result = new AlarmDto.BatchResult();
        result.setTotal(unique.size());
        result.setSuccess(success);
        result.setFailed(unique.size() - success);
        result.setItems(items);
        log.info("告警批量处理 action={} 总数={} 成功={} 失败={} 操作人={}",
                action, result.getTotal(), success, result.getFailed(), userId);
        return result;
    }

    /* ==================== 内部方法 ==================== */

    private AlarmRecord mustExist(Long id) {
        AlarmRecord record = alarmMapper.selectById(id);
        if (record == null) {
            throw new BizException(ResultCode.NOT_FOUND, "告警不存在");
        }
        return record;
    }

    /**
     * 条件更新影响 0 行时的统一处理。
     *
     * <p>能走到这里说明「刚才查到还在待处理，现在改不动了」——
     * 只可能是另一个请求抢先改了状态。给 409 而不是 500，
     * 前端据此提示「刷新看看」，用户不会以为系统坏了。
     */
    private void ensureAffected(int affected, String action) {
        if (affected == 0) {
            throw new BizException(ResultCode.STATE_CONFLICT,
                    "该告警已被他人" + action + "，请刷新后查看最新状态");
        }
    }

    private boolean isClosed(Integer status) {
        return status != null
                && (status == AlarmRecord.STATUS_HANDLED || status == AlarmRecord.STATUS_FALSE);
    }

    private String stateHint(Integer status, String action) {
        if (status == null) {
            return "告警状态异常，无法" + action;
        }
        return switch (status) {
            case AlarmRecord.STATUS_PROCESSING -> "该告警已确认、正在处置中，无需重复" + action;
            case AlarmRecord.STATUS_HANDLED -> "该告警已处置完成，不能再" + action;
            case AlarmRecord.STATUS_FALSE -> "该告警已被标记为误报，不能再" + action;
            default -> "告警状态已变更，请刷新后重试";
        };
    }

    private long orZero(Long value) {
        return value == null ? 0L : value;
    }

    /* ==================== 概览用聚合 ==================== */

    /**
     * 告警趋势。
     *
     * <p>数据库只会返回「有数据」的桶，中间空着的天/小时需要在这里补齐：
     * 不补的话前端折线会把 11-25 和 11-28 连成一条直线，
     * 看起来像「这几天告警一直平稳」，而事实是那几天一条都没有。
     *
     * @param days 回溯天数，1–90
     * @param unit day 或 hour
     */
    public List<AlarmDto.TrendPoint> trend(int days, String unit) {
        int safeDays = Math.min(Math.max(days, 1), 90);
        boolean hourly = "hour".equalsIgnoreCase(unit);
        // 与 SQL 里的 DATE_FORMAT 保持一致：按天取 00:00 桶、按小时取整点桶
        String fmt = hourly ? "%Y-%m-%d %H:00:00" : "%Y-%m-%d";
        long bucketSeconds = hourly ? 3600L : 86400L;

        // 按天时从「N 天前的 0 点」开始，按小时时从「N 小时前」开始
        LocalDateTime since = hourly
                ? LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
                        .minusHours(safeDays - 1L)
                : LocalDateTime.now().toLocalDate().minusDays(safeDays - 1L).atStartOfDay();

        List<AlarmDto.TrendPoint> rows = alarmMapper.selectTrend(since, fmt);
        Map<LocalDateTime, AlarmDto.TrendPoint> byBucket = new LinkedHashMap<>();
        for (AlarmDto.TrendPoint row : rows) {
            byBucket.put(row.getBucket(), row);
        }

        List<AlarmDto.TrendPoint> result = new ArrayList<>(safeDays);
        LocalDateTime cursor = since;
        for (int i = 0; i < safeDays; i++) {
            AlarmDto.TrendPoint point = byBucket.get(cursor);
            if (point == null) {
                point = new AlarmDto.TrendPoint();
                point.setBucket(cursor);
            }
            result.add(point);
            cursor = cursor.plusSeconds(bucketSeconds);
        }
        return result;
    }

    /**
     * 高发设备排行。
     */
    public List<AlarmDto.TopDeviceVO> topDevices(int days, int limit) {
        int safeDays = Math.min(Math.max(days, 1), 90);
        int safeLimit = Math.min(Math.max(limit, 1), 50);
        LocalDateTime since = LocalDateTime.now().toLocalDate().minusDays(safeDays - 1L).atStartOfDay();
        return alarmMapper.selectTopDevices(since, safeLimit);
    }
}

package com.iot.alarm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 告警记录，对应 alarm_record。
 *
 * <h3>为什么没有 del_flag</h3>
 * 告警是<b>审计数据</b>。设备可以被删、规则可以被停用，但「某年某月某时某设备报过压」
 * 这件事发生过就是发生过，删掉等于销毁证据。所以这张表只允许状态流转，不提供删除接口。
 * 误报通过 {@code status = 3} 标记，而不是物理删除——「这条是误报」本身也是有价值的信息，
 * 可以用来调阈值。
 *
 * <h3>状态机（写在实体上，避免各处各写一套）</h3>
 * <pre>
 *   0 待处理 ──确认──> 1 处置中 ──处置完成──> 2 已处置（终态）
 *      └────────────标记误报────────────> 3 误报（终态）
 *                    ↑
 *              1 处置中 也可直接标记误报
 * </pre>
 * 2 和 3 是终态：一条告警一旦闭环就不允许再改，否则统计口径会漂。
 *
 * <h3>唯一的例外：复原（restore）</h3>
 * 误点「处置完成」、把真实告警标成误报这类误操作，在现场是会发生的，
 * 只靠「不允许改」会让数据永远错下去。所以提供一条<b>受控</b>的回退路径：
 * 2 / 3 → 0，并清空确认时间、处置时间、处置人、处置说明，让时间线回到干净起点。
 * 它必须同时满足三个条件才会执行：仅 ADMIN、仅对终态生效、记 WARN 审计日志。
 * 这是运维补偿操作，不是常规状态流转，因此不放进上面的状态机主线里。
 *
 * @author iot-platform
 */
@Data
@TableName("alarm_record")
public class AlarmRecord {

    /** 状态：待处理 */
    public static final int STATUS_PENDING = 0;

    /** 状态：处置中 */
    public static final int STATUS_PROCESSING = 1;

    /** 状态：已处置 */
    public static final int STATUS_HANDLED = 2;

    /** 状态：误报 */
    public static final int STATUS_FALSE = 3;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long deviceId;

    /**
     * 设备编号冗余。
     *
     * <p>设备被物理删除后仍要能回答「这条告警是哪台表报的」，
     * 所以编号在告警生成时固化一份，不依赖 JOIN。
     */
    private String deviceNo;

    /** 触发的规则，可能为空（手工补录或规则已删除） */
    private Long ruleId;

    /** 触发的指标字段码，如 pressure / battery */
    private String metricKey;

    /** 触发时该指标的值 */
    private BigDecimal metricValue;

    /** 触发时的阈值快照 */
    private BigDecimal threshold;

    /** 1 提示 2 一般 3 严重 4 紧急 */
    private Integer level;

    /** 0 待处理 1 处置中 2 已处置 3 误报 */
    private Integer status;

    private LocalDateTime occurTime;

    /** 确认时间（「我看到了」），与处置完成时间是两个概念 */
    private LocalDateTime confirmTime;

    private LocalDateTime handleTime;

    private Long handlerId;

    private String handleRemark;

    private LocalDateTime createTime;
}

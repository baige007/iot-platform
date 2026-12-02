package com.iot.alarm.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 告警相关 DTO 集中定义。
 *
 * <p>与设备模块保持一致：同一条链路的入参、出参放在一个文件里，
 * 翻代码时不用在多个文件之间跳。
 *
 * @author iot-platform
 */
public final class AlarmDto {

    private AlarmDto() {
    }

    /* ==================== 请求 ==================== */

    /**
     * 告警列表查询条件。
     *
     * <p>{@code onlyOpen} 单独存在而不是让前端传 {@code status=0,1}：
     * 「未闭环」是一个会随状态机扩展而变化的<b>业务概念</b>（以后加了「挂起」也要算进来），
     * 让前端拼状态码列表，等于把业务定义漏到了界面上。
     */
    @Data
    public static class Query {

        private int pageNum = 1;

        private int pageSize = 10;

        /** 1 提示 2 一般 3 严重 4 紧急 */
        private Integer level;

        /** 0 待处理 1 处置中 2 已处置 3 误报 */
        private Integer status;

        private Long deviceId;

        /** 指标字段码，如 pressure */
        private String metricKey;

        /** 关键字，匹配设备名称 / 设备编号 */
        private String keyword;

        /** 只看未闭环（待处理 + 处置中），与 status 互斥，优先 onlyOpen */
        private boolean onlyOpen;

        @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        private LocalDateTime startTime;

        @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        private LocalDateTime endTime;
    }

    /**
     * 处置提交。
     *
     * <p>说明必填：一句「已处理」等于没写，事后追责时毫无用处。
     * 长度上限与表字段 varchar(500) 对齐。
     */
    @Data
    public static class HandleRequest {

        @NotBlank(message = "请填写处置说明")
        @Size(max = 500, message = "处置说明不能超过 500 字")
        private String remark;
    }

    /**
     * 批量处理请求。
     *
     * <p>把四种动作收进<b>一个</b>接口而不是开四个 URL：前端只需要一个批量按钮组，
     * 后端也只维护一处「ids 校验 / 上限 / 结果汇总」。动作本身用字符串而不是枚举，
     * 是为了让未知动作走业务异常（400 + 明确文案），而不是 Jackson 反序列化失败的
     * 框架异常（前端只能看到一句「请求格式错误」）。
     *
     * <p>{@code action} 取值：{@code confirm} / {@code handle} / {@code false-alarm} / {@code restore}。
     */
    @Data
    public static class BatchRequest {

        @NotEmpty(message = "请至少选择一条告警")
        @Size(max = 200, message = "单次最多处理 200 条告警，请分批操作")
        private List<Long> ids;

        @NotBlank(message = "请指定批量操作类型")
        private String action;

        /** 处置 / 标记误报必填；确认与复原忽略该字段 */
        @Size(max = 500, message = "处置说明不能超过 500 字")
        private String remark;
    }

    /* ==================== 响应 ==================== */

    /**
     * 告警行数据。
     *
     * <p>设备名、类型、规则名、处置人都是 JOIN 出来的，前端不需要再逐条查——
     * 一页 10 行如果每行补 4 个字段，就是 40 次额外请求。
     */
    @Data
    public static class AlarmVO {

        private Long id;

        private Long deviceId;

        private String deviceNo;

        private String deviceName;

        private String deviceAddress;

        private String typeName;

        private Long ruleId;

        private String ruleName;

        private String metricKey;

        private BigDecimal metricValue;

        private BigDecimal threshold;

        private Integer level;

        private Integer status;

        private LocalDateTime occurTime;

        private LocalDateTime confirmTime;

        private LocalDateTime handleTime;

        private Long handlerId;

        private String handlerName;

        private String handleRemark;

        /**
         * 持续时长（分钟）。
         *
         * <p>闭环告警是「发生→处置完成」，未闭环是「发生→现在」，
         * 由 SQL 用 TIMESTAMPDIFF 算，不在 Java 里算：
         * 应用服务器和数据库时钟不一致时，只有一边算才不会有偏差。
         */
        private Long durationMinutes;
    }

    /**
     * 顶部统计卡。
     */
    @Data
    public static class StatsVO {

        private long total;

        private long pending;

        private long processing;

        private long handled;

        private long falseAlarm;

        /** 今日新增 */
        private long todayNew;

        /** 严重及以上且未闭环：这是运维真正要盯的数字 */
        private long severeOpen;

        /** 存在未闭环告警的设备数 */
        private long openDevice;

        /** 平均处置时长（分钟），无闭环样本时为 0 */
        private long avgHandleMinutes;
    }

    /**
     * 告警趋势的一个时间桶。
     *
     * <p>{@code bucket} 是桶的起始时间，由 SQL 用
     * {@code FROM_UNIXTIME(FLOOR(UNIX_TIMESTAMP(occur_time)/N)*N)} 算出，
     * 不拼字符串：拼出来的「2026-11-30 14:00」在 Jackson 里是 String，
     * 前端画图还得再解析一次，而且时区完全依赖会话配置。
     */
    @Data
    public static class TrendPoint {

        private LocalDateTime bucket;

        private long total;

        /** 未闭环（待处理 + 处置中） */
        private long openCount;

        private long handled;

        private long falseAlarm;
    }

    /**
     * 高发设备排行。
     *
     * <p>排序按「未闭环优先、总数次之」：一天报 50 条但都处理完的设备，
     * 不如一天报 3 条却一直没人管的设备更值得先看。
     */
    @Data
    public static class TopDeviceVO {

        private Long deviceId;

        private String deviceNo;

        private String deviceName;

        private long total;

        private long openCount;

        /** 该设备出现过的最高等级，用于给排行上色 */
        private int maxLevel;
    }

    /**
     * 批量处理结果。
     *
     * <p>批量接口<b>必须逐条返回</b>，不能只回一个「成功 17 条」：
     * 用户勾了 20 条，其中 3 条被别人抢先处置了，他需要知道具体是哪 3 条、
     * 为什么没成功，否则只能整页刷新自己猜。
     */
    @Data
    public static class BatchResult {

        /** 去重后的请求条数 */
        private int total;

        private int success;

        private int failed;

        private List<BatchItem> items;
    }

    /** 批量结果中的单条明细 */
    @Data
    public static class BatchItem {

        private Long id;

        private boolean success;

        /** 成功时是简短结果，失败时是可直接展示给用户的原因 */
        private String message;
    }
}

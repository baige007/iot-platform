package com.iot.device.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 设备相关 DTO 集中定义。
 *
 * <p>与认证模块的处理方式一致：同一条链路的请求/响应放一个文件，
 * 便于对照「入参长什么样、出参长什么样」。
 *
 * @author iot-platform
 */
public final class DeviceDto {

    private DeviceDto() {
    }

    /* ==================== 请求 ==================== */

    /**
     * 列表查询条件。
     *
     * <p>{@code includeSubGroup} 是为「点行业树的父节点，要看到所有子组的设备」准备的：
     * 不加这个参数时，用户点「排水」只能看到直接挂在排水上的 2 台设备，
     * 而挂在「排水-雨水」「排水-污水」下的十几台会凭空消失——这是这类管理后台最常见的体验问题。
     */
    @Data
    public static class Query {

        private int pageNum = 1;

        private int pageSize = 10;

        /** 关键字，匹配设备名称 / 编号 / 安装地址 */
        private String keyword;

        private Long typeId;

        private Long groupId;

        /** 是否包含子分组下的设备，默认包含 */
        private boolean includeSubGroup = true;

        /** 0 离线 1 在线 2 禁用 */
        private Integer status;

        /** 1 布防 0 撤防 */
        private Integer armStatus;

        /** 1 需校准 0 正常 */
        private Integer calibrateFlag;
    }

    /**
     * 新增 / 编辑设备。
     */
    @Data
    public static class SaveRequest {

        @NotBlank(message = "设备编号不能为空")
        @Pattern(regexp = "^[A-Za-z0-9_-]{4,64}$",
                message = "设备编号只能是 4–64 位字母、数字、下划线或短横线")
        private String deviceNo;

        @NotBlank(message = "设备名称不能为空")
        @Size(max = 128, message = "设备名称不能超过 128 字")
        private String deviceName;

        @NotNull(message = "请选择设备类型")
        private Long typeId;

        private Long productId;

        private Long groupId;

        private Long vendorId;

        @NotNull(message = "经度不能为空")
        @DecimalMin(value = "-180", message = "经度范围 -180 ~ 180")
        @DecimalMax(value = "180", message = "经度范围 -180 ~ 180")
        private BigDecimal longitude;

        @NotNull(message = "纬度不能为空")
        @DecimalMin(value = "-90", message = "纬度范围 -90 ~ 90")
        @DecimalMax(value = "90", message = "纬度范围 -90 ~ 90")
        private BigDecimal latitude;

        @Size(max = 255, message = "安装地址不能超过 255 字")
        private String address;

        @Min(value = 0, message = "状态取值 0/1/2")
        @Max(value = 2, message = "状态取值 0/1/2")
        private Integer status;

        @Min(value = 0, message = "布防状态取值 0/1")
        @Max(value = 1, message = "布防状态取值 0/1")
        private Integer armStatus;

        @Min(value = 0, message = "校准标记取值 0/1")
        @Max(value = 1, message = "校准标记取值 0/1")
        private Integer calibrateFlag;

        private LocalDate installDate;
    }

    /**
     * 设备替换：现场换了新的物理表，编号变了但要保留历史数据。
     */
    @Data
    public static class ReplaceRequest {

        @NotBlank(message = "新设备编号不能为空")
        @Pattern(regexp = "^[A-Za-z0-9_-]{4,64}$",
                message = "设备编号只能是 4–64 位字母、数字、下划线或短横线")
        private String newDeviceNo;

        @Size(max = 200, message = "备注不能超过 200 字")
        private String remark;
    }

    /**
     * 批量操作。
     */
    @Data
    public static class IdsRequest {

        @NotNull(message = "请选择设备")
        @Size(min = 1, message = "请至少选择一台设备")
        private List<Long> ids;
    }

    /* ==================== 响应 ==================== */

    /**
     * 设备列表 / 详情视图。
     *
     * <p>不含 {@code secretKey}：设备密钥属于敏感字段，只在下发设备配置时单独取。
     */
    @Data
    public static class DeviceVO {
        private Long id;
        private String deviceNo;
        private String deviceName;
        private Long typeId;
        private String typeName;
        private Long groupId;
        private String groupName;
        private String groupPath;

        /**
         * 分组全名，如「排水 / 污水管网」。
         *
         * <p>{@code groupPath} 存的是 id 路径（{@code /4/5/}），直接展示给用户是没意义的数字；
         * 由服务端把 id 翻成名称拼好，前端就不用再查一次分组树。
         */
        private String groupFullName;
        private Long vendorId;
        private String vendorName;
        private BigDecimal longitude;
        private BigDecimal latitude;
        private String address;
        /** 0 离线 1 在线 2 禁用 */
        private Integer status;
        /** 1 布防 0 撤防 */
        private Integer armStatus;
        /** 1 需校准 0 正常 */
        private Integer calibrateFlag;
        /** 最近一次上报的指标快照，已从 JSON 解析成对象 */
        private Map<String, Object> metrics;
        /** 是否有未处置告警 */
        private boolean alarm;
        private LocalDate installDate;
        private LocalDateTime lastReportAt;
        private LocalDateTime createTime;
    }

    /**
     * 首页 8 个统计卡。
     */
    @Data
    public static class StatsVO {
        private long total;
        private long online;
        private long offline;
        private long disabled;
        /** 有未处置告警的设备数 */
        private long alarmDevice;
        private long needCalibrate;
        private long disarmed;
        private long todayAdded;
        /** 最近 24 小时有上报的设备数 */
        private long active24h;
        /** 在线率，0–1，前端直接乘 100 展示 */
        private double onlineRate;
    }

    /**
     * 地图点位。字段刻意精简：地图一次可能返回上千个点，
     * 带上完整设备信息会让响应体膨胀十几倍。
     */
    @Data
    public static class MapPoint {
        private Long id;
        private String deviceNo;
        private String deviceName;
        private double lng;
        private double lat;
        /** 0 离线 1 在线 2 禁用 */
        private Integer status;
        /** 有未处置告警 */
        private boolean alarm;
        private Map<String, Object> metrics;
        private LocalDateTime lastReportAt;
    }

    /**
     * 分组树节点。
     */
    @Data
    public static class GroupNode {
        private Long id;
        private Long parentId;
        private String groupName;
        private Integer groupType;
        private Integer sortNo;
        private String path;
        /** 该分组（含子分组）下的设备数 */
        private long deviceCount;
        private List<GroupNode> children;
    }

    /**
     * 分组的新增 / 编辑请求。
     */
    @Data
    public static class GroupSaveRequest {

        @NotNull(message = "上级分组不能为空，根节点请传 0")
        private Long parentId;

        @NotBlank(message = "分组名称不能为空")
        @Size(max = 128, message = "分组名称不能超过 128 字")
        private String groupName;

        /** 1 行业分组 2 区域分组 */
        @NotNull(message = "请选择分组类型")
        @Min(value = 1, message = "分组类型取值 1/2")
        @Max(value = 2, message = "分组类型取值 1/2")
        private Integer groupType;

        private Integer sortNo;
    }

    /**
     * 设备类型的新增 / 编辑请求。
     */
    @Data
    public static class TypeSaveRequest {

        @NotBlank(message = "类型编码不能为空")
        @Pattern(regexp = "^[a-z0-9_]{2,32}$", message = "类型编码只能是小写字母、数字、下划线，2–32 位")
        private String typeCode;

        @NotBlank(message = "类型名称不能为空")
        @Size(max = 64, message = "类型名称不能超过 64 字")
        private String typeName;

        private Integer sortNo;

        private BigDecimal lowPowerThreshold;

        private String powerFieldCode;

        @Size(max = 255, message = "备注不能超过 255 字")
        private String remark;
    }
}

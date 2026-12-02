package com.iot.device.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 设备台账，对应 dev_device。
 *
 * <h3>状态语义（容易搞混，先看这里）</h3>
 * <ul>
 *   <li>{@code status}：0 离线 / 1 在线 / 2 禁用 —— 是「设备连通性」，由接入服务按心跳维护</li>
 *   <li>{@code armStatus}：1 布防 / 0 撤防 —— 是「业务开关」，决定该设备的告警是否触发</li>
 *   <li>{@code calibrateFlag}：1 需校准 / 0 正常 —— 是「计量状态」，定期检定用</li>
 * </ul>
 * 三个字段描述的是完全不同的东西，界面上必须分列展示，不能合成一个「状态」。
 *
 * <h3>lastMetrics 为什么存 JSON</h3>
 * 设备地图右侧列表要显示每台设备的压力/电压/信号，如果逐条去时序表取最新值，
 * 一个 20 行的列表就是 20 次查询。这里冗余一份「最近一次上报的快照」，
 * 列表接口一次查完。快照由接入服务在写入时序数据时同步更新。
 *
 * @author iot-platform
 */
@Data
@TableName("dev_device")
public class DevDevice {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 设备编号，全局唯一，通常贴在设备铭牌上 */
    private String deviceNo;

    private String deviceName;

    private Long typeId;

    private Long productId;

    private Long groupId;

    private Long vendorId;

    /** 经度，WGS84 */
    private BigDecimal longitude;

    /** 纬度，WGS84 */
    private BigDecimal latitude;

    private String address;

    /** 0 离线 1 在线 2 禁用 */
    private Integer status;

    /** 1 布防 0 撤防 */
    private Integer armStatus;

    /** 1 需校准 0 正常 */
    private Integer calibrateFlag;

    /** 最近一次上报的指标快照（JSON 字符串） */
    private String lastMetrics;

    /** 设备密钥，SM4 密文；不返回给前端 */
    private String secretKey;

    private LocalDate installDate;

    private LocalDateTime lastReportAt;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer delFlag;
}

-- ============================================================
-- 物联网设备接入系统 —— 基础表结构
-- 引擎 InnoDB / 字符集 utf8mb4 / 时间统一 Asia/Shanghai
-- 首次启动由 mysql 容器自动执行，顺序：01-schema.sql -> 02-data.sql
-- 重置数据：docker compose down -v && docker compose up -d
-- ============================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE DATABASE IF NOT EXISTS `iot_platform`
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `iot_platform`;

-- ------------------------------------------------------------
-- 1. 系统用户
-- 口令不存明文：password = SM3(明文 + salt)，全链路国密的第一处落点
-- phone 为敏感字段，落库前用 SM4 加密，因此长度给到 255
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username`      VARCHAR(64)  NOT NULL                COMMENT '登录账号',
  `password`      CHAR(64)     NOT NULL                COMMENT 'SM3 口令摘要，SM3(明文+盐) 的十六进制',
  `salt`          CHAR(16)     NOT NULL                COMMENT '随机盐，16 位十六进制',
  `real_name`     VARCHAR(64)      NULL                COMMENT '姓名',
  `phone`         VARCHAR(255)     NULL                COMMENT '手机号（SM4 密文）',
  `dept_name`     VARCHAR(128)     NULL                COMMENT '所属单位',
  `avatar`        VARCHAR(255)     NULL                COMMENT '头像地址',
  `status`        TINYINT      NOT NULL DEFAULT 1      COMMENT '1 启用 0 停用',
  `fail_count`    INT          NOT NULL DEFAULT 0      COMMENT '连续登录失败次数',
  `lock_until`    DATETIME         NULL                COMMENT '锁定截止时间，空表示未锁定',
  `last_login_at` DATETIME         NULL                COMMENT '最后登录时间',
  `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag`      TINYINT      NOT NULL DEFAULT 0      COMMENT '0 正常 1 已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户';

-- ------------------------------------------------------------
-- 2. 角色
-- 权限码用 JSON 存，避免为一个 5 模块的演示系统再铺一套菜单表
-- 答辩如被问"为什么不用菜单表"，答：菜单是 UI 配置，权限是后端语义，二者解耦
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `sys_role`;
CREATE TABLE `sys_role` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `role_code`   VARCHAR(64)  NOT NULL COMMENT '角色编码，如 ADMIN / OPERATOR',
  `role_name`   VARCHAR(64)  NOT NULL COMMENT '角色名称',
  `permissions` JSON             NULL COMMENT '权限码数组，如 ["device:read","alarm:handle"]',
  `remark`      VARCHAR(255)     NULL,
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_code` (`role_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色';

-- ------------------------------------------------------------
-- 3. 用户-角色关联
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `sys_user_role`;
CREATE TABLE `sys_user_role` (
  `id`      BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `role_id` BIGINT NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_role` (`user_id`, `role_id`),
  KEY `idx_role_id` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户角色关联';

-- ------------------------------------------------------------
-- 4. 设备厂商
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `dev_vendor`;
CREATE TABLE `dev_vendor` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `vendor_code` VARCHAR(64)  NOT NULL COMMENT '厂商编码',
  `vendor_name` VARCHAR(128) NOT NULL COMMENT '厂商名称',
  `contact`     VARCHAR(64)      NULL COMMENT '联系人',
  `phone`       VARCHAR(255)     NULL COMMENT '联系电话（SM4 密文）',
  `address`     VARCHAR(255)     NULL,
  `remark`      VARCHAR(255)     NULL,
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `del_flag`    TINYINT      NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_vendor_code` (`vendor_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='设备厂商';

-- ------------------------------------------------------------
-- 5. 设备类型
-- 对应页面「设备类型管理」：类型 + 三套图标 + 低电量阈值 + 电量字段编码
-- icon_* 存图标 URL，前端按设备状态（在线/离线/报警）自动选用对应图标
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `dev_device_type`;
CREATE TABLE `dev_device_type` (
  `id`                 BIGINT       NOT NULL AUTO_INCREMENT,
  `type_code`          VARCHAR(32)  NOT NULL COMMENT '类型编码，如 1005',
  `type_name`          VARCHAR(64)  NOT NULL COMMENT '类型名称，如 燃气压力表',
  `sort_no`            INT          NOT NULL DEFAULT 0 COMMENT '显示顺序',
  `icon_online`        VARCHAR(255)     NULL COMMENT '在线图标',
  `icon_offline`       VARCHAR(255)     NULL COMMENT '离线图标',
  `icon_alarm`         VARCHAR(255)     NULL COMMENT '报警图标',
  `low_power_threshold` DECIMAL(8,2)    NULL COMMENT '低电量阈值，空表示不检测',
  `power_field_code`   VARCHAR(64)      NULL COMMENT '电量字段编码，用于从遥测中取值判低电',
  `remark`             VARCHAR(255)     NULL,
  `create_time`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag`           TINYINT      NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_type_code` (`type_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='设备类型';

-- ------------------------------------------------------------
-- 6. 产品与物模型
-- thing_model 存指标定义数组，监测详情页的曲线、设备管理的监测项列都由它驱动
-- 这样新增一类设备只配数据、不改代码，答辩可讲"数据驱动"
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `dev_product`;
CREATE TABLE `dev_product` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT,
  `product_key`  VARCHAR(64)  NOT NULL COMMENT '产品标识',
  `product_name` VARCHAR(128) NOT NULL COMMENT '产品名称',
  `type_id`      BIGINT       NOT NULL COMMENT '所属设备类型',
  `protocol`     VARCHAR(32)  NOT NULL DEFAULT 'MQTT' COMMENT '接入协议',
  `data_format`  VARCHAR(32)  NOT NULL DEFAULT 'JSON' COMMENT '报文格式',
  `thing_model`  JSON             NULL COMMENT '物模型：[{"key":"pressure","name":"管网压力","unit":"MPa","type":"float","precision":2}]',
  `remark`       VARCHAR(255)     NULL,
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `del_flag`     TINYINT      NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_product_key` (`product_key`),
  KEY `idx_type_id` (`type_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产品与物模型';

-- ------------------------------------------------------------
-- 7. 分组（行业分组，树形）
-- 对应页面「行业分组管理」：供水/市政/燃气/排水，排水下再挂污水管网、雨水管网
-- path 存物化路径 /2/7/，查子孙节点用 path LIKE '/2/%'，避免递归 SQL
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `dev_group`;
CREATE TABLE `dev_group` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `parent_id`   BIGINT       NOT NULL DEFAULT 0 COMMENT '父分组，0 为根',
  `group_name`  VARCHAR(128) NOT NULL COMMENT '分组名称',
  `group_type`  TINYINT      NOT NULL DEFAULT 1 COMMENT '1 行业分组 2 区域分组',
  `sort_no`     INT          NOT NULL DEFAULT 0,
  `path`        VARCHAR(255) NOT NULL DEFAULT '/' COMMENT '物化路径，如 /2/7/',
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `del_flag`    TINYINT      NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_parent` (`parent_id`),
  KEY `idx_path` (`path`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='设备分组';

-- ------------------------------------------------------------
-- 8. 设备主表
-- status: 0 离线 / 1 在线 / 2 禁用
-- last_metrics: 最近一次遥测快照（JSON 冗余）
--   —— 设备地图右侧列表要展示每条设备的压力/电压/信号，若逐条回查时序表就是典型 N+1
--      这里冗余一份快照，列表接口一次查完，答辩可以讲这个取舍
-- secret_key: 设备一机一密，SM4 加密后存储
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `dev_device`;
CREATE TABLE `dev_device` (
  `id`             BIGINT        NOT NULL AUTO_INCREMENT,
  `device_no`      VARCHAR(64)   NOT NULL COMMENT '设备编号，如 SAE_00676_CH1',
  `device_name`    VARCHAR(128)  NOT NULL COMMENT '设备名称',
  `type_id`        BIGINT        NOT NULL COMMENT '设备类型',
  `product_id`     BIGINT            NULL COMMENT '所属产品',
  `group_id`       BIGINT            NULL COMMENT '所属分组',
  `vendor_id`      BIGINT            NULL COMMENT '所属厂商',
  `longitude`      DECIMAL(10,6) NOT NULL COMMENT '经度，WGS84/CGCS2000（天地图可直接使用）',
  `latitude`       DECIMAL(10,6) NOT NULL COMMENT '纬度，WGS84/CGCS2000',
  `address`        VARCHAR(255)      NULL COMMENT '安装地址',
  `status`         TINYINT       NOT NULL DEFAULT 0 COMMENT '0 离线 1 在线 2 禁用',
  `arm_status`     TINYINT       NOT NULL DEFAULT 1 COMMENT '1 布防 0 撤防',
  `calibrate_flag` TINYINT       NOT NULL DEFAULT 0 COMMENT '是否需要校准 1 是 0 否',
  `last_metrics`   JSON              NULL COMMENT '最近一次遥测快照',
  `secret_key`     VARCHAR(255)      NULL COMMENT '设备密钥（SM4 密文）',
  `install_date`   DATE              NULL COMMENT '安装日期',
  `last_report_at` DATETIME          NULL COMMENT '最后上报时间',
  `create_time`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag`       TINYINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_device_no` (`device_no`),
  KEY `idx_type` (`type_id`),
  KEY `idx_group` (`group_id`),
  KEY `idx_status` (`status`),
  KEY `idx_geo` (`longitude`, `latitude`),
  KEY `idx_last_report` (`last_report_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='设备台账';

-- ------------------------------------------------------------
-- 9. 遥测数据（宽表 + 时间分区）
-- 为什么一个指标一行而不是一行存整个 JSON：
--   监测详情按「单指标 + 时间范围」出曲线，单指标行能吃到 (device_id, metric_key, ts) 联合索引
-- 为什么分区：演示数据量不大，但这是答辩必讲的演进点——按月/年分区，过期数据直接 DROP PARTITION
-- 注意：分区键必须包含在主键里，所以主键是 (id, ts)
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `ts_telemetry`;
CREATE TABLE `ts_telemetry` (
  `id`           BIGINT        NOT NULL AUTO_INCREMENT,
  `device_id`    BIGINT        NOT NULL COMMENT '设备主键',
  `metric_key`   VARCHAR(64)   NOT NULL COMMENT '指标编码，如 pressure / battery / flow',
  `metric_value` DECIMAL(18,4) NOT NULL COMMENT '指标值',
  `quality`      TINYINT       NOT NULL DEFAULT 0 COMMENT '0 正常 1 可疑 2 异常',
  `ts`           DATETIME      NOT NULL COMMENT '采集时间',
  PRIMARY KEY (`id`, `ts`),
  KEY `idx_device_metric_ts` (`device_id`, `metric_key`, `ts`),
  KEY `idx_ts` (`ts`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='设备遥测数据'
PARTITION BY RANGE (TO_DAYS(`ts`)) (
  PARTITION p2026 VALUES LESS THAN (TO_DAYS('2027-01-01')),
  PARTITION p2027 VALUES LESS THAN (TO_DAYS('2028-01-01')),
  PARTITION p2028 VALUES LESS THAN (TO_DAYS('2029-01-01')),
  PARTITION pmax  VALUES LESS THAN MAXVALUE
);

-- ------------------------------------------------------------
-- 10. 设备上下线流水
-- 概览页的「掉线设备数 / 掉线率」和「频繁掉线设备」都从这张表算
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `dev_online_log`;
CREATE TABLE `dev_online_log` (
  `id`         BIGINT       NOT NULL AUTO_INCREMENT,
  `device_id`  BIGINT       NOT NULL,
  `event_type` TINYINT      NOT NULL COMMENT '1 上线 0 离线',
  `event_time` DATETIME     NOT NULL,
  `client_ip`  VARCHAR(64)      NULL COMMENT '客户端 IP',
  `reason`     VARCHAR(255)     NULL COMMENT '离线原因，如 keepalive timeout',
  PRIMARY KEY (`id`),
  KEY `idx_device_time` (`device_id`, `event_time`),
  KEY `idx_time` (`event_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='设备上下线流水';

-- ------------------------------------------------------------
-- 11. 告警规则
-- 简化为单指标阈值比较 + 持续时长 + 静默期，不做完整规则引擎
-- 答辩如问"规则引擎怎么扩展"，答：预留 device_type_id + metric_key 维度，后续可加表达式字段
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `alarm_rule`;
CREATE TABLE `alarm_rule` (
  `id`               BIGINT        NOT NULL AUTO_INCREMENT,
  `rule_name`        VARCHAR(128)  NOT NULL COMMENT '规则名称',
  `device_type_id`   BIGINT            NULL COMMENT '适用设备类型，空表示全部',
  `metric_key`       VARCHAR(64)   NOT NULL COMMENT '监控指标',
  `compare_op`       VARCHAR(8)    NOT NULL DEFAULT 'GT' COMMENT 'GT 大于 / LT 小于 / EQ 等于',
  `threshold`        DECIMAL(18,4) NOT NULL COMMENT '阈值',
  `duration_seconds` INT           NOT NULL DEFAULT 0 COMMENT '持续超过阈值多少秒才告警，0 表示立即',
  `level`            TINYINT       NOT NULL DEFAULT 2 COMMENT '1 提示 2 一般 3 严重 4 紧急',
  `silence_minutes`  INT           NOT NULL DEFAULT 10 COMMENT '静默期，避免同一设备刷屏',
  `notify_channel`   VARCHAR(64)       NULL COMMENT '通知渠道，如 SMS,WEBHOOK',
  `enabled`          TINYINT       NOT NULL DEFAULT 1,
  `create_time`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `del_flag`         TINYINT       NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_type_metric` (`device_type_id`, `metric_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='告警规则';

-- ------------------------------------------------------------
-- 12. 告警记录
-- status: 0 待处理 / 1 处置中 / 2 已处置 / 3 误报
-- 概览页「报警处置状态分析」饼图直接 group by status
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `alarm_record`;
CREATE TABLE `alarm_record` (
  `id`            BIGINT        NOT NULL AUTO_INCREMENT,
  `device_id`     BIGINT        NOT NULL,
  `device_no`     VARCHAR(64)   NOT NULL COMMENT '设备编号冗余，列表免关联',
  `rule_id`       BIGINT            NULL COMMENT '触发的规则',
  `metric_key`    VARCHAR(64)   NOT NULL,
  `metric_value`  DECIMAL(18,4) NOT NULL COMMENT '触发时的值',
  `threshold`     DECIMAL(18,4)     NULL COMMENT '触发时的阈值快照',
  `level`         TINYINT       NOT NULL DEFAULT 2 COMMENT '1 提示 2 一般 3 严重 4 紧急',
  `status`        TINYINT       NOT NULL DEFAULT 0 COMMENT '0 待处理 1 处置中 2 已处置 3 误报',
  `occur_time`    DATETIME      NOT NULL COMMENT '发生时间',
  `confirm_time`  DATETIME          NULL COMMENT '确认时间',
  `handle_time`   DATETIME          NULL COMMENT '处置完成时间',
  `handler_id`    BIGINT            NULL COMMENT '处置人',
  `handle_remark` VARCHAR(500)      NULL COMMENT '处置说明',
  `create_time`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_device_time` (`device_id`, `occur_time`),
  KEY `idx_status` (`status`),
  KEY `idx_occur` (`occur_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='告警记录';

SET FOREIGN_KEY_CHECKS = 1;

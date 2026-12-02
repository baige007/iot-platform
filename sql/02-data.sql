-- ============================================================
-- 物联网设备接入系统 —— 演示种子数据
--
-- ⚠️ 安全提示（本仓库公开）：下面是本地开发 / 面试演示用的固定种子账号，
--    口令以明文写在注释里只是为了方便现场演示，拿到本仓库的人都能登录。
--    部署到任何公网或共享环境之前，必须：
--      1) 删除或改写本文件的 sys_user 初始化数据；
--      2) 改由认证服务初始化接口随机生成口令，不要写死在 SQL 里；
--      3) 为每个用户使用独立随机 salt（演示数据为统一 salt）；
--      4) 同时替换 JWT 密钥与数据库 / Redis 口令（见 README 第二十三节）。
--    生产环境不要直接执行本脚本。
--
-- 账号：admin / admin123      operator / operator123
-- 口令摘要规则：password = SM3(明文 + salt)，salt 见各用户行
-- 说明：这里的摘要由工具预先算好，正式环境账号由认证服务初始化，不写死在 SQL 里
-- ============================================================

SET NAMES utf8mb4;
USE `iot_platform`;

-- ---------------- 角色 ----------------
INSERT INTO `sys_role` (`id`, `role_code`, `role_name`, `permissions`, `remark`) VALUES
(1, 'ADMIN',    '系统管理员', '["device:read","device:write","device:delete","alarm:read","alarm:handle","overview:read"]', '全部权限'),
(2, 'OPERATOR', '运维人员',   '["device:read","alarm:read","alarm:handle","overview:read"]', '只读设备，可处置告警'),
(3, 'VIEWER',   '访客',       '["device:read","alarm:read","overview:read"]', '只读');

-- ---------------- 用户 ----------------
INSERT INTO `sys_user` (`id`, `username`, `password`, `salt`, `real_name`, `phone`, `dept_name`, `status`) VALUES
(1, 'admin',    '56d78413bc8d0bb57c766e3c26f7a1648b0a162949598b4514ca8d964ea86e13', 'a1b2c3d4e5f60718', '张管理员', '13800000001', '兰州新区城市运行管理中心', 1),
(2, 'operator', '9542f3ce2be2d4d93632231b3aac8e581b7d00e45a103be01bf8dc14bb839876', 'a1b2c3d4e5f60718', '李运维',   '13800000002', '兰州新区水务集团',         1);

INSERT INTO `sys_user_role` (`user_id`, `role_id`) VALUES (1, 1), (2, 2);

-- ---------------- 设备厂商 ----------------
INSERT INTO `dev_vendor` (`id`, `vendor_code`, `vendor_name`, `contact`, `phone`, `address`) VALUES
(1, 'V0001', '甘肃智能科技有限公司', '王工', '13900000001', '甘肃省兰州市城关区'),
(2, 'V0002', '兰州仪表制造有限公司', '刘工', '13900000002', '甘肃省兰州市安宁区');

-- ---------------- 设备类型 ----------------
INSERT INTO `dev_device_type` (`id`, `type_code`, `type_name`, `sort_no`, `icon_online`, `icon_offline`, `icon_alarm`, `low_power_threshold`, `power_field_code`) VALUES
(1,  '1003', '供热隔压站',   0, '/static/icon/type/heat_on.png',    '/static/icon/type/heat_off.png',    '/static/icon/type/heat_alarm.png',    NULL,  NULL),
(2,  '1004', '可燃气体报警器', 0, '/static/icon/type/gas_on.png',     '/static/icon/type/gas_off.png',     '/static/icon/type/gas_alarm.png',     11.00, 'battery'),
(3,  '1005', '燃气压力表',   0, '/static/icon/type/pressure_on.png','/static/icon/type/pressure_off.png','/static/icon/type/pressure_alarm.png', 11.00, 'battery'),
(4,  '1006', '燃气安全阀',   0, '/static/icon/type/valve_on.png',   '/static/icon/type/valve_off.png',   '/static/icon/type/valve_alarm.png',   11.00, 'battery'),
(5,  '1',    '水位计',       1, '/static/icon/type/level_on.png',   '/static/icon/type/level_off.png',   '/static/icon/type/level_alarm.png',   11.00, 'battery'),
(6,  '2',    '水质监测仪',   2, '/static/icon/type/water_on.png',   '/static/icon/type/water_off.png',   '/static/icon/type/water_alarm.png',   11.00, 'battery'),
(7,  '3',    '流量计',       3, '/static/icon/type/flow_on.png',    '/static/icon/type/flow_off.png',    '/static/icon/type/flow_alarm.png',    11.00, 'battery'),
(8,  '4',    '集中器',       4, '/static/icon/type/hub_on.png',     '/static/icon/type/hub_off.png',     '/static/icon/type/hub_alarm.png',     NULL,  NULL),
(9,  '5',    '井盖监测',     5, '/static/icon/type/cover_on.png',   '/static/icon/type/cover_off.png',   '/static/icon/type/cover_alarm.png',   11.00, 'battery'),
(10, '6',    '路灯',         6, '/static/icon/type/lamp_on.png',    '/static/icon/type/lamp_off.png',    '/static/icon/type/lamp_alarm.png',    NULL,  NULL);

-- ---------------- 产品与物模型 ----------------
INSERT INTO `dev_product` (`id`, `product_key`, `product_name`, `type_id`, `protocol`, `data_format`, `thing_model`) VALUES
(1, 'PROD_PRESSURE', '燃气压力监测产品', 3, 'MQTT', 'JSON',
 '[{"key":"pressure","name":"管网压力","unit":"MPa","type":"float","precision":2},{"key":"battery","name":"电池电压","unit":"V","type":"float","precision":2},{"key":"signal","name":"信号强度","unit":"dBm","type":"int","precision":0},{"key":"underVoltage","name":"欠压报警","unit":"","type":"int","precision":0},{"key":"overPressure","name":"超压报警","unit":"","type":"int","precision":0}]'),
(2, 'PROD_FLOW', '管道流量监测产品', 7, 'MQTT', 'JSON',
 '[{"key":"instantFlow","name":"瞬时流量","unit":"m³/h","type":"float","precision":2},{"key":"positiveTotal","name":"正向累计流量","unit":"m³","type":"float","precision":2},{"key":"reverseTotal","name":"逆向累计流量","unit":"m³","type":"float","precision":2},{"key":"pressure","name":"管网压力","unit":"MPa","type":"float","precision":2},{"key":"battery","name":"电池电压","unit":"V","type":"float","precision":2},{"key":"signal","name":"信号强度","unit":"dBm","type":"int","precision":0}]');

-- ---------------- 行业分组（树形，path 物化路径） ----------------
INSERT INTO `dev_group` (`id`, `parent_id`, `group_name`, `group_type`, `sort_no`, `path`) VALUES
(1, 0, '供水',     1, 1, '/1/'),
(2, 0, '市政',     1, 2, '/2/'),
(3, 0, '燃气',     1, 3, '/3/'),
(4, 0, '排水',     1, 4, '/4/'),
(5, 4, '污水管网', 1, 1, '/4/5/'),
(6, 4, '雨水管网', 1, 2, '/4/6/'),
(7, 4, '管径',     1, 3, '/4/7/'),
(8, 0, '兰州新区', 2, 1, '/8/');

-- ---------------- 设备台账 ----------------
INSERT INTO `dev_device`
(`id`, `device_no`, `device_name`, `type_id`, `product_id`, `group_id`, `vendor_id`, `longitude`, `latitude`, `address`, `status`, `arm_status`, `calibrate_flag`, `last_metrics`, `secret_key`, `install_date`, `last_report_at`) VALUES
(1, 'SAE_00676_CH1', '中川机场航站楼东区供水流量计', 7, 2, 1, 1, 103.615100, 36.507790, '兰州中川国际机场 航站楼东区给水引入管', 1, 1, 0,
 '{"signal": 42, "battery": 13.65, "pressure": 0.42, "instantFlow": 62.35, "reverseTotal": 0, "positiveTotal": 76203.72}', 'SM4:placeholder', '2025-03-12', '2026-11-30 14:30:00'),
(2, 'SAE_00676_CH2', '中川机场航站楼西区回水流量计', 7, 2, 1, 1, 103.611500, 36.507790, '兰州中川国际机场 航站楼西区空调回水管', 0, 1, 0,
 '{"signal": 38, "battery": 13.58, "pressure": 0.02, "instantFlow": 0, "reverseTotal": 0, "positiveTotal": 76198.11}', 'SM4:placeholder', '2025-03-12', '2026-11-30 09:12:00'),
(3, 'SAE_00656_CH1', '兰州新区公共资源交易中心供热隔压站', 1, 2, 2, 1, 103.671383, 36.487045, '兰州新区公共资源交易中心 地下换热站', 1, 1, 0,
 '{"signal": 55, "battery": 13.62, "pressureIn": 1.05, "pressureOut": 0.82, "temperature": 78.5}', 'SM4:placeholder', '2025-02-18', '2026-11-30 14:28:00'),
(4, 'SAE_00656_CH2', '兰州新区经济合作局供水流量计', 7, 2, 1, 1, 103.675000, 36.487500, '兰州新区经济合作局 办公楼给水总管', 1, 1, 1,
 '{"signal": 22, "battery": 12.9, "pressure": 0.05, "instantFlow": 3.1, "reverseTotal": 0, "positiveTotal": 30188.44}', 'SM4:placeholder', '2025-05-20', '2026-11-29 21:40:00'),
(5, 'SAE_00702_CH1', '兰州新区瑞岭名郡学校污水检查井监测', 9, 2, 5, 1, 103.681079, 36.481247, '兰州新区瑞岭名郡学校 北侧污水检查井 W-27', 1, 1, 0,
 '{"tilt": 0, "signal": 44, "battery": 13.55, "vibration": 0}', 'SM4:placeholder', '2025-09-01', '2026-11-30 14:29:00'),
(6, 'SAE_00702_CH2', '中国农业银行兰州新区支行燃气报警器', 2, 2, 3, 2, 103.688500, 36.478500, '中国农业银行兰州新区支行 职工食堂燃气表间', 1, 1, 0,
 '{"signal": 30, "battery": 10.2, "pressure": 0.28, "gasConcentration": 0}', 'SM4:placeholder', '2025-07-08', '2026-11-30 06:15:00'),
(7, 'SAE_00828_CH1', '栖霞湖公园雨水调蓄池液位计', 5, 2, 6, 1, 103.673990, 36.474600, '兰州新区栖霞湖公园 雨水调蓄池', 1, 1, 0,
 '{"level": 1.24, "signal": 46, "battery": 13.7, "temperature": 12.5}', 'SM4:placeholder', '2025-09-01', '2026-11-30 14:31:00'),
(8, 'SAE_00828_CH2', '兰州新区体育公园污水检查井监测', 9, 2, 5, 1, 103.667500, 36.471500, '兰州新区体育公园 东侧污水检查井 W-08', 0, 1, 0,
 '{"tilt": 1.2, "signal": 19, "battery": 10.4, "vibration": 0}', 'SM4:placeholder', '2025-09-01', '2026-11-28 18:22:00'),
(9, 'SAE_00534_CH1', '兰州电力科学研究院食堂燃气压力表', 3, 2, 3, 2, 103.700331, 36.500242, '兰州电力科学研究院 职工食堂燃气表间', 1, 1, 0,
 '{"signal": 51, "battery": 13.8, "pressure": 0.86, "overPressure": 1, "underVoltage": 0}', 'SM4:placeholder', '2025-07-08', '2026-11-30 14:30:30'),
(10, 'SAE_00930_CH1', '甘肃卫生职业学院附属医院供水流量计', 7, 1, 1, 1, 103.736911, 36.546860, '甘肃卫生职业学院附属医院 给水总管', 1, 1, 0,
 '{"signal": 40, "battery": 13.77, "pressure": 0.38, "instantFlow": 18.2, "reverseTotal": 0, "positiveTotal": 30211.05}', 'SM4:placeholder', '2024-11-05', '2026-11-30 08:05:00');

-- ---------------- 告警规则 ----------------
INSERT INTO `alarm_rule` (`id`, `rule_name`, `device_type_id`, `metric_key`, `compare_op`, `threshold`, `duration_seconds`, `level`, `silence_minutes`, `notify_channel`, `enabled`) VALUES
(1, '管网压力超上限', NULL, 'pressure', 'GT', 0.80, 60, 3, 10, 'SMS',  1),
(2, '管网压力低于下限', NULL, 'pressure', 'LT', 0.10, 60, 3, 10, 'SMS',  1),
(3, '电池欠压',       NULL, 'battery',  'LT', 11.00, 0, 2, 60, 'WEBHOOK', 1),
(4, '瞬时流量异常',   7, 'instantFlow', 'LT', 0.00, 300, 1, 30, NULL, 1);

-- ---------------- 告警记录（演示用，覆盖概览饼图的四种状态） ----------------
INSERT INTO `alarm_record`
(`device_id`, `device_no`, `rule_id`, `metric_key`, `metric_value`, `threshold`, `level`, `status`, `occur_time`, `confirm_time`, `handle_time`, `handler_id`, `handle_remark`) VALUES
(2, 'SAE_00676_CH2', 2, 'pressure', 0.0200, 0.1000, 3, 2, '2026-11-28 09:12:00', NULL, '2026-11-28 10:30:00', 2, '现场确认回水阀半闭，已开启'),
(4, 'SAE_00656_CH2', 2, 'pressure', 0.0500, 0.1000, 3, 1, '2026-11-29 21:40:00', '2026-11-29 21:55:00', NULL, 2, NULL),
(6, 'SAE_00702_CH2', 3, 'battery', 10.2000, 11.0000, 2, 0, '2026-11-30 06:15:00', NULL, NULL, NULL, NULL),
(8, 'SAE_00828_CH2', 3, 'battery', 10.4000, 11.0000, 2, 0, '2026-11-30 06:20:00', NULL, NULL, NULL, NULL),
(9, 'SAE_00534_CH1', 1, 'pressure', 0.8600, 0.8000, 3, 3, '2026-11-27 15:40:00', NULL, '2026-11-27 16:05:00', 1, '传感器漂移，判定误报并重新标定');

-- ---------------- 上下线流水（供掉线率演示） ----------------
INSERT INTO `dev_online_log` (`device_id`, `event_type`, `event_time`, `client_ip`, `reason`) VALUES
(1, 1, '2026-11-30 08:00:00', '10.20.1.11', NULL),
(2, 0, '2026-11-30 09:12:00', '10.20.1.12', 'keepalive timeout'),
(3, 1, '2026-11-30 08:00:05', '10.20.1.13', NULL),
(4, 0, '2026-11-29 21:40:00', '10.20.1.14', 'client disconnected'),
(5, 1, '2026-11-30 08:00:09', '10.20.1.15', NULL),
(6, 0, '2026-11-30 06:15:00', '10.20.1.16', 'keepalive timeout'),
(7, 1, '2026-11-30 08:00:12', '10.20.1.17', NULL),
(8, 0, '2026-11-28 18:22:00', '10.20.1.18', 'network unreachable'),
(9, 1, '2026-11-30 08:00:15', '10.20.1.19', NULL),
(10, 0, '2026-11-30 08:05:00', '10.20.1.20', 'keepalive timeout');

-- ---------------- 遥测样例（近 2 小时，10 分钟粒度，供监测详情曲线） ----------------
-- 真实数据由 MQTT 模拟器持续写入，这里只铺一点底，保证前端首次打开不是空图
INSERT INTO `ts_telemetry` (`device_id`, `metric_key`, `metric_value`, `quality`, `ts`)
SELECT 1, 'pressure', 0.40 + (SEQ / 100) * 0.3, 0,
       DATE_SUB('2026-11-30 14:30:00', INTERVAL SEQ * 10 MINUTE)
FROM (
  SELECT 0 AS SEQ UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
  UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9
  UNION ALL SELECT 10 UNION ALL SELECT 11
) t;

INSERT INTO `ts_telemetry` (`device_id`, `metric_key`, `metric_value`, `quality`, `ts`)
SELECT 1, 'instantFlow', 60 + (SEQ % 5) * 1.7, 0,
       DATE_SUB('2026-11-30 14:30:00', INTERVAL SEQ * 10 MINUTE)
FROM (
  SELECT 0 AS SEQ UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
  UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9
  UNION ALL SELECT 10 UNION ALL SELECT 11
) t;

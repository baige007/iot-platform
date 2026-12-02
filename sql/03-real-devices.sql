-- ============================================================================
-- 演示数据校正：把设备台账对齐兰州新区真实地理
--
-- 【坐标是怎么来的，这一点必须能交代清楚】
--
-- 不用地理编码接口（本机调用返回 301013「权限类型错误」，见 README 第十四节），
-- 也不用猜。做法是：把天地图官方 WMTS 瓦片在浏览器里拼成 z=16 底图，
-- 叠加 0.002° 经纬度网格，在图上逐字读出每个机构注记所在的格子。
--
-- 注记来自天地图 cva_w 注记层，是官方数据；底图来自 vec_w 底图。
-- 核对用的原始截图存 docs/proof/z6_*.png，每一张都带请求 URL 和坐标，
-- 可以复制 URL 到浏览器直接复现。
--
-- 【踩过的坑，答辩时可以讲】
--
-- 第一版是在 z=15 图上读的，字小且注记密集，结果把「公共资源交易中心」读偏了 2 公里、
-- 「栖霞湖」当成了「萃珠湖」、「第七小学」落到了水秦快速路旁的城郊。
-- 教训：**图上看得见，不等于读得对**。z=15 只能用来定位大致片区，
-- 落到具体坐标必须 z=16 逐点复核。
--
-- 【布点原则】
--
-- 1. 每台设备都落在 z=16 图上能逐字确认的锚点上（机构注记或明确的道路节点）。
-- 2. 命名用「锚点 + 监测对象」，不用 in/out 这类现场简称。
-- 3. last_metrics 字段与该设备类型的物模型一致，前端「监测项」才不会显示裸字段码。
-- 4. 排水设备挂到子分组（污水 / 雨水管网），用来验证物化路径的子树查询。
-- 5. 告警与设备类型、规则严格对应。
--
-- 可重复执行。
-- ============================================================================

USE iot_platform;

-- ---------------------------------------------------------------------------
-- 1. 设备台账
-- ---------------------------------------------------------------------------
UPDATE dev_device SET
  device_name = '中川机场航站楼东区供水流量计',
  type_id = 7, group_id = 1, vendor_id = 1,
  longitude = 103.615100, latitude = 36.507790
  address = '兰州中川国际机场 航站楼东区给水引入管',
  status = 1, arm_status = 1, calibrate_flag = 0, install_date = '2025-03-12',
  last_metrics = '{"signal": 42, "battery": 13.65, "pressure": 0.42, "instantFlow": 62.35, "positiveTotal": 76203.72, "reverseTotal": 0}'
WHERE id = 1;

UPDATE dev_device SET
  device_name = '中川机场航站楼西区回水流量计',
  type_id = 7, group_id = 1, vendor_id = 1,
  longitude = 103.611500, latitude = 36.507790
  address = '兰州中川国际机场 航站楼西区空调回水管',
  status = 0, arm_status = 1, calibrate_flag = 0, install_date = '2025-03-12',
  last_metrics = '{"signal": 38, "battery": 13.58, "pressure": 0.02, "instantFlow": 0, "positiveTotal": 76198.11, "reverseTotal": 0}'
WHERE id = 2;

UPDATE dev_device SET
  device_name = '兰州新区公共资源交易中心供热隔压站',
  type_id = 1, group_id = 2, vendor_id = 1,
  longitude = 103.671383, latitude = 36.487045
  address = '兰州新区公共资源交易中心 地下换热站',
  status = 1, arm_status = 1, calibrate_flag = 0, install_date = '2025-02-18',
  last_metrics = '{"signal": 55, "battery": 13.62, "pressureIn": 1.05, "pressureOut": 0.82, "temperature": 78.50}'
WHERE id = 3;

UPDATE dev_device SET
  device_name = '兰州新区经济合作局供水流量计',
  type_id = 7, group_id = 1, vendor_id = 1,
  longitude = 103.675000, latitude = 36.487500
  address = '兰州新区经济合作局 办公楼给水总管',
  status = 1, arm_status = 1, calibrate_flag = 1, install_date = '2025-05-20',
  last_metrics = '{"signal": 22, "battery": 12.90, "pressure": 0.05, "instantFlow": 3.10, "positiveTotal": 30188.44, "reverseTotal": 0}'
WHERE id = 4;

UPDATE dev_device SET
  device_name = '兰州新区瑞岭名郡学校污水检查井监测',
  type_id = 9, group_id = 5, vendor_id = 1,
  longitude = 103.681079, latitude = 36.481247
  address = '兰州新区瑞岭名郡学校 北侧污水检查井 W-27',
  status = 1, arm_status = 1, calibrate_flag = 0, install_date = '2025-09-01',
  last_metrics = '{"signal": 44, "battery": 13.55, "tilt": 0, "vibration": 0}'
WHERE id = 5;

UPDATE dev_device SET
  device_name = '中国农业银行兰州新区支行燃气报警器',
  type_id = 2, group_id = 3, vendor_id = 2,
  longitude = 103.688500, latitude = 36.478500
  address = '中国农业银行兰州新区支行 职工食堂燃气表间',
  status = 1, arm_status = 1, calibrate_flag = 0, install_date = '2025-07-08',
  last_metrics = '{"signal": 30, "battery": 10.20, "gasConcentration": 0, "pressure": 0.28}'
WHERE id = 6;

UPDATE dev_device SET
  device_name = '栖霞湖公园雨水调蓄池液位计',
  type_id = 5, group_id = 6, vendor_id = 1,
  longitude = 103.673990, latitude = 36.474600
  address = '兰州新区栖霞湖公园 雨水调蓄池',
  status = 1, arm_status = 1, calibrate_flag = 0, install_date = '2025-09-01',
  last_metrics = '{"signal": 46, "battery": 13.70, "level": 1.24, "temperature": 12.50}'
WHERE id = 7;

UPDATE dev_device SET
  device_name = '兰州新区体育公园污水检查井监测',
  type_id = 9, group_id = 5, vendor_id = 1,
  longitude = 103.667500, latitude = 36.471500
  address = '兰州新区体育公园 东侧污水检查井 W-08',
  status = 0, arm_status = 1, calibrate_flag = 0, install_date = '2025-09-01',
  last_metrics = '{"signal": 19, "battery": 10.40, "tilt": 1.20, "vibration": 0}'
WHERE id = 8;

UPDATE dev_device SET
  device_name = '兰州电力科学研究院食堂燃气压力表',
  type_id = 3, group_id = 3, vendor_id = 2,
  longitude = 103.700331, latitude = 36.500242
  address = '兰州电力科学研究院 职工食堂燃气表间',
  status = 1, arm_status = 1, calibrate_flag = 0, install_date = '2025-07-08',
  last_metrics = '{"signal": 51, "battery": 13.80, "pressure": 0.86, "overPressure": 1, "underVoltage": 0}'
WHERE id = 9;

UPDATE dev_device SET
  device_no = 'SAE_00930_CH1',
  device_name = '甘肃卫生职业学院附属医院供水流量计',
  type_id = 7, group_id = 1, vendor_id = 1,
  longitude = 103.736911, latitude = 36.546860
  address = '甘肃卫生职业学院附属医院 给水总管',
  status = 1, arm_status = 1, calibrate_flag = 0, install_date = '2024-11-05',
  last_metrics = '{"signal": 40, "battery": 13.77, "pressure": 0.38, "instantFlow": 18.20, "positiveTotal": 30211.05, "reverseTotal": 0}'
WHERE id = 10;

-- ---------------------------------------------------------------------------
-- 2. 告警记录：与设备类型、规则一一对应
-- ---------------------------------------------------------------------------
DELETE FROM alarm_record;
INSERT INTO alarm_record
  (device_id, device_no, rule_id, metric_key, metric_value, threshold, level, status,
   occur_time, confirm_time, handle_time, handler_id, handle_remark) VALUES
  (2,  'SAE_00676_CH2', 2, 'pressure', 0.02, 0.10, 3, 2,
   '2026-11-28 09:12:00', NULL, '2026-11-28 10:30:00', 2, '现场确认回水阀半闭，已开启'),
  (4,  'SAE_00656_CH2', 2, 'pressure', 0.05, 0.10, 3, 1,
   '2026-11-29 21:40:00', '2026-11-29 21:55:00', NULL, 2, NULL),
  (6,  'SAE_00702_CH2', 3, 'battery',  10.20, 11.00, 2, 0,
   '2026-11-30 06:15:00', NULL, NULL, NULL, NULL),
  (8,  'SAE_00828_CH2', 3, 'battery',  10.40, 11.00, 2, 0,
   '2026-11-30 06:20:00', NULL, NULL, NULL, NULL),
  (9,  'SAE_00534_CH1', 1, 'pressure', 0.86, 0.80, 3, 3,
   '2026-11-27 15:40:00', NULL, '2026-11-27 16:05:00', 1, '传感器漂移，判定误报并重新标定');

-- ---------------------------------------------------------------------------
-- 3. 规则 1/2 原来只绑燃气压力表，但供水流量计也上报 pressure，放开为通用
-- ---------------------------------------------------------------------------
UPDATE alarm_rule SET device_type_id = NULL WHERE id IN (1, 2);

-- ---------------------------------------------------------------------------
-- 4. 校验
-- ---------------------------------------------------------------------------
SELECT d.id, d.device_no, d.device_name, t.type_name, g.group_name,
       d.longitude, d.latitude, d.status, d.calibrate_flag
  FROM dev_device d
  LEFT JOIN dev_device_type t ON t.id = d.type_id
  LEFT JOIN dev_group g ON g.id = d.group_id
 WHERE d.del_flag = 0
 ORDER BY d.id;

SELECT a.id, d.device_name, r.rule_name, a.metric_key, a.metric_value, a.level, a.status
  FROM alarm_record a
  LEFT JOIN dev_device d ON d.id = a.device_id
  LEFT JOIN alarm_rule r ON r.id = a.rule_id
 ORDER BY a.id;

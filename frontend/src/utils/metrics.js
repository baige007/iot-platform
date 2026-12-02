/**
 * 指标字段的展示名。
 *
 * <p>后端 `last_metrics` 里存的是物模型字段码（pressure / instantFlow / ...），
 * 直接展示给用户是英文 key，必须映射成中文。
 *
 * <p>为什么不把中文名也从后端下发：字段码是设备上报的「协议约定」，
 * 中文名是「界面文案」，两者变更频率不同——文案调整不该动协议。
 * 等接入多语言时，这里换成 i18n 词条即可。
 */
export const METRIC_LABELS = {
  pressure: '压力',
  voltage: '电压',
  signal: '信号',
  flow: '流量',
  instantFlow: '瞬时流量',
  positiveTotal: '正向累计',
  reverseTotal: '反向累计',
  temperature: '温度',
  level: '液位',
  battery: '电量',
  current: '电流',
  humidity: '湿度',
  co2: 'CO₂',
  gasConcentration: '燃气浓度',
  tilt: '倾角',
  vibration: '振动',
  pressureIn: '一次侧压力',
  pressureOut: '二次侧压力',
  overPressure: '超压',
  underVoltage: '欠压'
}

/** 指标单位，弹窗里带上更专业 */
export const METRIC_UNITS = {
  pressure: 'MPa',
  voltage: 'V',
  signal: 'dBm',
  flow: 'm³/h',
  instantFlow: 'm³/h',
  positiveTotal: 'm³',
  reverseTotal: 'm³',
  temperature: '℃',
  level: 'm',
  battery: '%',
  current: 'A',
  humidity: '%',
  co2: 'ppm',
  gasConcentration: '%LEL',
  tilt: '°'
}

/**
 * 标志位字段：值为 0 表示「正常」，展示出来只会干扰阅读。
 *
 * <p>这类字段不是「测量值」而是「状态位」，和 pressure 这种有量纲的指标混在一列里，
 * 会出现「压力 0.86 MPa · 超压 1 · 欠压 0」——后两项纯属噪音。
 * 所以为 0 时直接过滤，为 1 时才显示成醒目的中文名。
 */
const FLAG_KEYS = new Set(['overPressure', 'underVoltage', 'vibration'])

/**
 * 把后端的 metrics 对象转成可渲染的条目数组。
 *
 * <p>过滤规则：标志位为 0 时丢弃；其余字段保留。
 * 前端多处（设备列表、地图气泡、监测详情）共用这一份逻辑，
 * 避免三处各写一遍、以后改规则时漏掉一处。
 *
 * @param {object} metrics last_metrics 反序列化后的对象
 * @returns {{key: string, label: string, value: string, raw: *}[]}
 */
export function metricEntries(metrics) {
  if (!metrics || typeof metrics !== 'object') {
    return []
  }
  return Object.entries(metrics)
    .filter(([key, value]) => !(FLAG_KEYS.has(key) && Number(value) === 0))
    .map(([key, value]) => ({
      key,
      label: metricLabel(key),
      value: FLAG_KEYS.has(key) ? '是' : metricText(key, value),
      raw: value
    }))
}

/**
 * 取指标的中文名。
 *
 * @param {string} key 物模型字段码
 */
export function metricLabel(key) {
  return METRIC_LABELS[key] || key
}

/**
 * 取指标的「值 + 单位」，数值保留两位。
 *
 * @param {string} key 字段码
 * @param {*} value 值
 */
export function metricText(key, value) {
  const unit = METRIC_UNITS[key]
  const shown = typeof value === 'number' ? Number(value.toFixed(decimals(value))) : value
  return unit ? `${shown} ${unit}` : String(shown)
}

/**
 * 小数位数。
 *
 * <p>统一两位会把 {@code 0.0999} 显示成 {@code 0.1}——和阈值 {@code 0.1} 并排一放，
 * 看起来就是「0.1 低于 0.1」的假告警，运维第一反应是规则配错了。
 * 所以小于 1 的量（压力、液位、倾角）保留四位，其余仍按两位。
 * 四位而不是三位：{@code 0.0996} 保留三位也是 {@code 0.1}，仍然会和阈值撞上。
 */
function decimals(value) {
  return Math.abs(value) < 1 && value !== 0 ? 4 : 2
}

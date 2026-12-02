<template>
  <div ref="host" class="base-chart" :style="{ height }" />
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
// 按需引入：全量 import 'echarts' 会把地图、3D、关系图全打进来（约 1MB），
// 本项目只用折线/柱状/饼图，注册这四样足够，打包体积能降到三分之一
import * as echarts from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'

echarts.use([
  LineChart,
  BarChart,
  PieChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  CanvasRenderer
])

/**
 * ECharts 轻封装。
 *
 * <p>只做三件容易忘、忘了又很难查的事：
 * <ol>
 *   <li><b>容器尺寸变化时 resize</b>。侧边栏收起、窗口拖动都会改变宽度，
 *       不 resize 的图表会一直保持初始化时的宽度，右侧留一条空白。</li>
 *   <li><b>销毁时 dispose</b>。ECharts 实例持有 canvas 与事件监听，
 *       路由切走不释放，来回切几次就是内存泄漏。</li>
 *   <li><b>setOption 传 notMerge=true</b>。默认的合并模式在数据项变少时
 *       会残留上一次的系列，表现为「切到只有 3 个指标的设备，图上还挂着 6 条线」。</li>
 * </ol>
 *
 * @example
 * <BaseChart :option="option" height="220px" />
 */
const props = defineProps({
  option: { type: Object, default: () => ({}) },
  height: { type: String, default: '240px' }
})

const host = ref(null)
let chart = null
let observer = null

function render() {
  if (!chart) {
    return
  }
  chart.setOption(props.option || {}, true)
}

onMounted(async () => {
  await nextTick()
  chart = echarts.init(host.value)
  render()
  // ResizeObserver 比监听 window.resize 准：侧边栏折叠不会触发 window.resize
  observer = new ResizeObserver(() => chart && chart.resize())
  observer.observe(host.value)
})

watch(
  () => props.option,
  () => render(),
  { deep: true }
)

onBeforeUnmount(() => {
  if (observer) {
    observer.disconnect()
    observer = null
  }
  if (chart) {
    chart.dispose()
    chart = null
  }
})
</script>

<style scoped>
.base-chart {
  width: 100%;
}
</style>

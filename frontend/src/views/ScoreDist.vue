<template>
  <el-alert
  v-if="isMock"
  title="界面示意（mock），非 E 封版 SC 验收证据；最终以真实 run 环境截图为准"
  type="warning"
  show-icon
  :closable="false"
  style="margin-bottom: 16px;"
/>
  <div class="score-dist">
    <el-card style="margin-bottom: 16px;">
      <el-form :inline="true">
        <el-form-item label="运行ID">
          <el-input v-model="runId" style="width: 120px;" placeholder="999" />
          <span style="margin-left: 8px; color: #909399; font-size: 12px;">
            测试用：998=空态，997=错误态
          </span>
        </el-form-item>
        <el-form-item label="批次">
          <el-select
            v-model="batch"
            disabled
            placeholder="待后端支持按批次切分"
            style="width: 220px;"
          >
            <el-option label="当前后端仅返回整体分布" value="all" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="fetchData" :loading="loading">查询</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-alert
      title="说明：StatsController /score-distribution 当前只按 runId 返回整体 50 分档分布，未支持 batch 参数。按 #56 缺口反馈，暂展示总体分布，不自行造批次数据。"
      type="warning"
      show-icon
      :closable="false"
      style="margin-bottom: 16px;"
    />

    <el-alert
      v-if="errorMsg"
      :title="errorMsg"
      type="error"
      show-icon
      style="margin-bottom: 16px;"
    />

    <el-card v-loading="loading">
      <template #header>
        <span>分数分布直方图（已录取考生，50分一档）</span>
      </template>

      <!-- 关键：用 v-show，不要用 v-if，保证 DOM 不被销毁 -->
      <div
        v-show="chartData.length > 0"
        ref="chartRef"
        style="width: 100%; height: 420px;"
      />

      <el-empty
        v-if="!loading && chartData.length === 0"
        description="暂无分数分布数据"
      />
    </el-card>
  </div>
</template>

<script setup>
import { ref, nextTick, onMounted, onUnmounted } from 'vue'
import * as echarts from 'echarts'
import request from '@/api/request'

const runId = ref('999')
const batch = ref('all')
const loading = ref(false)
const errorMsg = ref('')
const chartData = ref([])
const chartRef = ref(null)
const isMock = import.meta.env.VITE_USE_MOCK !== 'false'

let chartInstance = null
let resizeObserver = null

const initOrResizeChart = () => {
  if (!chartRef.value) return
  if (chartRef.value.clientWidth === 0) return

  // 如果 ECharts 实例绑定的不是当前 DOM，先销毁旧实例
  if (chartInstance && chartInstance.getDom() !== chartRef.value) {
    chartInstance.dispose()
    chartInstance = null
  }

  if (!chartInstance) {
    chartInstance = echarts.init(chartRef.value)
  }

  const ranges = chartData.value.map(item => item.range)
  const counts = chartData.value.map(item => item.count)

  chartInstance.setOption(
    {
      tooltip: { trigger: 'axis' },
      grid: { left: 50, right: 30, top: 40, bottom: 50 },
      xAxis: {
        type: 'category',
        name: '分数区间',
        data: ranges,
        axisLabel: { rotate: 30 }
      },
      yAxis: {
        type: 'value',
        name: '人数'
      },
      series: [
        {
          name: '已录取人数',
          type: 'bar',
          data: counts,
          barMaxWidth: 40,
          itemStyle: { color: '#409eff' }
        }
      ]
    },
    true // notMerge=true，避免第二次查询残留旧数据
  )

  chartInstance.resize()
}

const renderChart = async () => {
  await nextTick()
  requestAnimationFrame(() => {
    initOrResizeChart()
  })
}

const fetchData = async () => {
  if (!runId.value) {
    errorMsg.value = '请输入运行ID'
    return
  }

  loading.value = true
  errorMsg.value = ''
  chartData.value = []

  try {
    const res = await request.get(`/runs/${runId.value}/stats/score-distribution`)
    chartData.value = res.data || []
  } catch (e) {
    errorMsg.value = '加载分数分布失败，请检查运行ID或后端接口'
  } finally {
    loading.value = false
  }

  if (chartData.value.length > 0) {
    await renderChart()
  } else if (chartInstance) {
    chartInstance.clear()
  }
}

const onResize = () => {
  if (chartInstance) chartInstance.resize()
}

onMounted(() => {
  // 初始不自动加载，点击查询后才出图
  window.addEventListener('resize', onResize)

  if (chartRef.value) {
    resizeObserver = new ResizeObserver(() => {
      if (chartInstance) chartInstance.resize()
    })
    resizeObserver.observe(chartRef.value)
  }
})

onUnmounted(() => {
  window.removeEventListener('resize', onResize)
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
  if (chartInstance) {
    chartInstance.dispose()
    chartInstance = null
  }
})
</script>

<style scoped>
.score-dist { padding: 4px; }
</style>
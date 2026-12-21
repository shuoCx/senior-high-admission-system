<template>
  <div class="score-dist">
    <el-alert
      v-if="isMock"
      title="界面示意（mock），非 E 封版 SC 验收证据；最终以真实 run 环境截图为准"
      type="warning"
      show-icon
      :closable="false"
      style="margin-bottom: 16px;"
    />

    <el-card style="margin-bottom: 16px;">
      <el-form :inline="true">
        <el-form-item label="运行ID">
          <el-input v-model="runId" style="width: 120px;" placeholder="请输入运行ID" />
          <span v-if="isMock" style="margin-left: 8px; color: #909399; font-size: 12px;">
            测试用：998=空态，997=错误态
          </span>
        </el-form-item>
        <el-form-item label="批次">
          <el-select
            v-model="batch"
            disabled
            placeholder="暂不支持按批次切分"
            style="width: 220px;"
          >
            <el-option label="当前仅返回整体分布" value="all" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="fetchData" :loading="loading">查询</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-alert
      v-if="isMock"
      title="说明：StatsController /score-distribution 当前只按 runId 返回整体 50 分档分布，未支持 batch 参数。按 #56 缺口反馈，暂展示总体分布，不自行造批次数据。"
      type="warning"
      show-icon
      :closable="false"
      style="margin-bottom: 16px;"
    />
    <el-alert
      v-else
      title="当前版本仅展示总体分数分布，暂不支持按批次筛选。"
      type="info"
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

const isMock = import.meta.env.VITE_USE_MOCK !== 'false'

const runId = ref(isMock ? '999' : '')
const batch = ref('all')
const loading = ref(false)
const errorMsg = ref('')
const chartData = ref([])
const chartRef = ref(null)

let chartInstance = null
let resizeObserver = null

const initOrResizeChart = () => {
  if (!chartRef.value) return
  if (chartRef.value.clientWidth === 0) return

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
    true
  )

  chartInstance.resize()
}

const renderChart = async () => {
  await nextTick()
  requestAnimationFrame(() => {
    initOrResizeChart()
  })
}

const initRunId = async () => {
  if (isMock || runId.value) return
  try {
    const res = await request.get('/runs?page=1&size=20')
    const list = res.data?.list || []
    if (list.length > 0 && list[0].runId != null) {
      runId.value = String(list[0].runId)
    }
  } catch (e) {
    // 忽略，用户可手动输入
  }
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

onMounted(async () => {
  await initRunId()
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
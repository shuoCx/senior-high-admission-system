<template>
  <div class="dispatch-view">
    <h2>投档执行</h2>

    <el-alert
      v-if="isMock"
      title="当前为 mock 演示数据，真实接口待 A/G 补齐后联调"
      type="warning"
      show-icon
      :closable="false"
      style="margin-bottom: 16px;"
    />

    <el-card class="box-card" style="margin-bottom: 20px;">
      <el-form :inline="true">
        <el-form-item label="数据版本 (dataVersion)">
          <el-input v-model="dataVersion" style="width: 150px;" placeholder="如: 1" />
        </el-form-item>
        <el-form-item label="第一梯度线 G1">
          <el-input v-model="g1" style="width: 110px;" placeholder="712" />
        </el-form-item>
        <el-form-item label="梯度间隔 Δ">
          <el-input v-model="delta" style="width: 110px;" placeholder="40" />
        </el-form-item>
        <el-form-item label="最低控制线 L">
          <el-input v-model="minLine" style="width: 110px;" placeholder="492" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="startRun(false)" :loading="loading">发起投档</el-button>
        </el-form-item>
        <!-- 模拟错误 1003 只在 mock 模式有意义：真实后端不认识 triggerError 参数 -->
        <el-form-item v-if="isMock">
          <el-button type="danger" plain @click="startRun(true)">模拟错误 1003</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="box-card" v-if="runId">
      <template #header>
        <div class="card-header">
          <span>运行状态：Run #{{ runId }}</span>
          <el-tag :type="statusTagType">{{ statusText }}</el-tag>
        </div>
      </template>

      <el-descriptions title="运行信息" :column="3" border>
        <el-descriptions-item label="状态">{{ statusText }}</el-descriptions-item>
        <el-descriptions-item label="已录取人数">{{ display(runData.admittedCount) }}</el-descriptions-item>
        <el-descriptions-item label="日志条数">{{ display(runData.logCount) }}</el-descriptions-item>
        <el-descriptions-item label="当前批次">{{ batchText }}</el-descriptions-item>
        <el-descriptions-item label="当前轮次">{{ roundText }}</el-descriptions-item>
        <el-descriptions-item label="进度">{{ progressText }}</el-descriptions-item>
      </el-descriptions>
      <el-progress
        v-if="runData.progressPercent !== null && runData.progressPercent !== undefined"
        :percentage="runData.progressPercent"
        :status="isFailed ? 'exception' : (isDone ? 'success' : undefined)"
        style="margin-top: 12px;"
      />
    </el-card>

    <div v-if="isDone">
      <el-card class="box-card" style="margin-top: 20px;">
        <template #header><span>计划余额刷新（/runs/{id}/plans）</span></template>
        <el-table :data="balances" border size="small">
          <el-table-column prop="planId" label="计划ID" width="90" />
          <el-table-column prop="schoolName" label="高中" min-width="160" />
          <el-table-column prop="batch" label="批次" width="70" />
          <el-table-column prop="category" label="类别" width="70" />
          <el-table-column label="名额初中" min-width="140">
            <template #default="scope">
              {{ scope.row.juniorName || scope.row.juniorId || '—' }}
            </template>
          </el-table-column>
          <el-table-column prop="initialQuota" label="初始名额" width="90" />
          <el-table-column prop="transferredIn" label="转入" width="80" />
          <el-table-column prop="transferredOut" label="转出" width="80" />
          <el-table-column prop="admittedCount" label="已录" width="80" />
          <el-table-column prop="remaining" label="剩余" width="80" />
          <el-table-column label="完成率" width="100">
            <template #default="scope">{{ formatRate(scope.row.completionRate) }}</template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card class="box-card" style="margin-top: 20px;">
        <template #header><span>结转流水（/runs/{id}/transfers）</span></template>
        <el-table :data="transfers" border size="small">
          <el-table-column type="expand">
            <template #default="scope">
              <el-table :data="scope.row.details || []" size="small" border style="width: 100%">
                <el-table-column prop="juniorId" label="初中编号" width="120" />
                <el-table-column prop="juniorName" label="初中校名" min-width="160" />
                <el-table-column prop="amount" label="结转数量" width="100" />
              </el-table>
            </template>
          </el-table-column>
          <el-table-column prop="fromSchoolName" label="来源高中" min-width="160" />
          <el-table-column prop="fromBatch" label="来源批次" width="90" />
          <el-table-column prop="toSchoolName" label="去向高中" min-width="160" />
          <el-table-column prop="toBatch" label="去向批次" width="90" />
          <el-table-column prop="amount" label="结转数量" width="100" />
        </el-table>
      </el-card>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onUnmounted } from 'vue'
import request from '@/api/request'
import { ElMessage } from 'element-plus'

const isMock = import.meta.env.VITE_USE_MOCK !== 'false'

const dataVersion = ref('1')
const g1 = ref('712')
const delta = ref('40')
const minLine = ref('492')
const loading = ref(false)
const runId = ref(null)

const runData = ref({
  status: 1,
  admittedCount: null,
  logCount: null,
  currentBatch: null,
  currentRound: null,
  progressPercent: null
})

const balances = ref([])
const transfers = ref([])
let pollTimer = null

const isRunning = computed(() => runData.value.status === 1 || runData.value.status === 'RUNNING')
const isDone = computed(() => runData.value.status === 2 || runData.value.status === 'SUCCESS')
const isFailed = computed(() => runData.value.status === 3 || runData.value.status === 'FAILED')

const statusText = computed(() => {
  if (isRunning.value) return '进行中'
  if (isDone.value) return '完成'
  if (isFailed.value) return '失败'
  return '未知'
})

const statusTagType = computed(() => {
  if (isRunning.value) return 'warning'
  if (isDone.value) return 'success'
  if (isFailed.value) return 'danger'
  return 'info'
})

const display = (v) => (v === null || v === undefined ? '无' : v)

// 进度字段来自后端 RunDetailDTO（由投档日志真实推导），后端未返回时显示「无」而非假值
const batchText = computed(() => {
  const b = runData.value.currentBatch
  return b === null || b === undefined ? '无' : `第 ${b} 批`
})

const roundText = computed(() => {
  const r = runData.value.currentRound
  return r === null || r === undefined ? '无' : `第 ${r} 轮`
})

const progressText = computed(() => {
  const p = runData.value.progressPercent
  return p === null || p === undefined ? '无' : `${p}%`
})

const formatRate = (rate) => {
  if (rate === null || rate === undefined) return '无'
  return `${(Number(rate) * 100).toFixed(1)}%`
}

const startRun = async (triggerError = false) => {
  loading.value = true
  runId.value = null
  balances.value = []
  transfers.value = []
  if (pollTimer) clearInterval(pollTimer)

  try {
    const res = await request.post('/runs', {
      dataVersion: Number(dataVersion.value),
      g1: Number(g1.value),
      delta: Number(delta.value),
      l: Number(minLine.value),
      triggerError
    })
    runId.value = res.data.runId
    runData.value = {
      status: 1,
      admittedCount: null,
      logCount: null,
      currentBatch: null,
      currentRound: null,
      progressPercent: null
    }
    ElMessage.success('投档任务已发起！')
    startPolling()
  } catch (e) {
    // request.js 已统一 ElMessage
  } finally {
    loading.value = false
  }
}

const startPolling = () => {
  pollTimer = setInterval(async () => {
    try {
      const res = await request.get(`/runs/${runId.value}`)
      runData.value = res.data || {}
      if (isDone.value) {
        clearInterval(pollTimer)
        ElMessage.success('投档执行完成！')
        fetchRunDetails()
      } else if (isFailed.value) {
        clearInterval(pollTimer)
        ElMessage.error('投档执行失败')
      }
    } catch (e) {
      clearInterval(pollTimer)
    }
  }, 2000)
}

const fetchRunDetails = async () => {
  try {
    const [planRes, transferRes] = await Promise.all([
      request.get(`/runs/${runId.value}/plans`),
      request.get(`/runs/${runId.value}/transfers`)
    ])
    balances.value = planRes.data || []
    transfers.value = transferRes.data || []
  } catch (e) {
    // request.js 已统一提示
  }
}

onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
})
</script>

<style scoped>
.dispatch-view { padding: 20px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
</style>
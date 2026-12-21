<template>
  <div class="dispatch-view">
    <h2>投档执行</h2>
    
    <!-- 操作区 -->
    <el-card class="box-card" style="margin-bottom: 20px;">
      <el-form :inline="true">
        <el-form-item label="数据版本 (dataVersion)">
          <el-input v-model="dataVersion" style="width: 150px;" placeholder="如: 1" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="startRun(false)" :loading="loading">发起投档</el-button>
        </el-form-item>
        <el-form-item>
          <el-button type="danger" plain @click="startRun(true)">模拟错误 1003</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 进度展示区 (有 runId 时才显示) -->
    <el-card class="box-card" v-if="runId">
      <template #header>
        <div class="card-header">
          <span>运行状态：Run #{{ runId }}</span>
          <el-tag :type="runData.status === 'RUNNING' ? 'warning' : 'success'">
            {{ runData.status === 'RUNNING' ? '正在投档' : '执行完成' }}
          </el-tag>
        </div>
      </template>
      
      <div class="progress-container">
        <el-progress :percentage="runData.progressPercent" :status="runData.status === 'RUNNING' ? '' : 'success'" />
      </div>

      <el-descriptions title="当前处理进度" :column="3" border>
        <el-descriptions-item label="当前批次">第 {{ runData.currentBatch }} 批</el-descriptions-item>
        <el-descriptions-item label="当前轮次">第 {{ runData.currentRound }} 轮</el-descriptions-item>
        <el-descriptions-item label="已录取人数">{{ runData.admittedCount }} 人</el-descriptions-item>
      </el-descriptions>
    </el-card>

    <!-- 运行完成后的结果区 -->
    <div v-if="runData.status === 'SUCCESS'">
      <!-- 余额表 -->
      <el-card class="box-card" style="margin-top: 20px;">
        <template #header><span>计划余额刷新</span></template>
        <el-table :data="balances" border size="small">
          <el-table-column prop="planId" label="计划ID" width="100" />
          <el-table-column prop="initialQuota" label="初始名额" width="100" />
          <el-table-column prop="transferredIn" label="转入名额" width="100" />
          <el-table-column prop="transferredOut" label="转出名额" width="100" />
          <el-table-column prop="admittedCount" label="已录取数" width="100" />
          <el-table-column prop="remaining" label="剩余余额" width="100" />
        </el-table>
      </el-card>

      <!-- 结转表 -->
      <el-card class="box-card" style="margin-top: 20px;">
        <template #header><span>结转流水</span></template>
        <el-table :data="transfers" border size="small">
          <el-table-column prop="fromPlanId" label="来源计划" width="120" />
          <el-table-column prop="toPlanId" label="去向计划" width="120" />
          <el-table-column prop="amount" label="结转数量" width="100" />
          <el-table-column prop="type" label="结转类型" />
        </el-table>
      </el-card>
    </div>
  </div>
</template>

<script setup>
import { ref, onUnmounted } from 'vue'
import request from '@/api/request'
import { ElMessage } from 'element-plus'

const dataVersion = ref('1')
const loading = ref(false)
const runId = ref(null)

// 运行状态响应式数据
const runData = ref({
  status: 'RUNNING',
  currentBatch: 0,
  currentRound: 0,
  admittedCount: 0,
  progressPercent: 0
})

// 结果数据
const balances = ref([])
const transfers = ref([])

let pollTimer = null

// 发起投档
const startRun = async (triggerError = false) => {
  if (!dataVersion.value) {
    ElMessage.warning('请输入 dataVersion')
    return
  }
  
  loading.value = true
  runId.value = null // 重置
  runData.value.status = 'RUNNING'
  if (pollTimer) clearInterval(pollTimer)

  try {
    const res = await request.post('/runs', { 
      dataVersion: Number(dataVersion.value),
      triggerError // 传递给 mock 拦截器，决定是否报错
    })
    
    // 成功拿到 runId
    runId.value = res.data.runId
    ElMessage.success('投档任务已发起！')
    
    // 开启轮询
    startPolling()
  } catch (error) {
    // 错误已经被 request.js 的全局拦截器捕获并弹窗了（ElMessage）
    // 这里不需要再弹原生 alert
  } finally {
    loading.value = false
  }
}

// 轮询进度
const startPolling = () => {
  pollTimer = setInterval(async () => {
    try {
      const res = await request.get(`/runs/${runId.value}`)
      const data = res.data
      
      runData.value = data
      
      // 如果状态变为成功，停止轮询，并拉取余额和结转
      if (data.status === 'SUCCESS') {
        clearInterval(pollTimer)
        ElMessage.success('投档执行完成！')
        fetchRunDetails()
      }
    } catch (error) {
      clearInterval(pollTimer)
    }
  }, 2000) // 2秒间隔
}

// 拉取最终结果（余额与结转）
const fetchRunDetails = async () => {
  try {
    const [resBalances, resTransfers] = await Promise.all([
      request.get(`/runs/${runId.value}/balances`),
      request.get(`/runs/${runId.value}/transfers`)
    ])
    balances.value = resBalances.data
    transfers.value = resTransfers.data
  } catch (error) {
    console.error('拉取详情失败', error)
  }
}

// 组件销毁时清理定时器
onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
})
</script>

<style scoped>
.dispatch-view { padding: 20px; }
.progress-container { margin: 20px 0; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
</style>
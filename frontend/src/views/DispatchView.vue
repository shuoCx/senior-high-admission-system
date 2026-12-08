<template>
  <div class="dispatch-view">
    <h2>投档执行</h2>
    
    <el-card class="box-card">
      <template #header>
        <div class="card-header">
          <span>运行状态：Run #{{ runData.runId }}</span>
          <el-tag :type="runData.status === 'RUNNING' ? 'warning' : 'success'">
            {{ runData.status === 'RUNNING' ? '正在投档' : '执行完成' }}
          </el-tag>
        </div>
      </template>
      
      <div class="progress-container">
        <el-progress :percentage="runData.progressPercent" :status="runData.status === 'RUNNING' ? '' : 'success'" />
      </div>

      <el-descriptions title="当前处理进度" :column="2" border>
        <el-descriptions-item label="当前批次">第 {{ runData.currentBatch }} 批</el-descriptions-item>
        <el-descriptions-item label="当前轮次">第 {{ runData.currentRound }} 轮</el-descriptions-item>
        <el-descriptions-item label="已录取人数">{{ runData.admittedCount }} 人</el-descriptions-item>
      </el-descriptions>
      
      <div style="margin-top: 20px;">
        <el-button type="primary" @click="startRun" :loading="runData.status === 'RUNNING'">开始投档</el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { mockRunStatus } from '@/mock/index.js'

// 复制一份 mock 数据，方便演示交互
const runData = ref({ ...mockRunStatus })

const startRun = () => {
  // 这里只是模拟点击，真实情况是发 POST /api/runs
  alert('后续将在这里对接后端触发投档接口')
}
</script>

<style scoped>
.dispatch-view { padding: 20px; }
.progress-container { margin: 20px 0; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
</style>
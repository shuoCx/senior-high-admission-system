<template>
  <div class="experiment-view">
    <h2>对照实验 (滑档分析)</h2>
    <el-alert
  v-if="isMock"
  title="界面示意（mock），非 E 封版 SC 验收证据；最终以真实 run 环境截图为准"
  type="warning"
  show-icon
  :closable="false"
  style="margin-bottom: 16px;"
/>
    <el-row :gutter="20" style="margin-bottom: 20px;">
      <el-col :span="12">
        <el-card shadow="hover" header="Run A (基准)">
          <p>参数：G1 = {{ compareData.runA.params.g1 }}，Δ = {{ compareData.runA.params.delta }}，L = {{ compareData.runA.params.l }}</p>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card shadow="hover" header="Run B (对比)">
          <p>参数：G1 = {{ compareData.runB.params.g1 }}，Δ = {{ compareData.runB.params.delta }}，L = {{ compareData.runB.params.l }}</p>
        </el-card>
      </el-col>
    </el-row>

    <el-alert 
      :title="`共有 ${compareData.diffStudents.length} 名考生录取结果发生变化，${compareData.unchangedCount} 名未发生变化。`" 
      type="info" 
      style="margin-bottom: 20px;" 
      show-icon 
    />

    <h3>结果发生变化考生清单</h3>
    <el-table :data="compareData.diffStudents" border style="width: 100%; margin-bottom: 30px;">
      <el-table-column prop="studentId" label="考生号" width="120" />
      <el-table-column prop="name" label="姓名" width="120" />
      <el-table-column prop="runA结果" label="Run A 结果" />
      <el-table-column prop="runB结果" label="Run B 结果" />
      <el-table-column prop="变化说明" label="变化说明">
        <template #default="scope">
          <span style="color: #e6a23c;">{{ scope.row.变化说明 }}</span>
        </template>
      </el-table-column>
    </el-table>

    <h3>招生计划名额差异</h3>
    <el-table :data="compareData.planDiff" border style="width: 100%">
      <el-table-column prop="planId" label="计划ID" width="120" />
      <el-table-column label="Run A (已录/剩余)">
        <template #default="scope">
          {{ scope.row.runA.admittedCount }} / {{ scope.row.runA.remaining }}
        </template>
      </el-table-column>
      <el-table-column label="Run B (已录/剩余)">
        <template #default="scope">
          {{ scope.row.runB.admittedCount }} / {{ scope.row.runB.remaining }}
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { mockCompareResult } from '@/mock/index.js'

const compareData = ref(mockCompareResult)
const isMock = import.meta.env.VITE_USE_MOCK !== 'false'
</script>

<style scoped>
.experiment-view { padding: 20px; }
</style>
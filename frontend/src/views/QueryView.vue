<template>
  <div class="query-view">
    <h2>结果查询</h2>
    
    <!-- 搜索区 -->
    <el-card style="margin-bottom: 20px;">
      <el-row :gutter="20">
        <el-col :span="8">
          <el-input v-model="searchId" placeholder="请输入考生号 (如: S001)" clearable />
        </el-col>
        <el-col :span="4">
          <el-button type="primary" @click="handleSearch">查询</el-button>
        </el-col>
      </el-row>
    </el-card>

    <!-- 结果展示区 -->
    <el-card v-if="showResult && result">
      <template #header>
        <div class="card-header">
          <span>考生信息：{{ result.name }} ({{ result.studentId }})</span>
          <el-tag :type="result.admitted ? 'success' : 'danger'" size="large">
            {{ result.admitted ? '已录取' : '未录取' }}
          </el-tag>
        </div>
      </template>

      <el-descriptions title="基本信息" :column="3" border>
        <el-descriptions-item label="毕业初中">{{ result.juniorName }}</el-descriptions-item>
        <el-descriptions-item label="中考总分">{{ result.score }}</el-descriptions-item>
        <el-descriptions-item label="同分序号">{{ result.tieRank }}</el-descriptions-item>
        
        <template v-if="result.admitted">
          <el-descriptions-item label="录取学校">{{ result.admission.schoolName }}</el-descriptions-item>
          <el-descriptions-item label="录取批次">第 {{ result.admission.batch }} 批</el-descriptions-item>
          <el-descriptions-item label="志愿序号">第 {{ result.admission.choiceOrder }} 志愿</el-descriptions-item>
        </template>
        <template v-else>
          <el-descriptions-item label="落选原因" :span="3">
            <span style="color: red;">{{ result.unadmittedReason || '无' }}</span>
          </el-descriptions-item>
        </template>
      </el-descriptions>

      <h3 style="margin-top: 30px;">投档日志追踪 (Trace)</h3>
      <el-table :data="result.trace" border style="width: 100%" size="small">
        <el-table-column prop="batch" label="批次" width="80" />
        <el-table-column prop="gradLevel" label="梯度" width="80" />
        <el-table-column prop="choiceRound" label="志愿轮次" width="100" />
        <el-table-column prop="targetSchool" label="目标学校" width="150" />
        <el-table-column label="状态" width="100">
          <template #default="scope">
            <el-tag :type="scope.row.action === '录取' ? 'success' : 'info'">
              {{ scope.row.action }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="reason" label="跳过原因" />
        <el-table-column prop="balanceAfter" label="当时余额" width="100" />
      </el-table>
    </el-card>

    <el-empty v-else description="请在上方输入考生号进行查询" />
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { mockStudentResult } from '@/mock/index.js'

const searchId = ref('')
const showResult = ref(false)
const result = ref(null)

const handleSearch = () => {
  // 为了演示，不管输入什么，我们都渲染 S001 的 Mock 数据
  if (!searchId.value) {
    alert('请输入考生号')
    return
  }
  result.value = mockStudentResult
  showResult.value = true
}
</script>

<style scoped>
.query-view { padding: 20px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
</style>
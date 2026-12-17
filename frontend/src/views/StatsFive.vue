<template>
  <div class="stats-five">
    <el-card style="margin-bottom: 16px;">
      <el-form :inline="true">
        <el-form-item label="运行ID">
          <el-input v-model="runId" style="width: 120px;" placeholder="999" />
          <span style="margin-left: 8px; color: #909399; font-size: 12px;">
            测试用：998=空态，997=错误态
          </span>
        </el-form-item>
        <el-form-item label="批次">
          <el-select v-model="batchFilter" clearable placeholder="全部批次" style="width: 140px;">
            <el-option label="第1批" :value="1" />
            <el-option label="第2批" :value="2" />
            <el-option label="第3批" :value="3" />
            <el-option label="第4批" :value="4" />
          </el-select>
        </el-form-item>
        <el-form-item label="高中">
          <el-select v-model="schoolFilter" clearable filterable placeholder="全部高中" style="width: 220px;">
            <el-option
              v-for="school in schoolOptions"
              :key="school"
              :label="school"
              :value="school"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="fetchStats" :loading="loading">查询</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-alert
      v-if="errorMsg"
      :title="errorMsg"
      type="error"
      show-icon
      style="margin-bottom: 16px;"
    />

    <el-card v-loading="loading">
      <template #header>
        <span>统计五字段（学校 × 批次）</span>
      </template>

      <el-table
        v-if="filteredRows.length > 0"
        :data="filteredRows"
        border
        style="width: 100%"
      >
        <el-table-column prop="schoolName" label="高中" min-width="220" />
        <el-table-column prop="batch" label="批次" width="80" />
        <el-table-column prop="planCount" label="计划数" width="90" />
        <el-table-column prop="initialQuota" label="初始名额" width="100" />
        <el-table-column prop="admittedCount" label="录取数" width="90" />
        <el-table-column label="完成率" width="110">
          <template #default="scope">
            {{ formatRate(scope.row.completionRate) }}
          </template>
        </el-table-column>
        <el-table-column label="录取最低分" width="120">
          <template #default="scope">
            <span :style="{ color: scope.row.minScore === '无' ? '#909399' : '#303133' }">
              {{ scope.row.minScore }}
            </span>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-else-if="!loading" description="暂无统计五字段数据" />
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import request from '@/api/request'

const runId = ref('999')
const loading = ref(false)
const errorMsg = ref('')
const rows = ref([])
const batchFilter = ref('')
const schoolFilter = ref('')

const schoolOptions = computed(() => {
  return [...new Set(rows.value.map(item => item.schoolName))]
})

const filteredRows = computed(() => {
  return rows.value.filter(item => {
    const batchOk = !batchFilter.value || item.batch === batchFilter.value
    const schoolOk = !schoolFilter.value || item.schoolName === schoolFilter.value
    return batchOk && schoolOk
  })
})

const formatRate = (rate) => {
  if (rate === null || rate === undefined) return '无'
  return `${(Number(rate) * 100).toFixed(1)}%`
}

const fetchStats = async () => {
  if (!runId.value) {
    errorMsg.value = '请输入运行ID'
    return
  }
  loading.value = true
  errorMsg.value = ''
  rows.value = []
  try {
    const res = await request.get(`/runs/${runId.value}/stats/schools`)
    rows.value = res.data || []
  } catch (e) {
    errorMsg.value = '加载统计五字段失败，请检查运行ID或后端接口'
  } finally {
    loading.value = false
  }
}

onMounted(fetchStats)
</script>

<style scoped>
.stats-five { padding: 4px; }
</style>
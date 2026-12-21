<template>
  <div class="stats-five">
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
            测试：999=SC-10，996=SC-11，998=空态，997=错误态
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
            <el-option v-for="s in schoolOptions" :key="s" :label="s" :value="s" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="fetchStats" :loading="loading">查询</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-alert v-if="errorMsg" :title="errorMsg" type="error" show-icon style="margin-bottom: 16px;" />

    <el-card v-loading="loading">
      <template #header>
        <span>统计五字段（计划级，PlanStatDTO）</span>
      </template>

      <el-table v-if="filteredRows.length > 0" :data="filteredRows" border style="width: 100%">
        <el-table-column prop="planId" label="计划号" width="90" />
        <el-table-column prop="schoolName" label="高中" min-width="180" />
        <el-table-column prop="batch" label="批次" width="70" />
        <el-table-column prop="admittedCount" label="录取数" width="80" />
        <el-table-column label="最低录取分" width="110">
          <template #default="scope">{{ display(scope.row.minScore) }}</template>
        </el-table-column>
        <el-table-column label="最低分同分序号" width="130">
          <template #default="scope">{{ display(scope.row.minScoreTieRank) }}</template>
        </el-table-column>
        <el-table-column label="末位志愿序号" width="120">
          <template #default="scope">{{ display(scope.row.lastAdmittedChoiceOrder) }}</template>
        </el-table-column>
        <el-table-column label="末位分数" width="100">
          <template #default="scope">{{ display(scope.row.lastAdmittedScore) }}</template>
        </el-table-column>
        <el-table-column label="末位同分序号" width="120">
          <template #default="scope">{{ display(scope.row.lastAdmittedTieRank) }}</template>
        </el-table-column>
      </el-table>

      <el-empty v-else-if="!loading" description="暂无统计五字段数据" />
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import request from '@/api/request'

const isMock = import.meta.env.VITE_USE_MOCK !== 'false'

const runId = ref(isMock ? '999' : '')
const loading = ref(false)
const errorMsg = ref('')
const rows = ref([])
const batchFilter = ref('')
const schoolFilter = ref('')

const display = (v) => {
  if (v === null || v === undefined || v === '' || v === '无') return '无'
  return v
}

const schoolOptions = computed(() =>
  [...new Set(rows.value.map(i => i.schoolName).filter(Boolean))]
)

const filteredRows = computed(() =>
  rows.value.filter(item => {
    const batchOk = !batchFilter.value || item.batch === batchFilter.value
    const schoolOk = !schoolFilter.value || item.schoolName === schoolFilter.value
    return batchOk && schoolOk
  })
)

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

const fetchStats = async () => {
  if (!runId.value) {
    errorMsg.value = '请输入运行ID'
    return
  }
  loading.value = true
  errorMsg.value = ''
  rows.value = []
  try {
    const planRes = await request.get(`/runs/${runId.value}/plans`)
    const plans = planRes.data || []
    const planIds = [...new Set(plans.map(p => p.planId).filter(v => v != null))]
    const statsList = await Promise.all(
      planIds.map(pid =>
        request.get(`/runs/${runId.value}/stats/plans/${pid}`)
          .then(r => r.data)
          .catch(() => null)
      )
    )
    rows.value = statsList.filter(Boolean)
  } catch (e) {
    errorMsg.value = '加载统计五字段失败，请检查运行ID或后端接口'
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  await initRunId()
  if (runId.value) {
    await fetchStats()
  }
})
</script>

<style scoped>
.stats-five { padding: 4px; }
</style>
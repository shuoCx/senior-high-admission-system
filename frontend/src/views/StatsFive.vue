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
        <el-form-item label="批次">
          <el-select
            v-model="batchFilter"
            clearable
            placeholder="全部批次"
            style="width: 140px;"
            @change="handleFilterChange"
          >
            <el-option label="第1批" :value="1" />
            <el-option label="第2批" :value="2" />
            <el-option label="第3批" :value="3" />
            <el-option label="第4批" :value="4" />
          </el-select>
        </el-form-item>
        <el-form-item label="高中">
          <el-select
            v-model="schoolFilter"
            clearable
            filterable
            placeholder="全部高中"
            style="width: 240px;"
            @change="handleFilterChange"
          >
            <el-option
              v-for="s in schoolOptions"
              :key="s.value"
              :label="s.label"
              :value="s.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button plain @click="resetFilters">重置条件</el-button>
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
        <span>统计五字段（计划级，PlanStatDTO）</span>
      </template>

      <el-table v-if="rows.length > 0" :data="rows" border style="width: 100%">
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

      <el-pagination
        v-if="total > 0"
        class="pager"
        background
        layout="total, sizes, prev, pager, next, jumper"
        :current-page="page"
        :page-size="size"
        :page-sizes="[10, 20, 50]"
        :total="total"
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </el-card>
  </div>
</template>

<script setup>
import { ref, watch } from 'vue'
import request from '@/api/request'

const isMock = import.meta.env.VITE_USE_MOCK !== 'false'

const props = defineProps({
  runId: { type: [Number, String], default: null },
  reloadKey: { type: Number, default: 0 }
})

const loading = ref(false)
const errorMsg = ref('')
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const batchFilter = ref(null)
const schoolFilter = ref(null)
const schoolOptions = ref([])

let loadSeq = 0

const display = (v) => {
  if (v === null || v === undefined || v === '' || v === '无') return '无'
  return v
}

// 限制并发，避免大数据下同时发起大量请求
const mapWithConcurrency = async (items, limit, fn) => {
  const results = new Array(items.length)
  let index = 0
  const workerCount = Math.min(limit, items.length)
  const workers = Array.from({ length: workerCount }, async () => {
    while (index < items.length) {
      const i = index++
      try {
        results[i] = await fn(items[i])
      } catch (e) {
        results[i] = null
      }
    }
  })
  await Promise.all(workers)
  return results
}

const loadSchoolOptions = async () => {
  if (isMock) return
  try {
    const res = await request.get('/data/schools-high', { params: { page: 1, size: 500 } })
    const list = res.data?.list || []
    schoolOptions.value = list.map(s => ({
      label: s.name ? `${s.name}（${s.schoolId}）` : s.schoolId,
      value: s.schoolId
    }))
  } catch (e) {
    // 下拉加载失败不影响主表
  }
}

const fetchMockStats = async (runId, seq) => {
  const planRes = await request.get(`/runs/${runId}/plans`)
  const plans = planRes.data || []
  const planIds = [...new Set(plans.map(p => p.planId).filter(v => v != null))]
  const statsList = await Promise.all(
    planIds.map(pid =>
      request.get(`/runs/${runId}/stats/plans/${pid}`)
        .then(r => r.data)
        .catch(() => null)
    )
  )
  if (seq !== loadSeq) return
  const all = statsList.filter(Boolean)
  // mock 模式没有 /data/schools-high mock，高中选项从数据里取
  if (schoolOptions.value.length === 0) {
    schoolOptions.value = [...new Set(all.map(i => i.schoolName).filter(Boolean))]
      .map(name => ({ label: name, value: name }))
  }
  const filtered = all.filter(item => {
    const batchOk = !batchFilter.value || item.batch === batchFilter.value
    const schoolOk = !schoolFilter.value || item.schoolName === schoolFilter.value
    return batchOk && schoolOk
  })
  rows.value = filtered
  total.value = filtered.length
}

const fetchStats = async () => {
  const runId = props.runId
  if (runId == null || runId === '') {
    loadSeq += 1
    rows.value = []
    total.value = 0
    errorMsg.value = ''
    loading.value = false
    return
  }

  const seq = ++loadSeq
  loading.value = true
  errorMsg.value = ''
  rows.value = []
  total.value = 0

  try {
    if (isMock) {
      await fetchMockStats(runId, seq)
      return
    }

    const params = { page: page.value, size: size.value }
    if (batchFilter.value) params.batch = batchFilter.value
    if (schoolFilter.value) params.highSchoolId = schoolFilter.value

    const planRes = await request.get('/data/plans', { params })
    if (seq !== loadSeq) return

    const plans = planRes.data?.list || []
    total.value = Number(planRes.data?.total ?? 0)
    const planIds = plans.map(p => p.planId).filter(v => v != null)

    const statsList = await mapWithConcurrency(planIds, 5, pid =>
      request.get(`/runs/${runId}/stats/plans/${pid}`).then(r => r.data)
    )
    if (seq !== loadSeq) return
    rows.value = statsList.filter(Boolean)
  } catch (e) {
    if (seq !== loadSeq) return
    errorMsg.value = '加载统计五字段失败，请稍后重试'
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

const handleFilterChange = () => {
  page.value = 1
  fetchStats()
}

const resetFilters = () => {
  batchFilter.value = null
  schoolFilter.value = null
  page.value = 1
  fetchStats()
}

const handlePageChange = (p) => {
  page.value = p
  fetchStats()
}

const handleSizeChange = (s) => {
  size.value = s
  page.value = 1
  fetchStats()
}

watch(
  () => [props.runId, props.reloadKey],
  async ([runId]) => {
    if (runId == null || runId === '') {
      loadSeq += 1
      rows.value = []
      total.value = 0
      errorMsg.value = ''
      loading.value = false
      return
    }
    page.value = 1
    if (!isMock) {
      await loadSchoolOptions()
    }
    await fetchStats()
  },
  { immediate: true }
)
</script>

<style scoped>
.stats-five { padding: 4px; }
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
</style>
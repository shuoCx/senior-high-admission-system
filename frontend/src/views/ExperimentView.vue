<template>
  <div class="experiment-view">
    <h2>对照实验（滑档分析）</h2>

    <el-alert
      title="本页对照的是两次运行的「结果快照」。快照在运行成功那一刻固化，重置演示数据不会删除它——所以 A 套与 B 套两次运行可以放在同一个库里对照。"
      type="info"
      show-icon
      :closable="false"
      style="margin-bottom: 16px;"
    />

    <el-card shadow="never" style="margin-bottom: 20px;">
      <div class="pick-row">
        <span class="pick-label">Run A（基准）</span>
        <el-select
          v-model="snapA"
          placeholder="选择基准快照"
          filterable
          style="width: 420px;"
          :loading="loadingSnapshots"
        >
          <el-option
            v-for="s in snapshots"
            :key="s.snapshotRunId"
            :value="s.snapshotRunId"
            :label="snapLabel(s)"
          />
        </el-select>

        <span class="pick-label">Run B（对比）</span>
        <el-select
          v-model="snapB"
          placeholder="选择对比快照"
          filterable
          style="width: 420px;"
          :loading="loadingSnapshots"
        >
          <el-option
            v-for="s in snapshots"
            :key="s.snapshotRunId"
            :value="s.snapshotRunId"
            :label="snapLabel(s)"
          />
        </el-select>

        <el-button type="primary" :loading="loading" @click="runCompare">对比</el-button>
        <el-button :loading="loadingSnapshots" @click="loadSnapshots">刷新快照</el-button>
      </div>
      <div class="pick-tip">
        还没有快照？在「数据管理」页用「一键导入演示数据」选 A 套并勾选「导入后立即跑一次投档」，
        再选 B 套同样跑一次，回到本页即可对照。
      </div>
    </el-card>

    <el-empty
      v-if="!compareData && !loading"
      description="请选择两个运行快照后点击「对比」"
    />

    <template v-if="compareData">
      <el-row :gutter="20" style="margin-bottom: 20px;">
        <el-col :span="12">
          <el-card shadow="hover" :header="`Run A（基准）${labelOf(compareData.runA)}`">
            <p>快照 #{{ compareData.runA.snapshotRunId }} · 当时运行 {{ compareData.runA.runNo }}</p>
            <p>
              参数：G1 = {{ paramOf(compareData.runA, 'g1') }}，Δ = {{ paramOf(compareData.runA, 'delta') }}，
              L = {{ paramOf(compareData.runA, 'l') }}
            </p>
          </el-card>
        </el-col>
        <el-col :span="12">
          <el-card shadow="hover" :header="`Run B（对比）${labelOf(compareData.runB)}`">
            <p>快照 #{{ compareData.runB.snapshotRunId }} · 当时运行 {{ compareData.runB.runNo }}</p>
            <p>
              参数：G1 = {{ paramOf(compareData.runB, 'g1') }}，Δ = {{ paramOf(compareData.runB, 'delta') }}，
              L = {{ paramOf(compareData.runB, 'l') }}
            </p>
          </el-card>
        </el-col>
      </el-row>

      <el-alert
        :title="`共有 ${compareData.diffStudents.length} 名考生录取结果发生变化，${compareData.unchangedCount} 名未发生变化。`"
        :type="compareData.diffStudents.length ? 'warning' : 'success'"
        style="margin-bottom: 20px;"
        show-icon
      />

      <h3>结果发生变化考生清单</h3>
      <el-table
        :data="compareData.diffStudents"
        border
        style="width: 100%; margin-bottom: 30px;"
        empty-text="两次运行的录取结果完全一致，没有差异考生"
      >
        <el-table-column prop="studentId" label="考生号" width="90" />
        <el-table-column prop="name" label="姓名" width="100" />
        <el-table-column prop="score" label="总分" width="80" />
        <el-table-column prop="tieRank" label="同分序号" width="90" />
        <el-table-column label="Run A 结果" min-width="220">
          <template #default="scope">{{ renderAdmission(scope.row.runA) }}</template>
        </el-table-column>
        <el-table-column label="Run B 结果" min-width="220">
          <template #default="scope">{{ renderAdmission(scope.row.runB) }}</template>
        </el-table-column>
        <el-table-column label="变化说明" min-width="260">
          <template #default="scope">
            <span style="color: #e6a23c;">{{ scope.row.changeNote }}</span>
          </template>
        </el-table-column>
      </el-table>

      <h3>招生计划名额差异</h3>
      <el-table :data="compareData.planDiff" border style="width: 100%" empty-text="各计划的名额占用没有差异">
        <el-table-column prop="planId" label="计划ID" width="90" />
        <el-table-column prop="schoolName" label="高中" min-width="200" />
        <el-table-column prop="batch" label="批次" width="80" />
        <el-table-column label="Run A（已录 / 剩余）" width="180">
          <template #default="scope">
            {{ scope.row.runAAdmittedCount }} / {{ scope.row.runARemaining }}
          </template>
        </el-table-column>
        <el-table-column label="Run B（已录 / 剩余）" width="180">
          <template #default="scope">
            {{ scope.row.runBAdmittedCount }} / {{ scope.row.runBRemaining }}
          </template>
        </el-table-column>
      </el-table>
    </template>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/api/request'

const snapshots = ref([])
const snapA = ref(null)
const snapB = ref(null)
const compareData = ref(null)
const loading = ref(false)
const loadingSnapshots = ref(false)

// 拉取运行快照清单；默认把最近两次选成 A（旧的）/ B（新的）
const loadSnapshots = async () => {
  loadingSnapshots.value = true
  try {
    const res = await request.get('/demo/run-snapshots')
    snapshots.value = res.data || []
    if (snapshots.value.length >= 2) {
      snapA.value = snapshots.value[1].snapshotRunId
      snapB.value = snapshots.value[0].snapshotRunId
      await runCompare()
    } else if (snapshots.value.length === 1) {
      snapA.value = snapshots.value[0].snapshotRunId
      compareData.value = null
    } else {
      snapA.value = null
      snapB.value = null
      compareData.value = null
    }
  } finally {
    loadingSnapshots.value = false
  }
}

const runCompare = async () => {
  if (!snapA.value || !snapB.value) {
    ElMessage.warning('请先选择两个运行快照')
    return
  }
  loading.value = true
  try {
    const res = await request.get('/demo/compare-snapshots', {
      params: { snapshotA: snapA.value, snapshotB: snapB.value }
    })
    compareData.value = res.data
  } finally {
    loading.value = false
  }
}

// 下拉里的一行：快照编号 + 数据版本标签 + 当时的运行 + 录取人数 + 时间
const snapLabel = (s) => {
  const label = s.dataLabel || '手动运行'
  const total = (s.admittedCount || 0) + (s.unadmittedCount || 0)
  const time = s.capturedAt ? String(s.capturedAt).replace('T', ' ').slice(0, 19) : ''
  return `快照 #${s.snapshotRunId} · ${label} · ${s.runNo || '-'} · 录取 ${s.admittedCount || 0}/${total} · ${time}`
}

const labelOf = (run) => (run && run.dataLabel ? ` · ${run.dataLabel}` : '')

const paramOf = (run, key) => {
  if (!run || !run.params || run.params[key] === null || run.params[key] === undefined) {
    return '-'
  }
  return run.params[key]
}

// 单侧录取结果的可读文案
const renderAdmission = (adm) => {
  if (!adm) {
    return '-'
  }
  if (adm.admitted) {
    return `「${adm.schoolName}」第 ${adm.batch} 批（志愿 ${adm.choiceOrder}）`
  }
  return adm.unadmittedReason ? `未录取（${adm.unadmittedReason}）` : '未录取'
}

onMounted(loadSnapshots)
</script>

<style scoped>
.experiment-view { padding: 20px; }
.pick-row { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
.pick-label { font-weight: 600; color: #303133; }
.pick-tip { margin-top: 10px; color: #909399; font-size: 13px; line-height: 1.6; }
</style>

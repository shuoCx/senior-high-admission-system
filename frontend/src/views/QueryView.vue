<template>
  <div class="query-view">
    <div class="query-header">
      <div>
        <h2>查询统计</h2>
        <p class="query-hint">
          {{ latestRunId != null ? '当前显示：最近一次完成的投档' : '暂无已完成的投档结果' }}
        </p>
      </div>
      <el-button type="primary" :loading="loading" @click="handleRefresh">刷新</el-button>
    </div>

    <el-alert
      v-if="errorMsg"
      :title="errorMsg"
      type="error"
      show-icon
      :closable="false"
      style="margin-bottom: 16px;"
    />

    <el-skeleton v-if="!pageReady" :rows="5" animated />

    <template v-else>
      <el-alert
        v-if="latestRunId == null && !errorMsg"
        title="暂无已完成的投档结果，请先到「投档执行」发起投档。"
        type="info"
        show-icon
        :closable="false"
        style="margin-bottom: 16px;"
      />

      <el-tabs
        v-model="activeTab"
        type="border-card"
        lazy
        v-loading="loading"
        @tab-change="handleTabChange"
      >
      <el-tab-pane label="统计五字段" name="stats">
        <StatsFive :run-id="latestRunId" :reload-key="reloadKey" />
      </el-tab-pane>
      <el-tab-pane label="考生查询" name="candidate" lazy>
        <CandidateQuery :run-id="latestRunId" :reload-key="reloadKey" />
      </el-tab-pane>
      <el-tab-pane label="分数分布" name="score" lazy>
        <ScoreDist :run-id="latestRunId" :reload-key="reloadKey" />
      </el-tab-pane>
      </el-tabs>
    </template>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import StatsFive from './StatsFive.vue'
import CandidateQuery from './CandidateQuery.vue'
import ScoreDist from './ScoreDist.vue'
import { useLatestRun } from '@/composables/useLatestRun'

const activeTab = ref('stats')
const pageReady = ref(false)
const { latestRunId, reloadKey, loading, errorMsg, refreshLatestRun } = useLatestRun()

const handleRefresh = async () => {
  await refreshLatestRun()
}

// 切页签时也重新解析一次最新已完成运行，避免停留在旧结果
const handleTabChange = () => {
  refreshLatestRun()
}

onMounted(async () => {
  await refreshLatestRun()
  pageReady.value = true
})
</script>

<style scoped>
.query-view { padding: 20px; }
.query-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 16px;
}
.query-header h2 { margin: 0 0 6px; }
.query-hint { margin: 0; color: #909399; font-size: 13px; }
</style>

<template>
  <div class="query-view">
    <h2>查询统计</h2>
    <el-tabs v-model="activeTab" type="border-card" lazy>
      <el-tab-pane label="统计五字段" name="stats">
        <StatsFive />
      </el-tab-pane>
      <el-tab-pane label="考生查询" name="candidate" lazy>
        <CandidateQuery />
      </el-tab-pane>
      <el-tab-pane label="分数分布" name="score" lazy>
        <ScoreDist />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import StatsFive from './StatsFive.vue'
import CandidateQuery from './CandidateQuery.vue'
import ScoreDist from './ScoreDist.vue'

const activeTab = ref('stats')
</script>

<style scoped>
.query-view { padding: 20px; }
</style>
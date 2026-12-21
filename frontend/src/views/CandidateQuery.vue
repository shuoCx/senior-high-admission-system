<template>
  <div class="candidate-query">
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
        </el-form-item>
        <el-form-item label="考生号">
          <el-input
            v-model="studentId"
            style="width: 160px;"
            placeholder="如 18 或 20"
            clearable
            @keyup.enter="handleSearch"
          />
          <span v-if="isMock" style="margin-left: 8px; color: #909399; font-size: 12px;">
            秦朗=18，高博文=20
          </span>
          <span v-else style="margin-left: 8px; color: #909399; font-size: 12px;">
            请输入数据库中的数字考生号
          </span>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch" :loading="loading">查询</el-button>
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

    <el-card v-if="result" v-loading="loading">
      <template #header>
        <div class="card-header">
          <span>考生信息：{{ result.name }}（{{ result.studentId }}）</span>
          <el-tag :type="result.admitted ? 'success' : 'danger'" size="large">
            {{ result.admitted ? '已录取' : '未录取' }}
          </el-tag>
        </div>
      </template>

      <el-descriptions title="基本信息" :column="3" border>
        <el-descriptions-item label="毕业初中">{{ result.juniorName || '无' }}</el-descriptions-item>
        <el-descriptions-item label="中考总分">{{ result.score }}</el-descriptions-item>
        <el-descriptions-item label="同分序号">{{ result.tieRank }}</el-descriptions-item>

        <template v-if="result.admitted && result.admission">
          <el-descriptions-item label="录取学校">{{ result.admission.schoolName }}</el-descriptions-item>
          <el-descriptions-item label="录取批次">第 {{ result.admission.batch }} 批</el-descriptions-item>
          <el-descriptions-item label="志愿序号">第 {{ result.admission.choiceOrder }} 志愿</el-descriptions-item>
          <el-descriptions-item label="投档序号">{{ result.admission.admitSeq }}</el-descriptions-item>
        </template>
        <template v-else>
          <el-descriptions-item label="落选原因" :span="3">
            <span style="color: #f56c6c;">{{ result.unadmittedReason || '无' }}</span>
          </el-descriptions-item>
        </template>
      </el-descriptions>

      <h3 style="margin-top: 24px;">逐轮投档记录（落选解释链）</h3>
      <el-table
        :data="result.trace || []"
        border
        style="width: 100%"
        size="small"
        empty-text="暂无逐轮投档日志"
      >
        <el-table-column prop="batch" label="批次" width="70" />
        <el-table-column prop="gradLevel" label="梯度" width="70" />
        <el-table-column prop="choiceRound" label="志愿轮次" width="90" />
        <el-table-column prop="targetSchool" label="目标高中" min-width="180" />
        <el-table-column label="动作" width="90">
          <template #default="scope">
            <el-tag :type="scope.row.actionText === '录取' ? 'success' : 'info'">
              {{ scope.row.actionText }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="reason" label="跳过原因" width="120" />
        <el-table-column prop="balanceAfter" label="当时余额" width="100" />
        <el-table-column prop="lastAdmittedInfo" label="末位考生信息" min-width="160" />
      </el-table>
    </el-card>

    <el-empty v-else-if="!loading" description="请输入考生号查询" />
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import request from '@/api/request'
import { ElMessage } from 'element-plus'

const isMock = import.meta.env.VITE_USE_MOCK !== 'false'

const runId = ref(isMock ? '999' : '')
const studentId = ref('')
const loading = ref(false)
const result = ref(null)
const errorMsg = ref('')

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

const handleSearch = async () => {
  if (!runId.value) {
    ElMessage.warning('请输入运行ID')
    return
  }
  if (!studentId.value || !/^\d+$/.test(String(studentId.value).trim())) {
    ElMessage.warning('请输入数字考生号，例如 18 或 20')
    return
  }

  loading.value = true
  errorMsg.value = ''
  result.value = null
  try {
    const res = await request.get(`/runs/${runId.value}/students/${Number(studentId.value)}`)
    if (!res.data) {
      errorMsg.value = '未查询到该考生数据（考生不存在）'
    } else {
      result.value = res.data
    }
  } catch (e) {
    errorMsg.value = '查询考生失败，请检查考生号或后端接口'
  } finally {
    loading.value = false
  }
}

onMounted(initRunId)
</script>

<style scoped>
.candidate-query { padding: 4px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
</style>
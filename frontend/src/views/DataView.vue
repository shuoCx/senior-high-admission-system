<template>
  <div class="data-view">
    <h2>数据管理</h2>
    <el-alert
  v-if="isMock"
  title="界面示意（mock），非 E 封版 SC 验收证据；最终以真实 run 环境截图为准"
  type="warning"
  show-icon
  :closable="false"
  style="margin-bottom: 16px;"
/>
    <el-tabs v-model="activeTab" type="border-card">
      
      <!-- 1. 学生管理 -->
      <el-tab-pane label="学生管理" name="students">
        <el-table :data="data.students" border style="width: 100%">
          <el-table-column prop="studentId" label="考生号" width="100" />
          <el-table-column prop="name" label="姓名" width="100" />
          <el-table-column prop="juniorName" label="毕业初中" width="150" />
          <el-table-column prop="totalScore" label="总分" width="100" />
          <el-table-column prop="tieRank" label="同分序号" width="100" />
        </el-table>
      </el-tab-pane>

      <!-- 2. 高中管理 -->
      <el-tab-pane label="高中管理" name="highSchools">
        <el-table :data="data.highSchools" border style="width: 100%">
          <el-table-column prop="schoolId" label="高中编号" width="120" />
          <el-table-column prop="name" label="校名" width="150" />
          <el-table-column prop="gradeType" label="级别 (1示范2非)" width="120" />
          <el-table-column prop="recruitBatch" label="统招批次" width="100" />
        </el-table>
      </el-tab-pane>

      <!-- 3. 初中管理 -->
      <el-tab-pane label="初中管理" name="juniorSchools">
        <el-table :data="data.juniorSchools" border style="width: 100%">
          <el-table-column prop="schoolId" label="初中编号" width="120" />
          <el-table-column prop="name" label="校名" />
        </el-table>
      </el-tab-pane>

      <!-- 4. 招生计划 -->
      <el-tab-pane label="招生计划" name="plans">
        <el-table :data="data.plans" border style="width: 100%">
          <el-table-column prop="planId" label="计划编号" width="100" />
          <el-table-column prop="highSchoolId" label="高中编号" width="120" />
          <el-table-column prop="batch" label="批次" width="80" />
          <el-table-column prop="category" label="类别 (1自2名3统)" width="150" />
          <el-table-column prop="initialQuota" label="初始名额" width="100" />
        </el-table>
      </el-tab-pane>

      <!-- 5. 资格管理 -->
      <el-tab-pane label="资格管理" name="qualifications">
        <el-table :data="data.qualifications" border style="width: 100%">
          <el-table-column prop="studentId" label="考生号" width="100" />
          <el-table-column prop="highSchoolId" label="高中编号" width="120" />
          <el-table-column prop="qualified" label="是否合格" width="100" />
          <el-table-column prop="examRank" label="考核排名" width="100" />
        </el-table>
      </el-tab-pane>

      <!-- 6. 志愿管理 -->
      <el-tab-pane label="志愿管理" name="choices">
        <el-table :data="data.choices" border style="width: 100%">
          <el-table-column prop="studentId" label="考生号" width="100" />
          <el-table-column prop="batch" label="批次" width="80" />
          <el-table-column prop="choiceOrder" label="志愿序号" width="100" />
          <el-table-column prop="targetSchoolId" label="志愿目标" width="120" />
        </el-table>
      </el-tab-pane>

    </el-tabs>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { mockData } from '@/mock/index.js'

const activeTab = ref('students')
const data = ref(mockData) // 直接赋值给响应式变量
const isMock = import.meta.env.VITE_USE_MOCK !== 'false'
</script>

<style scoped>
.data-view {
  padding: 20px;
}
</style>
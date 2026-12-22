<template>
  <div class="data-view">
    <div class="page-head">
      <h2 class="page-title">数据管理</h2>
      <div class="head-actions">
        <el-button type="warning" plain :loading="suiteImporting" @click="openSuite">
          一键导入演示数据
        </el-button>
        <el-button type="danger" :loading="resetting" @click="handleReset">重置演示数据</el-button>
      </div>
    </div>

    <!-- 六类数据总条数概览 -->
    <el-row :gutter="12" class="overview">
      <el-col v-for="item in overview" :key="item.key" :xs="12" :sm="8" :md="4">
        <el-card shadow="hover" class="stat-card">
          <div class="stat-label">{{ item.label }}</div>
          <div class="stat-value">{{ item.total === null ? '—' : item.total }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-alert
      v-if="pageError"
      class="mb16"
      :title="pageError"
      type="error"
      show-icon
      :closable="false"
    />

    <!-- 重置演示数据结果 -->
    <el-card v-if="resetResult" class="mb16">
      <template #header>
        <div class="card-head">
          <span>
            重置结果：数据库 {{ resetResult.dbName || '—' }}，共清空
            {{ resetResult.totalDeleted }} 条记录（{{ resetResult.tableCount }} 张表）
          </span>
          <el-button link type="primary" @click="resetResult = null">关闭</el-button>
        </div>
      </template>
      <el-table :data="resetRows" border size="small" max-height="320">
        <el-table-column prop="table" label="表名" min-width="200" />
        <el-table-column prop="count" label="删除行数" width="120" align="center" />
      </el-table>
    </el-card>

    <!-- 一键导入演示数据结果 -->
    <el-card v-if="suiteResult" class="mb16">
      <template #header>
        <div class="card-head">
          <span>一键导入（{{ suiteResult.set }} 套）：{{ suiteResult.message || '已完成' }}</span>
          <el-button link type="primary" @click="suiteResult = null">关闭</el-button>
        </div>
      </template>
      <el-table :data="suiteResult.files" border size="small" max-height="360">
        <el-table-column prop="order" label="顺序" width="70" align="center" />
        <el-table-column prop="label" label="数据" width="110" />
        <el-table-column prop="fileName" label="文件" min-width="190" />
        <el-table-column prop="successCount" label="成功行数" width="90" align="center" />
        <el-table-column prop="errorCount" label="错误数" width="80" align="center" />
        <el-table-column label="结果" min-width="260">
          <template #default="scope">
            <el-tag :type="scope.row.ok ? 'success' : 'danger'" size="small">
              {{ scope.row.ok ? '成功' : '失败' }}
            </el-tag>
            <span class="ml8">{{ scope.row.message }}</span>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="suiteHints.length" class="hint-box mt8">
        <div class="hint-title">提示</div>
        <ul>
          <li v-for="h in suiteHints" :key="h">{{ h }}</li>
        </ul>
      </div>

      <el-table
        v-if="suiteErrorRows.length"
        :data="suiteErrorRows"
        border
        size="small"
        class="mt8"
        max-height="260"
      >
        <el-table-column prop="fileName" label="文件" width="160" />
        <el-table-column prop="row" label="行号" width="80" align="center" />
        <el-table-column prop="field" label="字段" width="140" />
        <el-table-column prop="message" label="原因" min-width="240" />
        <el-table-column prop="code" label="业务码" width="100" align="center" />
      </el-table>

      <el-alert
        v-if="suiteResult.run"
        class="mt8"
        type="success"
        show-icon
        :closable="false"
        :title="`运行 ${suiteResult.run.runNo}（runId=${suiteResult.run.runId}）：录取 ${suiteResult.run.admittedCount} 人 / 未录取 ${suiteResult.run.unadmittedCount} 人`"
      />
    </el-card>

    <el-tabs v-model="activeTab" type="border-card" @tab-change="handleTabChange">
      <el-tab-pane v-for="tab in tabs" :key="tab.key" :label="tab.label" :name="tab.key">
        <div class="toolbar">
          <template v-for="f in tab.filters" :key="f.prop">
            <el-input
              v-if="f.type === 'text'"
              v-model="state[tab.key].filter[f.prop]"
              :placeholder="f.placeholder"
              clearable
              style="width: 160px;"
              @keyup.enter="applyFilter(tab)"
              @clear="applyFilter(tab)"
            />
            <el-input-number
              v-else-if="f.type === 'number'"
              v-model="state[tab.key].filter[f.prop]"
              :placeholder="f.placeholder"
              :min="f.min"
              :max="f.max"
              :controls="false"
              style="width: 130px;"
            />
            <el-select
              v-else-if="f.type === 'select'"
              v-model="state[tab.key].filter[f.prop]"
              :placeholder="f.placeholder"
              clearable
              style="width: 140px;"
            >
              <el-option v-for="o in f.options" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </template>
          <el-button type="primary" plain @click="applyFilter(tab)">查询</el-button>
          <el-button plain @click="resetFilter(tab)">重置条件</el-button>
          <el-button :loading="state[tab.key].loading" @click="reload(tab)">刷新</el-button>
          <el-button type="success" :loading="state[tab.key].importing" @click="pickFile(tab)">
            导入 Excel
          </el-button>
          <input
            :id="fileInputId(tab)"
            type="file"
            accept=".xlsx"
            class="hidden-file"
            @change="onFileChange(tab, $event)"
          />
        </div>

        <el-alert
          v-if="state[tab.key].error"
          class="mb16"
          :title="state[tab.key].error"
          type="error"
          show-icon
          :closable="false"
        />

        <!-- 导入结果 -->
        <div v-if="state[tab.key].importResult" class="import-result">
          <el-alert
            :type="state[tab.key].importResult.errorCount > 0 ? 'warning' : 'success'"
            show-icon
            :closable="false"
            :title="`导入完成：成功 ${state[tab.key].importResult.successCount} 条，错误 ${state[tab.key].importResult.errorCount} 条`"
          />
          <el-table
            v-if="state[tab.key].importResult.errors.length > 0"
            :data="state[tab.key].importResult.errors"
            border
            size="small"
            class="mt8"
            max-height="260"
          >
            <el-table-column prop="row" label="行号" width="80" align="center" />
            <el-table-column prop="field" label="字段" width="140" />
            <el-table-column prop="message" label="原因" min-width="240" />
            <el-table-column prop="code" label="业务码" width="100" align="center" />
          </el-table>
          <div v-if="importHints(state[tab.key].importResult.errors).length" class="hint-box mt8">
            <div class="hint-title">提示</div>
            <ul>
              <li v-for="h in importHints(state[tab.key].importResult.errors)" :key="h">{{ h }}</li>
            </ul>
          </div>
        </div>

        <el-table
          v-loading="state[tab.key].loading"
          :data="state[tab.key].rows"
          border
          style="width: 100%;"
          empty-text="暂无数据"
        >
          <el-table-column
            v-for="col in tab.columns"
            :key="col.prop"
            :prop="col.prop"
            :label="col.label"
            :width="col.width"
            :min-width="col.minWidth"
            :align="col.align || 'center'"
          >
            <template #default="scope">
              <el-input-number
                v-if="col.edit === 'score'"
                v-model="scope.row.totalScore"
                :min="0"
                :max="750"
                size="small"
                controls-position="right"
                style="width: 110px;"
              />
              <el-input-number
                v-else-if="col.edit === 'rank'"
                v-model="scope.row.tieRank"
                :min="1"
                size="small"
                controls-position="right"
                style="width: 100px;"
              />
              <el-select
                v-else-if="col.edit === 'school'"
                v-model="scope.row.targetSchoolId"
                filterable
                size="small"
                style="width: 220px;"
              >
                <el-option v-for="o in highSchoolOptions" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
              <span v-else>{{ formatCell(col, scope.row[col.prop]) }}</span>
            </template>
          </el-table-column>

          <el-table-column v-if="tab.editable" label="操作" width="140" align="center" fixed="right">
            <template #default="scope">
              <el-button
                link
                type="primary"
                :disabled="!isDirty(tab, scope.row)"
                :loading="state[tab.key].saving"
                @click="saveRow(tab, scope.row)"
              >
                保存
              </el-button>
              <el-button link @click="revertRow(tab, scope.row)">撤销</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-pagination
          class="pager"
          :current-page="state[tab.key].page"
          :page-size="state[tab.key].size"
          :page-sizes="[10, 20, 50, 100]"
          :total="state[tab.key].total"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="p => changePage(tab, p)"
          @size-change="s => changeSize(tab, s)"
        />
      </el-tab-pane>
    </el-tabs>

    <!-- 一键导入演示数据对话框 -->
    <el-dialog v-model="suiteDialog.visible" title="一键导入演示数据" width="660px">
      <el-form label-width="110px">
        <el-form-item label="数据包套件">
          <el-radio-group v-model="suiteDialog.set">
            <el-radio-button value="A">A 套（基线）</el-radio-button>
            <el-radio-button value="B">B 套（对照）</el-radio-button>
          </el-radio-group>
          <span class="ml8 hint-text">{{ suiteInfo?.dir || '未找到 docs/demo-data 目录' }}</span>
        </el-form-item>
        <el-form-item label="导入前重置">
          <el-switch v-model="suiteDialog.reset" />
          <span class="ml8 hint-text">清空 13 张表并把自增归 1（推荐）</span>
        </el-form-item>
        <el-form-item label="导入后跑一次">
          <el-switch v-model="suiteDialog.run" />
          <span class="ml8 hint-text">按梯度参数跑一次投档</span>
        </el-form-item>
        <el-form-item v-if="suiteDialog.run" label="梯度参数">
          <el-input-number v-model="suiteDialog.g1" :min="0" :max="750" />
          <span class="hint-text">G1</span>
          <el-input-number v-model="suiteDialog.delta" :min="1" :max="750" />
          <span class="hint-text">Δ</span>
          <el-input-number v-model="suiteDialog.l" :min="0" :max="750" />
          <span class="hint-text">L</span>
        </el-form-item>
        <el-alert
          type="info"
          show-icon
          :closable="false"
          title="导入顺序固定：初中学校 → 高中学校 → 考生 → 资格 → 招生计划 01~08 → 志愿（共 13 个文件）"
        />
      </el-form>
      <template #footer>
        <el-button @click="suiteDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="suiteImporting" @click="runSuiteImport">开始导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'

/* ------------------------------------------------------------------ *
 * 常量：枚举文案与筛选项
 * ------------------------------------------------------------------ */
const ENUM_TEXT = {
  gradeType: { 1: '示范性高中', 2: '非示范性高中' },
  recruitBatch: { 3: '第3批（统招）', 4: '第4批（统招）' },
  category: { 1: '自主招生', 2: '名额分配', 3: '统招' },
  batch: { 1: '第1批', 2: '第2批', 3: '第3批', 4: '第4批' }
}

const GRADE_OPTIONS = [
  { label: '示范性高中', value: 1 },
  { label: '非示范性高中', value: 2 }
]
const RECRUIT_BATCH_OPTIONS = [
  { label: '第3批', value: 3 },
  { label: '第4批', value: 4 }
]
const BATCH_OPTIONS = [1, 2, 3, 4].map(v => ({ label: `第${v}批`, value: v }))
const CATEGORY_OPTIONS = [
  { label: '自主招生', value: 1 },
  { label: '名额分配', value: 2 },
  { label: '统招', value: 3 }
]

/* ------------------------------------------------------------------ *
 * 导入错误 → 中文提示映射
 * 后端错误信息是给「契约/日志」看的，这里翻译成「下一步该怎么办」。
 * ------------------------------------------------------------------ */
const IMPORT_HINT_RULES = [
  {
    re: /初中不存在/,
    text: '请先导入「初中学校」数据（docs/demo-data/A/junior-schools.xlsx），考生/志愿的 junior_id 必须查得到'
  },
  {
    re: /高中不存在/,
    text: '请先导入「高中学校」数据（docs/demo-data/A/high-schools.xlsx）'
  },
  {
    re: /考生不存在/,
    text: '请先导入「考生」数据（docs/demo-data/A/students.xlsx）'
  },
  {
    re: /快照|锁定|只读/,
    text: '数据已被上一次运行的快照锁定，先点「重置演示数据」再导'
  },
  {
    re: /约束冲突/,
    text: '与库中已有记录冲突（可能已经导入过），先点「重置演示数据」再导'
  },
  {
    re: /超出取值范围|必须为整数|非法分数/,
    text: '分数必须是 0~750 之间的整数'
  },
  {
    re: /考生编号必须为正整数/,
    text: '考生编号必须是纯数字（文本编号如 S01 无法导入）'
  },
  {
    re: /文件内考生编号重复/,
    text: '同一个文件里考生编号不能重复'
  },
  {
    re: /同分序号/,
    text: '同分考生的同分序号必须互不相同'
  },
  {
    re: /批次与计划类别不匹配/,
    text: '批次与计划类别要匹配：第 1/2 批=自主招生(1)/名额分配(2)，第 3/4 批=统招(3)'
  },
  {
    re: /quota 工作表仅支持/,
    text: '带名额（quota）的计划必须单独一个文件，且第 1 个 sheet 只放这一条计划'
  },
  {
    re: /名额分配初中重复/,
    text: '同一个名额配置里初中不能重复'
  },
  {
    re: /必填列不能为空/,
    text: '除招生计划里的 control_line 外，所有列都不能为空'
  }
]

const importHints = (errors) => {
  const list = Array.isArray(errors) ? errors : []
  const out = []
  IMPORT_HINT_RULES.forEach(rule => {
    const hit = list.some(e => rule.re.test(String(e?.message || '')))
    if (hit && !out.includes(rule.text)) out.push(rule.text)
  })
  return out
}

/* ------------------------------------------------------------------ *
 * 六个 tab 的配置：列、筛选项、编辑字段、提交体
 * 列名以 backend dto 包中的 DTO 为准（已与真实接口返回核对）
 * ------------------------------------------------------------------ */
const tabs = [
  {
    key: 'students',
    label: '考生管理',
    entity: 'students',
    url: '/data/students',
    editable: true,
    editableFields: ['totalScore', 'tieRank'],
    columns: [
      { prop: 'studentId', label: '考生号', width: 90 },
      { prop: 'name', label: '姓名', width: 110 },
      { prop: 'juniorName', label: '毕业初中', minWidth: 190, align: 'left' },
      { prop: 'totalScore', label: '总分', width: 130, edit: 'score' },
      { prop: 'tieRank', label: '同分序号', width: 120, edit: 'rank' }
    ],
    filters: [
      { prop: 'keyword', type: 'text', placeholder: '姓名关键字' },
      { prop: 'juniorId', type: 'text', placeholder: '初中编号' },
      { prop: 'minScore', type: 'number', placeholder: '最低分', min: 0, max: 750 },
      { prop: 'maxScore', type: 'number', placeholder: '最高分', min: 0, max: 750 }
    ],
    buildPayload: row => ({
      studentId: row.studentId,
      name: row.name,
      juniorId: row.juniorId,
      totalScore: Number(row.totalScore),
      tieRank: Number(row.tieRank)
    })
  },
  {
    key: 'highSchools',
    label: '高中管理',
    entity: 'schools-high',
    url: '/data/schools-high',
    columns: [
      { prop: 'schoolId', label: '高中编号', width: 110 },
      { prop: 'name', label: '校名', minWidth: 200, align: 'left' },
      { prop: 'gradeType', label: '级别', width: 130 },
      { prop: 'recruitBatch', label: '统招批次', width: 130 }
    ],
    filters: [
      { prop: 'keyword', type: 'text', placeholder: '校名关键字' },
      { prop: 'gradeType', type: 'select', placeholder: '级别', options: GRADE_OPTIONS },
      { prop: 'recruitBatch', type: 'select', placeholder: '统招批次', options: RECRUIT_BATCH_OPTIONS }
    ]
  },
  {
    key: 'juniorSchools',
    label: '初中管理',
    entity: 'schools-junior',
    url: '/data/schools-junior',
    columns: [
      { prop: 'schoolId', label: '初中编号', width: 110 },
      { prop: 'name', label: '校名', minWidth: 200, align: 'left' }
    ],
    filters: [{ prop: 'keyword', type: 'text', placeholder: '校名关键字' }]
  },
  {
    key: 'plans',
    label: '招生计划',
    entity: 'plans',
    url: '/data/plans',
    columns: [
      { prop: 'planId', label: '计划号', width: 90 },
      { prop: 'highSchoolId', label: '高中编号', width: 110 },
      { prop: 'batch', label: '批次', width: 100 },
      { prop: 'category', label: '类别', width: 110 },
      { prop: 'initialQuota', label: '初始名额', width: 100 },
      { prop: 'controlLine', label: '控制线', width: 100 }
    ],
    filters: [
      { prop: 'keyword', type: 'text', placeholder: '高中名称关键字' },
      { prop: 'highSchoolId', type: 'text', placeholder: '高中编号' },
      { prop: 'batch', type: 'select', placeholder: '批次', options: BATCH_OPTIONS },
      { prop: 'category', type: 'select', placeholder: '类别', options: CATEGORY_OPTIONS }
    ]
  },
  {
    key: 'qualifications',
    label: '资格管理',
    entity: 'qualifications',
    url: '/data/qualifications',
    columns: [
      { prop: 'studentId', label: '考生号', width: 90 },
      { prop: 'highSchoolId', label: '高中编号', width: 110 },
      { prop: 'qualified', label: '是否合格', width: 110 },
      { prop: 'examRank', label: '考核排名', width: 100 }
    ],
    filters: [
      { prop: 'keyword', type: 'text', placeholder: '高中名称关键字' },
      { prop: 'studentId', type: 'number', placeholder: '考生号', min: 1 },
      { prop: 'highSchoolId', type: 'text', placeholder: '高中编号' }
    ]
  },
  {
    key: 'choices',
    label: '志愿管理',
    entity: 'choices',
    url: '/data/choices',
    editable: true,
    editableFields: ['targetSchoolId'],
    columns: [
      { prop: 'studentId', label: '考生号', width: 90 },
      { prop: 'batch', label: '批次', width: 100 },
      { prop: 'choiceOrder', label: '志愿序号', width: 100 },
      { prop: 'targetSchoolId', label: '目标高中', minWidth: 230, align: 'left', edit: 'school' }
    ],
    filters: [
      { prop: 'keyword', type: 'text', placeholder: '高中名称关键字' },
      { prop: 'studentId', type: 'number', placeholder: '考生号', min: 1 },
      { prop: 'batch', type: 'select', placeholder: '批次', options: BATCH_OPTIONS },
      { prop: 'targetSchoolId', type: 'text', placeholder: '目标高中编号' }
    ],
    buildPayload: row => ({
      id: row.id,
      year: row.year,
      studentId: row.studentId,
      batch: Number(row.batch),
      choiceOrder: Number(row.choiceOrder),
      targetSchoolId: row.targetSchoolId
    })
  }
]

/* ------------------------------------------------------------------ *
 * 状态
 * ------------------------------------------------------------------ */
const activeTab = ref('students')
const pageError = ref('')
const resetting = ref(false)
const resetResult = ref(null)
const suiteImporting = ref(false)
const suiteInfo = ref(null)
const suiteResult = ref(null)
const suiteDialog = reactive({
  visible: false,
  set: 'A',
  reset: true,
  run: false,
  g1: 712,
  delta: 40,
  l: 492
})

const overview = reactive([
  { key: 'students', label: '考生总数', entity: 'students', total: null },
  { key: 'highSchools', label: '高中总数', entity: 'schools-high', total: null },
  { key: 'juniorSchools', label: '初中总数', entity: 'schools-junior', total: null },
  { key: 'plans', label: '招生计划总数', entity: 'plans', total: null },
  { key: 'qualifications', label: '资格总数', entity: 'qualifications', total: null },
  { key: 'choices', label: '志愿总数', entity: 'choices', total: null }
])

const state = reactive({})
tabs.forEach(tab => {
  state[tab.key] = {
    page: 1,
    size: 20,
    total: 0,
    rows: [],
    orig: {},
    loading: false,
    saving: false,
    importing: false,
    loaded: false,
    error: '',
    importResult: null,
    filter: tab.filters.reduce((acc, f) => {
      acc[f.prop] = null
      return acc
    }, {})
  }
})

const juniorNameMap = reactive({})
const highSchoolOptions = ref([])

const resetRows = computed(() => {
  const deleted = resetResult.value?.deleted || {}
  return Object.keys(deleted)
    .sort()
    .map(table => ({ table, count: deleted[table] }))
})

const suiteErrorRows = computed(() => {
  const files = suiteResult.value?.files || []
  const rows = []
  files.forEach(file => {
    ;(file.errors || []).forEach(err => rows.push({ ...err, fileName: file.fileName }))
  })
  return rows
})

const suiteHints = computed(() => importHints(suiteErrorRows.value))

/* ------------------------------------------------------------------ *
 * 请求辅助
 * ------------------------------------------------------------------ */

// 共享实例的响应拦截器会把业务码映射成简短提示，丢掉后端原始 message。
// 这里给「写操作」单独挂一个 transformResponse，先把原始响应体留一份，
// 出错时才能把后端 message 原样展示给用户。
const callRaw = async (fn) => {
  let rawText = null
  const capture = (data) => {
    if (typeof data !== 'string') return data
    rawText = data
    try {
      return JSON.parse(data)
    } catch (e) {
      return data
    }
  }
  try {
    return await fn({ transformResponse: [capture] })
  } catch (e) {
    let message = null
    if (rawText) {
      try {
        message = JSON.parse(rawText).message
      } catch (e2) {
        message = null
      }
    }
    const err = new Error(message || e?.response?.data?.message || e?.message || '请求失败')
    err.cause = e
    throw err
  }
}

/* ------------------------------------------------------------------ *
 * 概览与列表
 * ------------------------------------------------------------------ */
const loadOverview = async () => {
  await Promise.all(
    overview.map(async item => {
      try {
        const res = await request.get(`/data/${item.entity}`, { params: { page: 1, size: 1 } })
        item.total = Number(res?.data?.total ?? 0)
      } catch (e) {
        item.total = null
      }
    })
  )
}

const ensureJuniorNames = async () => {
  if (juniorNameMap.__loaded) return
  const res = await request.get('/data/schools-junior', { params: { page: 1, size: 200 } })
  ;(res?.data?.list || []).forEach(s => {
    juniorNameMap[s.schoolId] = s.name
  })
  juniorNameMap.__loaded = true
}

const ensureHighSchools = async () => {
  if (highSchoolOptions.value.length > 0) return
  const res = await request.get('/data/schools-high', { params: { page: 1, size: 200 } })
  highSchoolOptions.value = (res?.data?.list || []).map(s => ({
    value: s.schoolId,
    label: `${s.name}（${s.schoolId}）`
  }))
}

const rowKey = (tab, row) => (tab.key === 'students' ? row.studentId : row.id)

const fetchRows = async (tab) => {
  const st = state[tab.key]
  st.loading = true
  st.error = ''
  try {
    if (tab.key === 'students') await ensureJuniorNames()
    if (tab.key === 'choices') await ensureHighSchools()

    const params = { page: st.page, size: st.size }
    Object.keys(st.filter).forEach(key => {
      const v = st.filter[key]
      if (v !== null && v !== undefined && v !== '') params[key] = v
    })

    const res = await request.get(tab.url, { params })
    const list = res?.data?.list || []
    st.rows = list.map(row => {
      const copy = { ...row }
      if (tab.key === 'students') {
        copy.juniorName = juniorNameMap[row.juniorId] || row.juniorId || '—'
      }
      return copy
    })
    st.total = Number(res?.data?.total ?? 0)
    st.orig = {}
    st.rows.forEach(row => {
      st.orig[rowKey(tab, row)] = { ...row }
    })

    const item = overview.find(o => o.key === tab.key)
    if (item) item.total = st.total
  } catch (e) {
    st.error = e?.message || '加载数据失败'
  } finally {
    st.loading = false
  }
}

const reload = async (tab) => {
  await fetchRows(tab)
}

const applyFilter = async (tab) => {
  state[tab.key].page = 1
  await fetchRows(tab)
}

const resetFilter = async (tab) => {
  const st = state[tab.key]
  tab.filters.forEach(f => {
    st.filter[f.prop] = null
  })
  st.page = 1
  await fetchRows(tab)
}

const changePage = async (tab, page) => {
  state[tab.key].page = page
  await fetchRows(tab)
}

const changeSize = async (tab, size) => {
  const st = state[tab.key]
  st.size = size
  st.page = 1
  await fetchRows(tab)
}

const handleTabChange = async (name) => {
  const tab = tabs.find(t => t.key === name)
  if (!tab) return
  const st = state[tab.key]
  if (!st.loaded) {
    st.loaded = true
    await fetchRows(tab)
  }
}

/* ------------------------------------------------------------------ *
 * 行内编辑
 * ------------------------------------------------------------------ */
const isDirty = (tab, row) => {
  const origin = state[tab.key].orig[rowKey(tab, row)]
  if (!origin) return false
  return tab.editableFields.some(field => String(row[field]) !== String(origin[field]))
}

const revertRow = (tab, row) => {
  const origin = state[tab.key].orig[rowKey(tab, row)]
  if (!origin) return
  tab.editableFields.forEach(field => {
    row[field] = origin[field]
  })
}

const saveRow = async (tab, row) => {
  const st = state[tab.key]
  st.saving = true
  st.error = ''
  try {
    const payload = tab.buildPayload(row)
    await callRaw(config => request.put(`${tab.url}/${rowKey(tab, row)}`, payload, config))
    ElMessage.success('保存成功')
    await fetchRows(tab)
  } catch (e) {
    st.error = e?.message || '保存失败'
  } finally {
    st.saving = false
  }
}

/* ------------------------------------------------------------------ *
 * Excel 导入
 * ------------------------------------------------------------------ */
const fileInputId = tab => `import-file-${tab.key}`

const pickFile = tab => {
  const input = document.getElementById(fileInputId(tab))
  if (input) input.click()
}

const onFileChange = async (tab, event) => {
  const input = event.target
  const file = input.files && input.files[0]
  input.value = ''
  if (!file) return
  if (!/\.xlsx$/i.test(file.name)) {
    ElMessage.warning('仅支持 .xlsx 格式的 Excel 文件')
    return
  }
  await doImport(tab, file)
}

const doImport = async (tab, file) => {
  const st = state[tab.key]
  st.importing = true
  st.error = ''
  try {
    const fd = new FormData()
    fd.append('file', file)
    const res = await callRaw(config => request.post(`/data/${tab.entity}/import`, fd, config))
    const data = res?.data || {}
    st.importResult = {
      successCount: Number(data.successCount ?? 0),
      errorCount: Number(data.errorCount ?? 0),
      errors: Array.isArray(data.errors) ? data.errors : []
    }
    if (st.importResult.errorCount === 0) {
      ElMessage.success(`导入成功 ${st.importResult.successCount} 条`)
    } else {
      ElMessage.warning(`导入校验未通过：${st.importResult.errorCount} 条错误，整批未写入`)
    }
    await fetchRows(tab)
    await loadOverview()
  } catch (e) {
    st.error = e?.message || '导入失败'
  } finally {
    st.importing = false
  }
}

/* ------------------------------------------------------------------ *
 * 重置演示数据
 * ------------------------------------------------------------------ */
const handleReset = async () => {
  try {
    await ElMessageBox.confirm(
      '将清空演示库的全部基础数据与运行记录，建议先备份。确定继续？',
      '重置演示数据',
      {
        type: 'warning',
        confirmButtonText: '确定重置',
        cancelButtonText: '取消'
      }
    )
  } catch (e) {
    return
  }

  resetting.value = true
  pageError.value = ''
  try {
    const res = await callRaw(config => request.post('/demo/reset', null, config))
    const data = res?.data || {}
    resetResult.value = {
      dbName: data.dbName || '',
      tableCount: Number(data.tableCount ?? 0),
      totalDeleted: Number(data.totalDeleted ?? 0),
      deleted: data.deleted || {}
    }
    ElMessage.success(`重置完成，共清空 ${resetResult.value.totalDeleted} 条数据`)
    await loadOverview()
    for (const tab of tabs) {
      const st = state[tab.key]
      if (st.loaded) {
        st.page = 1
        await fetchRows(tab)
      }
    }
  } catch (e) {
    pageError.value = `重置失败：${e?.message || '请求失败'}`
  } finally {
    resetting.value = false
  }
}

/* ------------------------------------------------------------------ *
 * 单元格展示
 * ------------------------------------------------------------------ */
/* ------------------------------------------------------------------ *
 * 一键导入演示数据（后端按固定顺序导入 13 个 xlsx）
 * ------------------------------------------------------------------ */
const loadSuiteInfo = async () => {
  try {
    const res = await callRaw(config => request.get('/demo/suite', config))
    suiteInfo.value = res?.data || null
  } catch (e) {
    suiteInfo.value = null
  }
}

const openSuite = async () => {
  await loadSuiteInfo()
  suiteDialog.visible = true
}

const runSuiteImport = async () => {
  suiteImporting.value = true
  pageError.value = ''
  try {
    const payload = {
      set: suiteDialog.set,
      reset: suiteDialog.reset,
      run: suiteDialog.run,
      g1: suiteDialog.g1,
      delta: suiteDialog.delta,
      l: suiteDialog.l
    }
    const res = await callRaw(config => request.post('/demo/suite/import', payload, config))
    const data = res?.data || {}
    suiteResult.value = {
      set: data.set || suiteDialog.set,
      message: data.message || '',
      run: data.run || null,
      files: (data.files || []).map(f => ({
        order: Number(f.order ?? 0),
        label: f.label || '',
        fileName: f.fileName || '',
        entity: f.entity || '',
        ok: Boolean(f.ok),
        successCount: Number(f.successCount ?? 0),
        errorCount: Number(f.errorCount ?? 0),
        errors: Array.isArray(f.errors) ? f.errors : [],
        message: f.message || ''
      }))
    }
    if (data.completed) {
      ElMessage.success(suiteResult.value.message || '导入完成')
      suiteDialog.visible = false
    } else {
      ElMessage.warning(suiteResult.value.message || '导入未完成')
    }
    await loadOverview()
    for (const tab of tabs) {
      const st = state[tab.key]
      if (st.loaded) {
        st.page = 1
        await fetchRows(tab)
      }
    }
  } catch (e) {
    pageError.value = `一键导入失败：${e?.message || '请求失败'}`
  } finally {
    suiteImporting.value = false
  }
}

const formatCell = (col, value) => {
  if (value === null || value === undefined || value === '') return '—'
  if (col.prop === 'qualified') return Number(value) === 1 ? '合格' : '不合格'
  const map = ENUM_TEXT[col.prop]
  if (map && map[value]) return map[value]
  return value
}

onMounted(async () => {
  state.students.loaded = true
  await loadOverview()
  await fetchRows(tabs[0])
  await loadSuiteInfo()
})
</script>

<style scoped>
.data-view {
  padding: 20px;
}
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}
.page-title {
  margin: 0;
  font-size: 20px;
}
.head-actions {
  display: flex;
  gap: 8px;
}
.hint-box {
  padding: 10px 12px;
  border-radius: 4px;
  background: #f4f4f5;
  color: #606266;
  font-size: 13px;
  line-height: 1.7;
}
.hint-title {
  font-weight: 600;
  margin-bottom: 4px;
}
.hint-box ul {
  margin: 0;
  padding-left: 18px;
}
.hint-text {
  color: #909399;
  font-size: 13px;
  margin-left: 4px;
}
.ml8 {
  margin-left: 8px;
}
.overview {
  margin-bottom: 16px;
}
.stat-card {
  text-align: center;
}
.stat-label {
  color: #909399;
  font-size: 13px;
}
.stat-value {
  margin-top: 6px;
  font-size: 26px;
  font-weight: 600;
  color: #303133;
}
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 12px;
}
.hidden-file {
  display: none;
}
.import-result {
  margin-bottom: 12px;
}
.mt8 {
  margin-top: 8px;
}
.mb16 {
  margin-bottom: 16px;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
</style>

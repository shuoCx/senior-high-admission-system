import { ref } from 'vue'
import request from '@/api/request'

/**
 * 查询统计页共享的“最近一次已完成投档”状态。
 *
 * 页面不展示、也不让用户输入 runId：前端自动取运行列表里最新一条
 * status=2（完成）的运行。三个页签共用同一个 runId 与 reloadKey，
 * 刷新/切页签时统一重新解析，避免停留在旧运行上。
 */
const isMock = import.meta.env.VITE_USE_MOCK !== 'false'
const MOCK_RUN_ID = 999
const PAGE_SIZE = 100

const latestRunId = ref(null)
const latestRun = ref(null)
const reloadKey = ref(0)
const loading = ref(false)
const errorMsg = ref('')

let requestSeq = 0

/** 运行列表按 runId 倒序；逐页找第一条“已完成”，跳过进行中/失败。 */
const findLatestCompletedRun = async () => {
  let page = 1
  let total = 0
  while (true) {
    const res = await request.get('/runs', { params: { page, size: PAGE_SIZE } })
    const data = res.data || {}
    const list = data.list || []
    total = Number(data.total ?? list.length)
    const completed = list.find(item => Number(item?.status) === 2)
    if (completed) return completed
    if (list.length === 0 || page * PAGE_SIZE >= total) return null
    page += 1
  }
}

const refreshLatestRun = async () => {
  // mock 模式没有真实运行列表：沿用界面示意用的 runId=999
  if (isMock) {
    latestRunId.value = MOCK_RUN_ID
    latestRun.value = { runId: MOCK_RUN_ID, status: 2 }
    errorMsg.value = ''
    reloadKey.value += 1
    return latestRun.value
  }

  const seq = ++requestSeq
  loading.value = true
  errorMsg.value = ''
  try {
    const run = await findLatestCompletedRun()
    if (seq !== requestSeq) return latestRun.value
    latestRunId.value = run ? run.runId : null
    latestRun.value = run
    // 即使 runId 没变（重置后复用 run_id）也强制各页签重新取数
    reloadKey.value += 1
    return run
  } catch (e) {
    if (seq !== requestSeq) return latestRun.value
    errorMsg.value = '加载最新投档结果失败，请确认后端服务正常后重试'
    return null
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

export const useLatestRun = () => ({
  latestRunId,
  latestRun,
  reloadKey,
  loading,
  errorMsg,
  refreshLatestRun
})

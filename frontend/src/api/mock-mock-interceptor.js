// src/api/mock-mock-interceptor.js
// ⚠️ 单一 Mock 开关文件：后端就绪后，在 request.js 中注释 setupMock(request) 即可切换真实接口

let currentProgress = 0

const createMockAdapter = (mockData, config) => {
  return () => Promise.resolve({
    data: mockData,
    status: 200,
    statusText: 'OK',
    headers: {},
    config
  })
}

// 滑档基线数据：SchoolStatDTO 列表
const mockSchoolStats = [
  { schoolId: 'H101', schoolName: '广州市越秀区第1中学', batch: 1, planCount: 1, initialQuota: 1, admittedCount: 1, completionRate: 1.0, minScore: 748 },
  { schoolId: 'H101', schoolName: '广州市越秀区第1中学', batch: 2, planCount: 1, initialQuota: 5, admittedCount: 5, completionRate: 1.0, minScore: 660 },
  { schoolId: 'H101', schoolName: '广州市越秀区第1中学', batch: 3, planCount: 1, initialQuota: 4, admittedCount: 4, completionRate: 1.0, minScore: 601 },
  { schoolId: 'H102', schoolName: '广州市荔湾区第1中学', batch: 1, planCount: 1, initialQuota: 1, admittedCount: 1, completionRate: 1.0, minScore: 735 },
  { schoolId: 'H102', schoolName: '广州市荔湾区第1中学', batch: 2, planCount: 1, initialQuota: 5, admittedCount: 5, completionRate: 1.0, minScore: 644 },
  { schoolId: 'H102', schoolName: '广州市荔湾区第1中学', batch: 3, planCount: 1, initialQuota: 4, admittedCount: 4, completionRate: 1.0, minScore: 640 },
  { schoolId: 'H103', schoolName: '广州市天河区第1中学', batch: 4, planCount: 1, initialQuota: 20, admittedCount: 8, completionRate: 0.4, minScore: 496 },
  { schoolId: 'H104', schoolName: '广州市白云区第1中学', batch: 4, planCount: 1, initialQuota: 1, admittedCount: 1, completionRate: 1.0, minScore: 628 },
  // 额外一条“无人录取”演示，minScore 按 R-K04 返回“无”
  { schoolId: 'H105', schoolName: '广州市海珠区第1中学', batch: 4, planCount: 1, initialQuota: 2, admittedCount: 0, completionRate: 0, minScore: '无' }
]

// 分数分布：ScoreRangeDTO 列表，总和 = 29 名录取考生
const mockScoreDistribution = [
  { range: '700-749', count: 2 },
  { range: '650-699', count: 5 },
  { range: '600-649', count: 10 },
  { range: '550-599', count: 4 },
  { range: '500-549', count: 4 },
  { range: '450-499', count: 4 }
]

// 考生结果：StudentResultDTO
const mockStudentResults = {
  18: {
    studentId: 18,
    name: '秦朗',
    juniorName: '广州市越秀区第1初级中学',
    score: 630,
    tieRank: 1,
    admitted: true,
    admission: {
      schoolName: '广州市天河区第1中学',
      batch: 4,
      choiceOrder: 1,
      admitSeq: 21
    },
    trace: [
      { batch: 2, gradLevel: 4, choiceRound: 1, targetSchool: '广州市越秀区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: '魏丽佑 660 志愿1' },
      { batch: 3, gradLevel: 4, choiceRound: 1, targetSchool: '广州市荔湾区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: '郑文博 640 志愿1' },
      { batch: 3, gradLevel: 4, choiceRound: 2, targetSchool: '广州市越秀区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: '许嘉禾 601 志愿1' },
      { batch: 4, gradLevel: 4, choiceRound: 1, targetSchool: '广州市天河区第1中学', actionText: '录取', reason: null, balanceAfter: 19, lastAdmittedInfo: null }
    ],
    unadmittedReason: null
  },
  20: {
    studentId: 20,
    name: '高博文',
    juniorName: '广州市荔湾区第1初级中学',
    score: 626,
    tieRank: 1,
    admitted: false,
    admission: null,
    trace: [
      { batch: 1, gradLevel: 0, choiceRound: 0, targetSchool: '广州市荔湾区第1中学', actionText: '跳过', reason: '低于控制线', balanceAfter: 0, lastAdmittedInfo: null },
      { batch: 2, gradLevel: 4, choiceRound: 1, targetSchool: '广州市荔湾区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: null },
      { batch: 3, gradLevel: 4, choiceRound: 1, targetSchool: '广州市荔湾区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: null },
      { batch: 3, gradLevel: 4, choiceRound: 2, targetSchool: '广州市越秀区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: null },
      { batch: 4, gradLevel: 4, choiceRound: 1, targetSchool: '广州市白云区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: '余志超 628 志愿1' }
    ],
    unadmittedReason: '名额已满'
  }
}

export const setupMock = (axiosInstance) => {
  axiosInstance.interceptors.request.use((config) => {
    const url = config.url || ''
    const method = (config.method || '').toLowerCase()

    // ---------- 演示用：997 触发业务错误 1008，998 返回空数据 ----------
    if (url.includes('/runs/997/')) {
      const mockData = { code: 1008, message: '输入已锁定', data: null }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }

    if (url === '/runs/998/stats/schools' && method === 'get') {
      const mockData = { code: 0, message: 'success', data: [] }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }
    if (url === '/runs/998/stats/score-distribution' && method === 'get') {
      const mockData = { code: 0, message: 'success', data: [] }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }
    if (url.startsWith('/runs/998/students/') && method === 'get') {
      const mockData = { code: 0, message: 'success', data: null }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }

    // ---------- W16 统计五字段：GET /runs/{runId}/stats/schools ----------
    if (url === '/runs/999/stats/schools' && method === 'get') {
      const mockData = { code: 0, message: 'success', data: mockSchoolStats }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }

    // ---------- W16 分数分布：GET /runs/{runId}/stats/score-distribution ----------
    if (url === '/runs/999/stats/score-distribution' && method === 'get') {
      const mockData = { code: 0, message: 'success', data: mockScoreDistribution }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }

    // ---------- W16 考生查询：GET /runs/{runId}/students/{studentId} ----------
    if (url.startsWith('/runs/999/students/') && method === 'get') {
      const sid = Number(url.split('/').pop())
      const result = mockStudentResults[sid]
      if (result) {
        const mockData = { code: 0, message: 'success', data: result }
        config.adapter = createMockAdapter(mockData, config)
        } else {
        const mockData = { code: 0, message: 'success', data: null }
        config.adapter = createMockAdapter(mockData, config)
      }
      return config
    }

    // ---------- 以下保留 W15 投档执行页的 Mock，避免破坏已验收页面 ----------
    if (url === '/runs' && method === 'post') {
      if (config.data && config.data.triggerError) {
        return Promise.reject({
          response: {
            data: { code: 1003, message: '重复志愿拒绝，同一批次不能填报同一学校', data: null }
          }
        })
      }
      currentProgress = 0
      const mockData = { code: 0, message: 'success', data: { runId: 999 } }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }

    if (url === '/runs/999' && method === 'get') {
      currentProgress += 20
      const isFinished = currentProgress >= 100
      const mockData = {
        code: 0,
        message: 'success',
        data: {
          status: isFinished ? 'SUCCESS' : 'RUNNING',
          currentBatch: isFinished ? 4 : 3,
          currentRound: isFinished ? 6 : 2,
          admittedCount: isFinished ? 5000 : 1500,
          progressPercent: isFinished ? 100 : currentProgress
        }
      }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }

    if (url === '/runs/999/balances' && method === 'get') {
      const mockData = {
        code: 0,
        data: [
          { planId: 101, initialQuota: 50, transferredIn: 10, transferredOut: 0, admittedCount: 55, remaining: 5 },
          { planId: 102, initialQuota: 100, transferredIn: 0, transferredOut: 100, admittedCount: 100, remaining: 0 }
        ]
      }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }

    if (url === '/runs/999/transfers' && method === 'get') {
      const mockData = {
        code: 0,
        data: [
          { fromPlanId: 101, toPlanId: 103, amount: 10, type: '第一批结转' }
        ]
      }
      config.adapter = createMockAdapter(mockData, config)
      return config
    }

    return config
  })
}
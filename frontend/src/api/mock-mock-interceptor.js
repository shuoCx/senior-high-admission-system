// src/api/mock-mock-interceptor.js
// ⚠️ 单一 Mock 开关文件：在 request.js 中通过 VITE_USE_MOCK=false 关闭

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

// 999：/plans 返回 SC-05 二批两行 + SC-06/SC-10 的 1301
// 转出数口径（R-L04 v1.1）：初始 + 转入 − 转出 = 已录 + 剩余。
// 二批两行是 SC-06 的结转来源（各转出 1，明细 J01 1 / J02 1），故转出后余额归零。
const mockPlans999 = [
  { planId: 101, schoolName: '广州市越秀区第1中学', batch: 2, category: 2, juniorId: 'J01', juniorName: '广州市越秀区第1初级中学', initialQuota: 3, transferredIn: 0, transferredOut: 1, admittedCount: 2, remaining: 0, completionRate: 0.6667 },
  { planId: 101, schoolName: '广州市越秀区第1中学', batch: 2, category: 2, juniorId: 'J02', juniorName: '广州市荔湾区第1初级中学', initialQuota: 2, transferredIn: 0, transferredOut: 1, admittedCount: 1, remaining: 0, completionRate: 0.5 },
  { planId: 1301, schoolName: '广州市天河区第1中学', batch: 3, category: 3, juniorId: null, juniorName: null, initialQuota: 2, transferredIn: 2, transferredOut: 0, admittedCount: 4, remaining: 0, completionRate: 1.0 }
]

// 999：/transfers 返回 SC-06 结转 1 条、金额 2，明细 J01 1 + J02 1
const mockTransfers999 = [
  {
    transferId: 1,
    fromPlanId: 101,
    toPlanId: 1301,
    amount: 2,
    fromSchoolName: '广州市越秀区第1中学',
    toSchoolName: '广州市天河区第1中学',
    fromBatch: 2,
    toBatch: 3,
    details: [
      { transferId: 1, juniorId: 'J01', juniorName: '广州市越秀区第1初级中学', amount: 1 },
      { transferId: 1, juniorId: 'J02', juniorName: '广州市荔湾区第1初级中学', amount: 1 }
    ]
  }
]

// 999：计划级五字段。101 为二批汇总演示；1301 按 E 的 SC-10
const mockPlanStats999 = {
  101: {
    planId: 101, schoolName: '广州市越秀区第1中学', batch: 2, category: 2,
    initialQuota: 5, transferredIn: 0, transferredOut: 0, admittedCount: 3, remaining: 2,
    minScore: 680, minScoreTieRank: 1,
    lastAdmittedChoiceOrder: 1, lastAdmittedScore: 720, lastAdmittedTieRank: 1
  },
  1301: {
    planId: 1301, schoolName: '广州市天河区第1中学', batch: 3, category: 3,
    initialQuota: 2, transferredIn: 2, transferredOut: 0, admittedCount: 4, remaining: 0,
    minScore: 640, minScoreTieRank: 1,
    lastAdmittedChoiceOrder: 3, lastAdmittedScore: 650, lastAdmittedTieRank: 1
  }
}

// 996：SC-11 无人录取，五字段按 R-K04 返回「无」
const mockPlans996 = [
  { planId: 1301, schoolName: '广州市天河区第1中学', batch: 3, category: 3, juniorId: null, juniorName: null, initialQuota: 2, transferredIn: 0, transferredOut: 0, admittedCount: 0, remaining: 2, completionRate: 0 }
]

const mockPlanStats996 = {
  1301: {
    planId: 1301, schoolName: '广州市天河区第1中学', batch: 3, category: 3,
    initialQuota: 2, transferredIn: 0, transferredOut: 0, admittedCount: 0, remaining: 2,
    minScore: '无', minScoreTieRank: '无',
    lastAdmittedChoiceOrder: '无', lastAdmittedScore: '无', lastAdmittedTieRank: '无'
  }
}

const mockScoreDistribution = [
  { range: '700-749', count: 2 },
  { range: '650-699', count: 5 },
  { range: '600-649', count: 10 },
  { range: '550-599', count: 4 },
  { range: '500-549', count: 4 },
  { range: '450-499', count: 4 }
]

const mockStudentResults = {
  18: {
    studentId: 18, name: '秦朗', juniorName: '广州市越秀区第1初级中学',
    score: 630, tieRank: 1, admitted: true,
    admission: { schoolName: '广州市天河区第1中学', batch: 4, choiceOrder: 1, admitSeq: 21 },
    trace: [
      { batch: 2, gradLevel: 4, choiceRound: 1, targetSchool: '广州市越秀区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: '魏丽佑 660 志愿1' },
      { batch: 3, gradLevel: 4, choiceRound: 1, targetSchool: '广州市荔湾区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: '郑文博 640 志愿1' },
      { batch: 3, gradLevel: 4, choiceRound: 2, targetSchool: '广州市越秀区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: '许嘉禾 601 志愿1' },
      { batch: 4, gradLevel: 4, choiceRound: 1, targetSchool: '广州市天河区第1中学', actionText: '录取', reason: null, balanceAfter: 19, lastAdmittedInfo: null }
    ],
    unadmittedReason: null
  },
  20: {
    studentId: 20, name: '高博文', juniorName: '广州市荔湾区第1初级中学',
    score: 626, tieRank: 1, admitted: false, admission: null,
    trace: [
      { batch: 1, gradLevel: 0, choiceRound: 0, targetSchool: '广州市荔湾区第1中学', actionText: '跳过', reason: '低于控制线', balanceAfter: 0, lastAdmittedInfo: null },
      { batch: 2, gradLevel: 4, choiceRound: 1, targetSchool: '广州市荔湾区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: null },
      { batch: 3, gradLevel: 4, choiceRound: 1, targetSchool: '广州市荔湾区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: null },
      { batch: 3, gradLevel: 4, choiceRound: 2, targetSchool: '广州市越秀区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: null },
      { batch: 4, gradLevel: 4, choiceRound: 1, targetSchool: '广州市白云区第1中学', actionText: '跳过', reason: '名额已满', balanceAfter: 0, lastAdmittedInfo: '余志超 628 志愿1' }
    ],
    unadmittedReason: '名额已满'
  },
  // SC-11：低于 L=492，无 trace；按 #73 口径后端返回「低于控制线」
  30: {
    studentId: 30, name: '王梓萱', juniorName: '广州市荔湾区第1初级中学',
    score: 488, tieRank: 1, admitted: false, admission: null,
    trace: [],
    unadmittedReason: '低于控制线'
  },
  31: {
    studentId: 31, name: '陈嘉树', juniorName: '广州市越秀区第1初级中学',
    score: 470, tieRank: 1, admitted: false, admission: null,
    trace: [],
    unadmittedReason: '低于控制线'
  },
  32: {
    studentId: 32, name: '苏雨桐', juniorName: '广州市越秀区第1初级中学',
    score: 491, tieRank: 1, admitted: false, admission: null,
    trace: [],
    unadmittedReason: '低于控制线'
  }
}

export const setupMock = (axiosInstance) => {
  axiosInstance.interceptors.request.use((config) => {
    const url = config.url || ''
    const method = (config.method || '').toLowerCase()

    // ---------- 演示：997 触发业务错误 1008，998 返回空数据 ----------
    if (url.includes('/runs/997/')) {
      config.adapter = createMockAdapter({ code: 1008, message: '输入已锁定', data: null }, config)
      return config
    }

    if (url === '/runs/998/plans' && method === 'get') {
      config.adapter = createMockAdapter({ code: 0, message: 'success', data: [] }, config)
      return config
    }
    if (url === '/runs/998/stats/score-distribution' && method === 'get') {
      config.adapter = createMockAdapter({ code: 0, message: 'success', data: [] }, config)
      return config
    }
    if (url.startsWith('/runs/998/students/') && method === 'get') {
      config.adapter = createMockAdapter({ code: 0, message: 'success', data: null }, config)
      return config
    }

    // ---------- 996：SC-11 无人录取五字段 ----------
    if (url === '/runs/996/plans' && method === 'get') {
      config.adapter = createMockAdapter({ code: 0, message: 'success', data: mockPlans996 }, config)
      return config
    }
    if (url.startsWith('/runs/996/stats/plans/') && method === 'get') {
      const pid = Number(url.split('/').pop())
      const data = mockPlanStats996[pid] || null
      config.adapter = createMockAdapter({ code: 0, message: 'success', data }, config)
      return config
    }

    // ---------- 999：投档执行 / 余额 / 结转 / 计划级五字段 / 考生 / 分数分布 ----------
    if (url === '/runs/999/plans' && method === 'get') {
      config.adapter = createMockAdapter({ code: 0, message: 'success', data: mockPlans999 }, config)
      return config
    }
    if (url === '/runs/999/transfers' && method === 'get') {
      config.adapter = createMockAdapter({ code: 0, message: 'success', data: mockTransfers999 }, config)
      return config
    }
    if (url.startsWith('/runs/999/stats/plans/') && method === 'get') {
      const pid = Number(url.split('/').pop())
      const data = mockPlanStats999[pid] || null
      config.adapter = createMockAdapter({ code: 0, message: 'success', data }, config)
      return config
    }
    if (url === '/runs/999/stats/score-distribution' && method === 'get') {
      config.adapter = createMockAdapter({ code: 0, message: 'success', data: mockScoreDistribution }, config)
      return config
    }
    if (url.startsWith('/runs/999/students/') && method === 'get') {
      const sid = Number(url.split('/').pop())
      const data = mockStudentResults[sid] || null
      config.adapter = createMockAdapter({ code: 0, message: 'success', data }, config)
      return config
    }

    // ---------- 投档执行：POST /runs + 轮询 /runs/999 ----------
    if (url === '/runs' && method === 'post') {
      if (config.data && config.data.triggerError) {
        return Promise.reject({
          response: { data: { code: 1003, message: '重复志愿拒绝，同一批次不能填报同一学校', data: null } }
        })
      }
      currentProgress = 0
      config.adapter = createMockAdapter({ code: 0, message: 'success', data: { runId: 999 } }, config)
      return config
    }

    if (url === '/runs/999' && method === 'get') {
      currentProgress += 50
      const isFinished = currentProgress >= 100
      const data = {
        runId: 999,
        status: isFinished ? 2 : 1, // Integer：1 进行中 / 2 完成
        admittedCount: isFinished ? 29 : 0,
        logCount: isFinished ? 100 : 0,
        // 进度字段：口径与后端 RunProgress 一致（批次 × 志愿序号，共 16 轮）
        currentBatch: isFinished ? 4 : 2,
        currentRound: isFinished ? 6 : 3,
        progressPercent: currentProgress
      }
      config.adapter = createMockAdapter({ code: 0, message: 'success', data }, config)
      return config
    }

    return config
  })
}
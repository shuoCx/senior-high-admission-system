// src/mock/index.js

// 1. 数据管理 - 6 个实体的 Mock 数据
export const mockData = {
  // 1.1 学生
  students: [
    { studentId: 'S001', name: '小H', juniorId: 'J01', juniorName: '育才中学', totalScore: 705, tieRank: 288 },
    { studentId: 'S002', name: '小M', juniorId: 'J02', juniorName: '执信中学', totalScore: 710, tieRank: 120 }
  ],
  // 1.2 高中
  highSchools: [
    { schoolId: 'H01', name: '真光中学', gradeType: 1, recruitBatch: 3, year: 2026 },
    { schoolId: 'H02', name: '广雅中学', gradeType: 2, recruitBatch: 4, year: 2026 }
  ],
  // 1.3 初中
  juniorSchools: [
    { schoolId: 'J01', name: '育才中学', year: 2026 }
  ],
  // 1.4 招生计划
  plans: [
    { planId: 101, year: 2026, highSchoolId: 'H01', batch: 3, category: 3, initialQuota: 50, controlLine: 650 }
  ],
  // 1.5 资格
  qualifications: [
    { id: 1, studentId: 'S001', highSchoolId: 'H01', qualified: 1, examRank: 10 }
  ],
  // 1.6 志愿
  choices: [
    { id: 1, year: 2026, studentId: 'S001', batch: 3, choiceOrder: 1, targetSchoolId: 'H01' }
  ]
}

// 2. 投档执行 - 运行状态 Mock
export const mockRunStatus = {
  runId: 1,
  status: 'RUNNING', // RUNNING / SUCCESS / FAILED
  currentBatch: 3,
  currentRound: 2,
  admittedCount: 1500,
  progressPercent: 45 // 给进度条用的
}

// 3. 结果查询 - 考生录取去向 Mock（对应契约 7.2）
export const mockStudentResult = {
  studentId: 'S001', 
  name: '小H', 
  juniorName: '育才中学', 
  score: 705, 
  tieRank: 288,
  admitted: true, 
  admission: { schoolName: '真光中学', batch: 3, choiceOrder: 2, admitSeq: 1024 },
  trace: [
    { batch: 3, gradLevel: 2, choiceRound: 1, targetSchool: '广雅中学', action: '跳过', reason: '名额已满', balanceAfter: 0 },
    { batch: 3, gradLevel: 2, choiceRound: 2, targetSchool: '真光中学', action: '录取', reason: null, balanceAfter: 1 }
  ],
  unadmittedReason: null
}

// 4. 对照实验 - Diff Mock（对应契约 7.3）
export const mockCompareResult = {
  runA: { runId: 1, params: { g1: 712, delta: 40, l: 492 } },
  runB: { runId: 2, params: { g1: 720, delta: 40, l: 492 } },
  diffStudents: [
    { studentId: 'S001', name: '小H', runA结果: '真光中学 (志愿 2)', runB结果: '未录取', 变化说明: 'G1 改变导致滑档' }
  ],
  unchangedCount: 999,
  planDiff: [
    { planId: 101, runA: { admittedCount: 50, remaining: 0 }, runB: { admittedCount: 45, remaining: 5 } }
  ]
}
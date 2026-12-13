// src/api/mock-mock-interceptor.js
let currentProgress = 0

// 核心：创建一个假的 Adapter 替代真实网络请求
const createMockAdapter = (mockData, config) => {
  return () => Promise.resolve({
    data: mockData,
    status: 200,
    statusText: 'OK',
    headers: {},
    config
  })
}

export const setupMock = (axiosInstance) => {
  axiosInstance.interceptors.request.use((config) => {
    const url = config.url

    // 1. 拦截 POST /runs
    if (url === '/runs' && config.method === 'post') {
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
    }

    // 2. 拦截 GET /runs/999
    if (url === '/runs/999' && config.method === 'get') {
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
    }

    // 3. 拦截 GET /runs/999/balances
    if (url === '/runs/999/balances' && config.method === 'get') {
      const mockData = { 
        code: 0, 
        data: [
          { planId: 101, initialQuota: 50, transferredIn: 10, admittedCount: 55, remaining: 5 },
          { planId: 102, initialQuota: 100, transferredIn: 0, admittedCount: 100, remaining: 0 }
        ] 
      }
      config.adapter = createMockAdapter(mockData, config)
    }

    // 4. 拦截 GET /runs/999/transfers
    if (url === '/runs/999/transfers' && config.method === 'get') {
      const mockData = { 
        code: 0, 
        data: [
          { fromPlanId: 101, toPlanId: 103, amount: 10, type: '第一批结转' }
        ] 
      }
      config.adapter = createMockAdapter(mockData, config)
    }
    
    return config
  })
}
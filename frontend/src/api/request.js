import axios from 'axios'
import { ElMessage } from 'element-plus'
import { setupMock } from './mock-mock-interceptor'

const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 15000
})

// 单一 Mock 开关：默认开启；联调时在 .env 设 VITE_USE_MOCK=false 即可关闭
if (import.meta.env.VITE_USE_MOCK !== 'false') {
  setupMock(request)
}

request.interceptors.request.use(
  (config) => config,
  (error) => Promise.reject(error)
)

const errorMap = {
  1001: '重复考生',
  1002: '非法分数：超出上限',
  1003: '重复志愿：同一批次不能填报同一学校',
  1004: '无效计划',
  1005: '重复同分序号',
  1006: '资格不符',
  1007: '前批已录取',
  1008: '输入已锁定'
}

request.interceptors.response.use(
  (response) => {
    const res = response.data
    if (res.code !== undefined && res.code !== 0) {
      const errorMsg = errorMap[res.code] || res.message || res.msg || '请求失败'
      ElMessage.error(errorMsg)
      return Promise.reject(new Error(errorMsg))
    }
    return res
  },
  (error) => {
    const res = error.response?.data
    let msg = '请求失败'
    if (res && res.code) {
      msg = errorMap[res.code] || res.message || res.msg
    } else {
      msg = error.message || '网络请求失败'
    }
    ElMessage.error(msg)
    return Promise.reject(error)
  }
)

export default request
import axios from 'axios'
import { ElMessage } from 'element-plus'
import { setupMock } from './mock-mock-interceptor' // 🔴 引入 Mock 拦截器

const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 15000
})

// 🔴 启动 Mock（等后端 B 的接口全写完了，直接注释掉下面这一行即可切换）
setupMock(request)

request.interceptors.request.use(
  (config) => config,
  (error) => Promise.reject(error)
)

// 统一的业务错误码字典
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
    
    // 🔴 新增：判断业务码是否成功（code 存在且不等于 0）
    if (res.code !== undefined && res.code !== 0) {
      const errorMsg = errorMap[res.code] || res.message || res.msg || '请求失败'
      ElMessage.error(errorMsg)
      return Promise.reject(new Error(errorMsg))
    }
    
    return res // 保留你原来的逻辑，直接返回 response.data
  },
  (error) => {
    // 处理 HTTP 层面的错误（或者我们 Mock 主动 reject 的错误）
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
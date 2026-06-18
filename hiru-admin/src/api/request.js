import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'

const request = axios.create({
  baseURL: '',
  timeout: 10000
})

// 请求拦截器
request.interceptors.request.use(config => {
  const token = localStorage.getItem('token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// 响应拦截器
request.interceptors.response.use(response => {
  const res = response.data
  if (res.code !== 0 && res.code !== 200) {
    ElMessage.error(res.message || res.msg || '请求失败')
    return Promise.reject(new Error(res.message || res.msg || '请求失败'))
  }
  return res
}, error => {
  if (error.response) {
    const status = error.response.status
    if (status === 401) {
      localStorage.removeItem('token')
      router.push('/login')
      return Promise.reject(error)
    }
    const res = error.response.data
    ElMessage.error(res?.message || `请求错误 (${status})`)
  } else {
    ElMessage.error('网络连接失败，请检查网络')
  }
  return Promise.reject(error)
})

export default request

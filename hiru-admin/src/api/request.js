import axios from 'axios'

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
  console.error('request error:', error)
  ElMessage.error(error.message || '网络错误')
  return Promise.reject(error)
})

export default request

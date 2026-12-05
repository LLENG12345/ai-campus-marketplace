import axios from 'axios'
import { ElMessage } from 'element-plus'

export const http = axios.create({ baseURL: '/api', withCredentials: true, timeout: 15000 })
let csrf = null
let csrfRequest = null
let csrfEpoch = 0

export function clearCsrf() {
  csrf = null
  csrfRequest = null
  csrfEpoch++
}

async function ensureCsrf(silent = false) {
  if (csrf) return csrf
  if (!csrfRequest) {
    const epoch = csrfEpoch
    const request = http
      .get('/auth/csrf', { silent })
      .then((result) => {
        if (epoch === csrfEpoch) csrf = result
        return result
      })
      .finally(() => {
        if (csrfRequest === request) csrfRequest = null
      })
    csrfRequest = request
  }
  return csrfRequest
}

http.interceptors.request.use(async (config) => {
  if (!['get', 'head', 'options'].includes(config.method)) {
    const token = await ensureCsrf(Boolean(config.silent))
    config.headers[token.headerName] = token.token
  }
  return config
})

http.interceptors.response.use(
  ({ data }) => data.data,
  (error) => {
    const status = error.response?.status
    const message =
      error.response?.data?.message ||
      (error.code === 'ECONNABORTED' ? '请求超时，请重试' : '无法连接服务器，请稍后重试')
    error.userMessage = message
    if (status === 401) {
      clearCsrf()
      if (error.config?.url !== '/auth/login') {
        window.dispatchEvent(new Event('auth-expired'))
      }
    }
    if (status === 403) clearCsrf()
    if (!error.config?.silent) ElMessage.error(message)
    return Promise.reject(error)
  },
)

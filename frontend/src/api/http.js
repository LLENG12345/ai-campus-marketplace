import axios from 'axios'
import { ElMessage } from 'element-plus'

export const http = axios.create({ baseURL: '/api', withCredentials: true, timeout: 15000 })
let csrf = null
let csrfRequest = null
export function clearCsrf() {
  csrf = null
}

async function ensureCsrf() {
  if (csrf) return csrf
  csrfRequest ??= http
    .get('/auth/csrf')
    .then((result) => (csrf = result))
    .finally(() => {
      csrfRequest = null
    })
  return csrfRequest
}

http.interceptors.request.use(async (config) => {
  if (!['get', 'head', 'options'].includes(config.method)) {
    const token = await ensureCsrf()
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
      window.dispatchEvent(new Event('auth-expired'))
    }
    if (status === 403) clearCsrf()
    if (!error.config?.silent) ElMessage.error(message)
    return Promise.reject(error)
  },
)

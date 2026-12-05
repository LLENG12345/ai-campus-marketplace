import { http } from './http'

/** AI 接口可能持续数十秒（含一次纠错重问），超时放宽到 30s。 */
const aiConfig = { timeout: 30000 }

export const aiApi = {
  status: () => http.get('/ai/status', { silent: true }),
  classify: (data) => http.post('/ai/classify', data, aiConfig),
  describe: (data) => http.post('/ai/describe', data, aiConfig),
  riskCheck: (data) => http.post('/ai/risk-check', data, aiConfig),
}

export const adminAiApi = {
  logs: (params) => http.get('/admin/ai/logs', { params }),
  risks: (params) => http.get('/admin/ai/risks', { params }),
}

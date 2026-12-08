import { http } from './http'

export const reportStatuses = {
  PENDING: '待处理',
  RESOLVED_BLOCKED: '已处置（违规下架）',
  DISMISSED: '已驳回',
}

export const reportsApi = {
  create: (productId, reason) => http.post(`/products/${productId}/reports`, { reason }),
}

export const adminReportsApi = {
  list: (params) => http.get('/admin/reports', { params }),
  handle: (id, decision, note) => http.post(`/admin/reports/${id}/handle`, { decision, note }),
}

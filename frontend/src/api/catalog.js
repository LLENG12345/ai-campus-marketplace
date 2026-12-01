import { http } from './http'

export const conditions = { NEW: '全新', LIKE_NEW: '几乎全新', GOOD: '轻微使用痕迹', USED: '明显使用痕迹' }
export const statuses = { DRAFT: '草稿', ON_SALE: '已上架', RESERVED: '交易中', SOLD: '已售出', OFF_SHELF: '已下架', BLOCKED: '违规下架' }
export const editable = (status) => ['DRAFT', 'ON_SALE', 'OFF_SHELF'].includes(status)
export const money = (value) => Number(value).toFixed(2)
export const catalogApi = {
  categories: () => http.get('/categories'),
  list: (params) => http.get('/products', { params }),
  detail: (id) => http.get(`/products/${id}`),
  mine: (params) => http.get('/users/me/products', { params }),
  create: (data) => http.post('/products', data),
  edit: (id, data) => http.put(`/products/${id}`, data),
  publish: (id) => http.post(`/products/${id}/publish`),
  off: (id) => http.post(`/products/${id}/off-shelf`),
  delete: (id) => http.delete(`/products/${id}`),
}
export const fileApi = {
  upload: (file) => { const data = new FormData(); data.append('file', file); return http.post('/files', data) },
  delete: (id) => http.delete(`/files/${id}`, { silent: true }),
  avatar: (fileId) => http.put('/users/me/avatar', { fileId }),
}
export const catalogAdminApi = {
  categories: () => http.get('/admin/categories'),
  saveCategory: (id, data) => id ? http.put(`/admin/categories/${id}`, data) : http.post('/admin/categories', data),
  products: (params) => http.get('/admin/products', { params }),
  block: (id, reason) => http.post(`/admin/products/${id}/block`, { reason }),
}

import { http } from './http'
export const tradeStatuses = { PENDING: '待确认', ACCEPTED: '已接受', REJECTED: '已拒绝', CANCELLED: '已取消', COMPLETED: '已完成' }
export const tradeReasons = {
  APPLIED: '买家申请', ACCEPTED_BY_SELLER: '卖家接受', REJECTED_BY_SELLER: '卖家拒绝',
  CANCELLED_BY_BUYER: '买家取消', CANCELLED_BY_SELLER: '卖家取消',
  OTHER_APPLICATION_ACCEPTED: '其他申请已被接受', COMPLETED_BY_BUYER: '买家确认完成', PRODUCT_BLOCKED: '商品违规处置',
}
export const tradesApi = {
  apply: (id, buyerNote) => http.post(`/products/${id}/trades`, { buyerNote }),
  purchases: (params) => http.get('/users/me/purchases', { params }),
  sales: (params) => http.get('/users/me/sales', { params }),
  detail: (id) => http.get(`/trades/${id}`),
  accept: (id) => http.post(`/trades/${id}/accept`),
  reject: (id, reason) => http.post(`/trades/${id}/reject`, { reason }),
  cancel: (id, reason) => http.post(`/trades/${id}/cancel`, { reason }),
  complete: (id) => http.post(`/trades/${id}/complete`),
  conversation: (id) => http.post(`/trades/${id}/conversation`),
}
export const adminTradesApi = {
  list: (params) => http.get('/admin/trades', { params }),
  detail: (id) => http.get(`/admin/trades/${id}`),
}

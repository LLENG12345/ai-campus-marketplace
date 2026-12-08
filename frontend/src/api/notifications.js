import { http } from './http'

export const notificationTypes = {
  TRADE_APPLIED: '交易申请',
  TRADE_ACCEPTED: '交易被接受',
  TRADE_REJECTED: '交易被拒绝',
  TRADE_CANCELLED: '交易已取消',
  TRADE_COMPLETED: '交易已完成',
  SYSTEM: '系统通知',
}

export const notificationsApi = {
  list: (params) => http.get('/notifications', { params }),
  unread: () => http.get('/notifications/unread-count', { silent: true }),
  markRead: (id) => http.put(`/notifications/${id}/read`),
  markAllRead: () => http.put('/notifications/read-all'),
}

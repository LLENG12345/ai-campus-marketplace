import { http } from './http'

const root = '/private-messages'
export const messagesApi = {
  unread: () => http.get(`${root}/unread-count`, { silent: true }),
  inbox: (params) => http.get(`${root}/conversations`, { params, silent: true }),
  open: (productId) => http.post(`${root}/conversations`, { productId }),
  detail: (id) => http.get(`${root}/conversations/${id}`, { silent: true }),
  history: (id, params) => http.get(`${root}/conversations/${id}/messages`, { params, silent: true }),
  send: (id, data) => http.post(`${root}/conversations/${id}/messages`, data, { silent: true }),
  read: (id, throughId) => http.post(`${root}/conversations/${id}/read`, { throughId }, { silent: true }),
}

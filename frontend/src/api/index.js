import { http } from './http'
export const authApi = {
  register: (data) => http.post('/auth/register', data),
  login: (data) => http.post('/auth/login', data),
  logout: () => http.post('/auth/logout'),
  me: () => http.get('/auth/me', { silent: true }),
}
export const userApi = {
  update: (data) => http.patch('/users/me', data),
  password: (data) => http.put('/users/me/password', data),
}
export const adminApi = {
  users: (params) => http.get('/admin/users', { params }),
  status: (id, data) => http.patch(`/admin/users/${id}/status`, data),
  logs: (params) => http.get('/admin/operation-logs', { params }),
}

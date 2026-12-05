import { http } from './http'

export const favoritesApi = {
  state: (id) => http.get(`/products/${id}/favorite`),
  add: (id) => http.put(`/products/${id}/favorite`),
  remove: (id) => http.delete(`/products/${id}/favorite`),
  mine: (params) => http.get('/users/me/favorites', { params }),
}

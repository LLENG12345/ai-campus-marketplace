import { ref } from 'vue'
import { defineStore } from 'pinia'
import { useAuthStore } from './auth'
import { notificationsApi } from '@/api/notifications'

export const useNotificationsStore = defineStore('notifications', () => {
  const unread = ref(0)
  let epoch = 0
  let pending = null
  function reset() { epoch++; unread.value = 0; pending = null }
  async function refresh(force = false) {
    const auth = useAuthStore()
    if (!auth.user) { reset(); return }
    if (pending && !force) return pending
    const version = force ? ++epoch : epoch
    const userId = auth.user.id
    const request = notificationsApi.unread().then((result) => {
      if (version === epoch && auth.user?.id === userId) unread.value = result.count
    }).catch(() => { /* Preserve the last known badge during transient failures. */ })
      .finally(() => { if (pending === request) pending = null })
    pending = request
    return request
  }
  return { unread, reset, refresh }
})

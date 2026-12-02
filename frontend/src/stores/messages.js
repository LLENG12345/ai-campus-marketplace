import { ref } from 'vue'
import { defineStore } from 'pinia'
import { useAuthStore } from './auth'
import { messagesApi } from '@/api/messages'

export const useMessagesStore = defineStore('private-messages', () => {
  const unread = ref(0)
  let epoch = 0
  let pending = null
  function reset() { epoch++; unread.value = 0; pending = null }
  async function refresh() {
    const auth = useAuthStore()
    if (!auth.user) { reset(); return }
    if (pending) return pending
    const version = epoch
    const userId = auth.user.id
    pending = messagesApi.unread().then((result) => {
      if (version === epoch && auth.user?.id === userId) unread.value = result.count
    }).catch(() => { /* Preserve the last known badge during transient failures. */ })
      .finally(() => { if (version === epoch) pending = null })
    return pending
  }
  return { unread, reset, refresh }
})

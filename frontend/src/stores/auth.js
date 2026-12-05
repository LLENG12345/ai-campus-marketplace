import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api'
import { clearCsrf } from '@/api/http'

export const useAuthStore = defineStore('auth', () => {
  const user = ref(null)
  const initialized = ref(false)
  let restoring = null
  const isAdmin = computed(() => user.value?.role === 'ADMIN')
  function clear() {
    user.value = null
    clearCsrf()
  }
  window.addEventListener('auth-expired', clear)

  async function restore() {
    if (initialized.value) return
    restoring ??= authApi
      .me()
      .then((data) => {
        user.value = data
        initialized.value = true
      })
      .catch((error) => {
        if (error.response?.status !== 401) throw error
        clear()
        initialized.value = true
      })
      .finally(() => {
        restoring = null
      })
    return restoring
  }
  async function login(data) {
    user.value = await authApi.login(data)
    initialized.value = true
    clearCsrf()
  }
  async function logout() {
    try {
      await authApi.logout({ silent: true })
    } catch (error) {
      if (error.response?.status === 403) {
        clearCsrf()
        try {
          await authApi.logout({ silent: true })
        } catch (retryError) {
          if (![401, 403].includes(retryError.response?.status)) {
            ElMessage.error(retryError.userMessage || '退出登录失败，请稍后重试')
            throw retryError
          }
        }
      } else if (error.response?.status !== 401) {
        ElMessage.error(error.userMessage || '退出登录失败，请稍后重试')
        throw error
      }
    }
    clear()
  }
  return { user, isAdmin, initialized, restore, login, logout, clear }
})

<script setup>
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useMessagesStore } from '@/stores/messages'
import CampusIcon from '@/components/CampusIcon.vue'
const auth = useAuthStore()
const messages = useMessagesStore()
let messageTimer
function refreshUnread() {
  if (document.visibilityState === 'visible' && auth.user) messages.refresh()
}
watch(() => auth.user?.id, () => { messages.reset(); refreshUnread() }, { immediate: true })
onMounted(() => {
  messageTimer = window.setInterval(refreshUnread, 5000)
  document.addEventListener('visibilitychange', refreshUnread)
  window.addEventListener('focus', refreshUnread)
})
onUnmounted(() => {
  clearInterval(messageTimer)
  document.removeEventListener('visibilitychange', refreshUnread)
  window.removeEventListener('focus', refreshUnread)
})
const router = useRouter()
const leaving = ref(false)
async function logout() {
  if (leaving.value) return
  leaving.value = true
  try {
    await auth.logout()
    await router.push('/')
  } catch {
    /* The request layer shows the error. */
  } finally {
    leaving.value = false
  }
}
</script>
<template>
  <header class="site-header">
    <div class="shell header-inner">
      <RouterLink class="brand" to="/"><CampusIcon name="leaf" /><span>校园闲置 / CAMPUS</span></RouterLink>
      <nav class="nav" aria-label="主导航">
        <RouterLink to="/">首页</RouterLink>
        <RouterLink to="/products">全部商品</RouterLink>
        <RouterLink to="/products/new">发布闲置</RouterLink>
        <template v-if="auth.user">
          <RouterLink class="private-message-entry" to="/messages" :aria-label="messages.unread ? '私信，有未读消息' : '私信'">
            私信<span v-if="messages.unread > 0" class="unread-dot" aria-hidden="true"></span>
          </RouterLink>
          <RouterLink to="/my/products">我的发布</RouterLink>
          <RouterLink to="/profile">个人中心</RouterLink>
          <RouterLink v-if="auth.isAdmin" to="/admin/users">管理后台</RouterLink>
          <el-button class="logout-button" :loading="leaving" @click="logout">退出登录</el-button>
        </template>
        <template v-else>
          <RouterLink to="/login">登录</RouterLink>
          <RouterLink to="/register">注册账号</RouterLink>
        </template>
      </nav>
    </div>
  </header>
  <main class="shell">
    <slot><RouterView /></slot>
  </main>
  <footer class="site-footer">让闲置流动，让校园生活更轻盈。 · 软件体系结构课程项目</footer>
</template>

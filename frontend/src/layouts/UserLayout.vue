<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
const auth = useAuthStore()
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
      <RouterLink class="brand" to="/">校园闲置 / CAMPUS</RouterLink>
      <nav class="nav" aria-label="主导航">
        <RouterLink to="/">首页</RouterLink>
        <RouterLink to="/products">全部商品</RouterLink>
        <RouterLink to="/products/new">发布闲置</RouterLink>
        <template v-if="auth.user">
          <RouterLink to="/my/products">我的发布</RouterLink>
          <RouterLink to="/profile">个人中心</RouterLink>
          <RouterLink v-if="auth.isAdmin" to="/admin/users">管理后台</RouterLink>
          <el-button :loading="leaving" @click="logout">退出登录</el-button>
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

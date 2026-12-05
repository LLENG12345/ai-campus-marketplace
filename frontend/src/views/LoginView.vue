<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const form = ref()
const input = reactive({ username: '', password: '' })
const busy = ref(false)
const error = ref('')
const rules = {
  username: [{ required: true, whitespace: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, whitespace: true, message: '请输入密码', trigger: 'blur' }],
}
function safeRedirect() {
  const raw = Array.isArray(route.query.redirect) ? route.query.redirect[0] : route.query.redirect
  if (typeof raw === 'string' && raw.startsWith('/') && !raw.startsWith('//') && !/^\/(login|register)(\?|$)/.test(raw)) {
    return raw
  }
  return '/'
}
async function submit() {
  if (busy.value || !(await form.value.validate().catch(() => false))) return
  busy.value = true
  error.value = ''
  try {
    await auth.login(input)
    await router.replace(safeRedirect())
  } catch (err) {
    error.value = err.userMessage
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <el-card class="auth-card" shadow="never">
    <p class="eyebrow">欢迎回来</p>
    <h1>登录校园闲置</h1>
    <p class="muted">普通用户与管理员使用同一登录入口。</p>
    <el-alert v-if="error" :title="error" type="error" :closable="false" class="error-message" />
    <el-form ref="form" :model="input" :rules="rules" label-position="top" @submit.prevent="submit">
      <el-form-item label="用户名" prop="username">
        <el-input v-model="input.username" autocomplete="username" maxlength="32" />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input
          v-model="input.password"
          type="password"
          autocomplete="current-password"
          show-password
          maxlength="72"
        />
      </el-form-item>
      <el-button type="primary" native-type="submit" :loading="busy" class="full-width">
        登录
      </el-button>
    </el-form>
    <p class="section-gap muted">
      还没有账号？
      <RouterLink to="/register">立即注册</RouterLink>
    </p>
  </el-card>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api'
const router = useRouter()
const form = ref()
const busy = ref(false)
const error = ref('')
const input = reactive({ username: '', email: '', nickname: '', password: '', confirm: '' })
const rules = {
  username: [
    {
      required: true,
      pattern: /^[A-Za-z0-9_]{3,32}$/,
      message: '请输入 3～32 位字母、数字或下划线',
      trigger: 'blur',
    },
  ],
  email: [
    { required: true, type: 'email', message: '请输入有效邮箱', trigger: 'blur' },
    { max: 254, message: '邮箱最多 254 个字符' },
  ],
  nickname: [
    { required: true, whitespace: true, max: 40, message: '请输入 1～40 字昵称', trigger: 'blur' },
  ],
  password: [
    {
      required: true,
      pattern: /^[\x21-\x7E]{8,72}$/,
      message: '请输入 8～72 位非空格 ASCII 字符',
      trigger: 'blur',
    },
  ],
  confirm: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (_, value, done) =>
        done(value === input.password ? undefined : new Error('两次输入的密码不一致')),
      trigger: 'blur',
    },
  ],
}
async function submit() {
  if (busy.value || !(await form.value.validate().catch(() => false))) return
  busy.value = true
  error.value = ''
  try {
    const { confirm, ...data } = input
    await authApi.register(data)
    ElMessage.success('注册成功，请登录')
    await router.push('/login')
  } catch (err) {
    error.value = err.userMessage
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <el-card class="auth-card" shadow="never">
    <p class="eyebrow">加入校园闲置</p>
    <h1>创建你的账号</h1>
    <el-alert v-if="error" :title="error" type="error" :closable="false" class="error-message" />
    <el-form ref="form" :model="input" :rules="rules" label-position="top" @submit.prevent="submit">
      <el-form-item label="用户名" prop="username">
        <el-input v-model="input.username" autocomplete="username" maxlength="32" />
      </el-form-item>
      <el-form-item label="邮箱" prop="email">
        <el-input v-model="input.email" type="email" autocomplete="email" maxlength="254" />
      </el-form-item>
      <el-form-item label="昵称" prop="nickname">
        <el-input v-model="input.nickname" autocomplete="nickname" maxlength="40" />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input
          v-model="input.password"
          type="password"
          autocomplete="new-password"
          show-password
          maxlength="72"
        />
      </el-form-item>
      <el-form-item label="确认密码" prop="confirm">
        <el-input
          v-model="input.confirm"
          type="password"
          autocomplete="new-password"
          show-password
          maxlength="72"
        />
      </el-form-item>
      <el-button type="primary" native-type="submit" :loading="busy" class="full-width">
        注册账号
      </el-button>
    </el-form>
    <p class="section-gap muted">
      已有账号？
      <RouterLink to="/login">前往登录</RouterLink>
    </p>
  </el-card>
</template>

<script setup>
import { reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { userApi } from '@/api'
import AvatarPicker from '@/components/AvatarPicker.vue'
const auth = useAuthStore()
const router = useRouter()
const profileForm = ref()
const passwordForm = ref()
const saving = ref(false)
const changing = ref(false)
const profileError = ref('')
const passwordError = ref('')
const profile = reactive({
  nickname: auth.user?.nickname || '',
  school: auth.user?.school || '',
  contact: auth.user?.contact || '',
})
watch(
  () => auth.user,
  (user) => {
    if (!user) return
    profile.nickname = user.nickname || ''
    profile.school = user.school || ''
    profile.contact = user.contact || ''
  },
)
const password = reactive({ oldPassword: '', newPassword: '', confirm: '' })
const profileRules = {
  nickname: [
    { required: true, whitespace: true, max: 40, message: '请输入 1～40 字昵称', trigger: 'blur' },
  ],
  school: [{ max: 100, message: '学校最多 100 个字符', trigger: 'blur' }],
  contact: [{ max: 100, message: '联系方式最多 100 个字符', trigger: 'blur' }],
}
const passwordRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    {
      required: true,
      pattern: /^[\x21-\x7E]{8,72}$/,
      message: '请输入 8～72 位非空格 ASCII 字符',
      trigger: 'blur',
    },
  ],
  confirm: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_, value, done) =>
        done(value === password.newPassword ? undefined : new Error('两次输入的密码不一致')),
      trigger: 'blur',
    },
  ],
}
async function save() {
  if (saving.value || !(await profileForm.value.validate().catch(() => false))) return
  saving.value = true
  profileError.value = ''
  try {
    auth.user = await userApi.update(profile)
    ElMessage.success('个人资料已保存')
  } catch (error) {
    profileError.value = error.userMessage
  } finally {
    saving.value = false
  }
}
async function changePassword() {
  if (changing.value || !(await passwordForm.value.validate().catch(() => false))) return
  changing.value = true
  passwordError.value = ''
  try {
    await userApi.password({ oldPassword: password.oldPassword, newPassword: password.newPassword })
    auth.clear()
    ElMessage.success('密码已修改，请重新登录')
    await router.push('/login')
  } catch (error) {
    passwordError.value = error.userMessage
  } finally {
    changing.value = false
  }
}
</script>
<template>
  <div class="page-heading">
    <div>
      <p class="eyebrow">我的校园账号</p>
      <h1>个人中心</h1>
      <span class="muted">你好，{{ auth.user?.nickname }}。在这里维护你的资料和账号安全。</span>
    </div>
    <el-tag>{{ auth.isAdmin ? '管理员' : '普通用户' }}</el-tag>
  </div>
  <div class="profile-grid">
    <el-card shadow="never">
      <template #header><strong>个人资料</strong></template>
      <AvatarPicker />
      <p class="muted">
        用户名：{{ auth.user?.username }}
        <br />
        邮箱：{{ auth.user?.email }}
      </p>
      <el-alert
        v-if="profileError"
        :title="profileError"
        type="error"
        :closable="false"
        class="error-message"
      />
      <el-form
        ref="profileForm"
        :model="profile"
        :rules="profileRules"
        label-position="top"
        @submit.prevent="save"
      >
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="profile.nickname" maxlength="40" />
        </el-form-item>
        <el-form-item label="学校" prop="school">
          <el-input v-model="profile.school" maxlength="100" placeholder="填写学校信息（选填）" />
        </el-form-item>
        <el-form-item label="联系方式" prop="contact">
          <el-input
            v-model="profile.contact"
            maxlength="100"
            placeholder="此处信息不会默认向其他普通用户公开"
          />
        </el-form-item>
        <el-button type="primary" native-type="submit" :loading="saving">保存资料</el-button>
      </el-form>
    </el-card>
    <el-card shadow="never">
      <template #header><strong>修改密码</strong></template>
      <p class="muted">修改成功后，所有设备的旧会话都将失效。</p>
      <el-alert
        v-if="passwordError"
        :title="passwordError"
        type="error"
        :closable="false"
        class="error-message"
      />
      <el-form
        ref="passwordForm"
        :model="password"
        :rules="passwordRules"
        label-position="top"
        @submit.prevent="changePassword"
      >
        <el-form-item label="原密码" prop="oldPassword">
          <el-input
            v-model="password.oldPassword"
            type="password"
            autocomplete="current-password"
            show-password
            maxlength="72"
          />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input
            v-model="password.newPassword"
            type="password"
            autocomplete="new-password"
            show-password
            maxlength="72"
          />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirm">
          <el-input
            v-model="password.confirm"
            type="password"
            autocomplete="new-password"
            show-password
            maxlength="72"
          />
        </el-form-item>
        <el-button native-type="submit" :loading="changing">修改密码并重新登录</el-button>
      </el-form>
    </el-card>
  </div>
  <el-card shadow="never" class="section-gap">
    <h2>我的校园生活</h2>
    <div class="actions">
      <RouterLink class="primary-link" to="/my/products">我的发布</RouterLink>
      <RouterLink class="primary-link" to="/my/favorites">我的收藏</RouterLink>
      <RouterLink class="primary-link" to="/my/purchases">我的购买</RouterLink>
      <RouterLink class="primary-link" to="/my/sales">我的出售与收到申请</RouterLink>
    </div>
    <p class="muted section-gap">在购买和出售记录中跟进交易进度。</p>
  </el-card>
</template>

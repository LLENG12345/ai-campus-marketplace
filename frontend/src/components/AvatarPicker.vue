<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fileApi } from '@/api/catalog'
import { useAuthStore } from '@/stores/auth'
const auth = useAuthStore(); const busy = ref(false)
async function change(event) {
  const file = event.target.files[0]; event.target.value = ''
  if (!file || busy.value) return
  if (!['image/png', 'image/jpeg'].includes(file.type) || file.size > 5 * 1024 * 1024) return ElMessage.warning('请选择不超过 5MB 的 PNG 或 JPEG 图片')
  busy.value = true
  let uploaded = null
  try {
    const old = auth.user?.avatarFileId; uploaded = await fileApi.upload(file)
    auth.user = await fileApi.avatar(uploaded.id)
    if (old) await fileApi.delete(old).catch(() => {})
    ElMessage.success('头像已更新')
  } catch { if (uploaded) await fileApi.delete(uploaded.id).catch(() => {}) }
  finally { busy.value = false }
}
async function clear() {
  if (busy.value) return
  busy.value = true
  try { const old = auth.user?.avatarFileId; auth.user = await fileApi.avatar(null); if (old) await fileApi.delete(old).catch(() => {}); ElMessage.success('头像已移除') }
  catch { /* request layer reports errors */ }
  finally { busy.value = false }
}
</script>
<template>
  <div class="avatar-picker"><el-avatar :size="72" :src="auth.user?.avatarUrl || ''">{{ auth.user?.nickname?.slice(0, 1) }}</el-avatar><div><label class="upload-label">{{ busy ? '正在保存…' : '上传头像' }}<input type="file" accept="image/png,image/jpeg" :disabled="busy" @change="change" aria-label="上传头像" /></label><el-button v-if="auth.user?.avatarFileId" :disabled="busy" @click="clear">移除头像</el-button><p class="muted small">PNG / JPEG，最大 5MB</p></div></div>
</template>

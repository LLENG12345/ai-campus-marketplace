<script setup>
import { onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { favoritesApi } from '@/api/favorites'
const props = defineProps({ productId: { type: Number, required: true }, favorited: Boolean, disabled: Boolean })
const emit = defineEmits(['change'])
const auth = useAuthStore(); const router = useRouter(); const route = useRoute()
const selected = ref(auth.user ? props.favorited : false); const busy = ref(false)
let requestId = 0
watch(() => [props.productId, props.favorited, auth.user?.id], () => {
  requestId++
  busy.value = false
  selected.value = auth.user ? props.favorited : false
})
onUnmounted(() => { requestId++ })
async function toggle() {
  if (busy.value || props.disabled) return
  if (!auth.user) { await router.push({ name: 'login', query: { redirect: route.fullPath } }); return }
  const version = ++requestId
  const productId = props.productId; const userId = auth.user.id
  busy.value = true
  try {
    const result = await favoritesApi[selected.value ? 'remove' : 'add'](productId)
    if (version !== requestId || auth.user?.id !== userId || props.productId !== productId) return
    selected.value = result.favorited
    emit('change', result.favorited)
  } catch { /* Shared request layer displays the error; retain the last confirmed state. */ }
  finally { if (version === requestId) busy.value = false }
}
</script>
<template>
  <el-button :type="selected ? 'primary' : 'default'" plain :loading="busy" :disabled="disabled" :aria-pressed="selected" @click.stop.prevent="toggle">
    {{ selected ? '已收藏 · 取消' : '收藏' }}
  </el-button>
</template>

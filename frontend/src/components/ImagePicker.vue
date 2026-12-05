<script setup>
import { onUnmounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fileApi } from '@/api/catalog'
const props = defineProps({ modelValue: { type: Array, default: () => [] } })
const emit = defineEmits(['update:modelValue', 'busy'])
const busy = ref(false)
const uploaded = new Set()
let active = true
onUnmounted(() => { active = false })
async function upload(event) {
  const files = [...event.target.files]
  event.target.value = ''
  if (busy.value || !files.length) return
  if (props.modelValue.length + files.length > 9) return ElMessage.warning('每件商品最多添加 9 张图片')
  busy.value = true; emit('busy', true)
  let next = [...props.modelValue]
  try {
    for (const file of files) {
      if (!active) return
      if (!['image/png', 'image/jpeg'].includes(file.type) || file.size > 5 * 1024 * 1024) {
        ElMessage.warning('请选择不超过 5MB 的 PNG 或 JPEG 图片'); continue
      }
      const result = await fileApi.upload(file)
      if (!active) return
      uploaded.add(result.id); next.push(result); emit('update:modelValue', [...next])
    }
  } catch { /* request layer reports errors; successful uploads remain available */ }
  finally { if (active) { busy.value = false; emit('busy', false) } }
}
async function remove(index) {
  const item = props.modelValue[index]
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
  if (uploaded.has(item.id)) await fileApi.delete(item.id).catch(() => {})
}
function move(index, direction) {
  const next = [...props.modelValue]; const target = index + direction
  ;[next[index], next[target]] = [next[target], next[index]]
  emit('update:modelValue', next)
}
</script>
<template>
  <div class="image-picker">
    <p class="muted small">最多 9 张 PNG / JPEG，每张不超过 5MB。第一张为商品封面。</p>
    <div class="image-picker-grid">
      <div v-for="(image, index) in modelValue" :key="image.id" class="image-tile">
        <el-image :src="image.url" :preview-src-list="modelValue.map(i => i.url)" :initial-index="index" fit="cover" />
        <span v-if="index === 0" class="cover-label">封面</span>
        <div class="actions">
          <el-button size="small" :disabled="busy || index === 0" @click="move(index, -1)">前移</el-button>
          <el-button size="small" :disabled="busy || index === modelValue.length - 1" @click="move(index, 1)">后移</el-button>
          <el-button size="small" :disabled="busy" @click="remove(index)">移除</el-button>
        </div>
      </div>
    </div>
    <label class="upload-label" v-if="modelValue.length < 9">
      {{ busy ? '正在上传…' : '添加商品图片' }}
      <input type="file" accept="image/png,image/jpeg" multiple :disabled="busy" @change="upload" aria-label="添加商品图片" />
    </label>
  </div>
</template>

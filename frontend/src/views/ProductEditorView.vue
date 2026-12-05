<script setup>
import { onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { catalogApi, conditions, fileApi, editable } from '@/api/catalog'
import { useAuthStore } from '@/stores/auth'
import ImagePicker from '@/components/ImagePicker.vue'
import ProductAiAssistant from '@/components/ProductAiAssistant.vue'
const route = useRoute(); const router = useRouter(); const auth = useAuthStore()
const id = ref(route.params.id || null); const loading = ref(false); const saving = ref(false); const uploading = ref(false)
const error = ref(''); const categories = ref([]); const originalImages = ref([])
const unavailableTitle = ref(''); const unavailableSubTitle = ref('')
const formRef = ref(); const aiAssistant = ref()
const form = reactive({ title: '', description: '', categoryId: null, price: 0, originalPrice: null, condition: 'GOOD', location: '', images: [] })
const rules = {
  title: [{ required: true, whitespace: true, max: 100, message: '请输入 1～100 字标题', trigger: 'blur' }],
  description: [{ required: true, whitespace: true, max: 5000, message: '请介绍物品情况，最多 5000 字', trigger: 'blur' }],
  categoryId: [{ required: true, message: '请选择分类', trigger: 'change' }],
  price: [{ required: true, type: 'number', min: 0, max: 99999999.99, message: '请输入合法售价', trigger: 'change' }],
  location: [{ required: true, whitespace: true, max: 100, message: '请填写交接地点，最多 100 字', trigger: 'blur' }],
}
let request = 0
async function load() {
  const activeRequest = ++request; const productId = id.value
  loading.value = true; saving.value = false; error.value = ''; unavailableTitle.value = ''; unavailableSubTitle.value = ''
  try {
    const result = await catalogApi.categories()
    if (activeRequest !== request) return
    categories.value = result
    if (productId) {
      const p = await catalogApi.detail(productId)
      if (activeRequest !== request) return
      if (p.seller.id !== auth.user?.id) {
        unavailableTitle.value = '无权编辑此商品'
        unavailableSubTitle.value = '只能编辑自己发布的商品'
        return
      }
      if (!editable(p.status)) {
        unavailableTitle.value = '当前状态不能编辑'
        unavailableSubTitle.value = '交易中、已售出或违规商品暂不支持编辑'
        return
      }
      Object.assign(form, { title: p.title, description: p.description, categoryId: p.categoryId, price: Number(p.price), originalPrice: p.originalPrice == null ? null : Number(p.originalPrice), condition: p.condition, location: p.location, images: p.images })
      originalImages.value = [...p.images]
      if (!p.categoryEnabled) categories.value.push({ id: p.categoryId, name: `${p.categoryName}（已停用）`, enabled: false })
    }
  } catch (e) { if (activeRequest === request) error.value = e.userMessage || '无法加载商品' }
  finally { if (activeRequest === request) loading.value = false }
}
async function save(publish) {
  if (saving.value || loading.value || uploading.value) return
  const activeRequest = request; const productId = id.value
  if (!(await formRef.value.validate().catch(() => false)) || activeRequest !== request || saving.value) return
  if (publish && !form.images.length) return ElMessage.warning('上架前请至少添加一张商品图片')
  saving.value = true; error.value = ''
  try {
    const data = { title: form.title, description: form.description, categoryId: form.categoryId, price: form.price, originalPrice: Number.isFinite(form.originalPrice) ? form.originalPrice : null, condition: form.condition, location: form.location, imageIds: form.images.map(i => i.id) }
    // D9 软拦截：上架前先让 AI 复核当前内容，高风险时必须二次确认。
    // 新建商品先落为草稿再复核，使高风险记录带上 productId，管理端才能复核到它。
    let created = null
    if (publish && aiAssistant.value?.available) {
      let reviewProductId = productId
      if (!reviewProductId) {
        created = await catalogApi.create(data)
        if (activeRequest !== request) return
        id.value = created.id
        reviewProductId = created.id
      }
      const risk = await aiAssistant.value.ensureRisk({ force: true, productId: reviewProductId })
      if (activeRequest !== request) return
      if (risk?.level === 'HIGH') {
        const reasons = (risk.reasons || []).join('；') || '未给出具体原因'
        try {
          await ElMessageBox.confirm(`AI 检测到高风险内容：${reasons}。可以继续上架，但建议先修改。`, '内容风险提醒', { type: 'warning', confirmButtonText: '仍然上架', cancelButtonText: '返回修改' })
        } catch {
          ElMessage.info(created ? '已保存为草稿，未上架' : '已返回修改，商品未上架')
          return
        }
      }
    }
    const result = created ?? (productId ? await catalogApi.edit(productId, data) : await catalogApi.create(data))
    if (activeRequest !== request) return
    id.value = result.id
    // Only delete detached files after the product update succeeds.
    await Promise.allSettled(originalImages.value.filter(i => !data.imageIds.includes(i.id)).map(i => fileApi.delete(i.id)))
    if (activeRequest !== request) return
    originalImages.value = [...form.images]
    if (publish && result.status !== 'ON_SALE') await catalogApi.publish(result.id)
    if (activeRequest !== request) return
    ElMessage.success(publish ? '商品已上架' : '商品已保存')
    await router.push(publish ? `/products/${result.id}` : '/my/products')
  } catch (e) { if (activeRequest === request) error.value = `${e.userMessage || '保存失败'}${id.value ? '；已保存的内容可在我的发布中查看。' : ''}` }
  finally { if (activeRequest === request) saving.value = false }
}
watch(() => route.params.id, (value) => {
  id.value = value || null
  uploading.value = false
  originalImages.value = []
  Object.assign(form, { title: '', description: '', categoryId: null, price: 0, originalPrice: null, condition: 'GOOD', location: '', images: [] })
  load()
}, { immediate: true })
onUnmounted(() => { request++ })
</script>
<template>
  <div class="page-heading"><div><p class="eyebrow">分享闲置</p><h1>{{ route.params.id ? '编辑商品' : '发布商品' }}</h1></div><RouterLink to="/my/products">我的发布</RouterLink></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" class="error-message" />
  <el-result v-if="unavailableTitle" icon="warning" :title="unavailableTitle" :sub-title="unavailableSubTitle"><template #extra><RouterLink to="/my/products">返回我的发布</RouterLink></template></el-result>
  <el-card v-else v-loading="loading" shadow="never" class="editor-card">
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="save(false)">
      <el-form-item label="商品图片"><ImagePicker :key="route.params.id || 'new'" v-model="form.images" @busy="uploading = $event" /></el-form-item>
      <el-form-item label="商品标题" prop="title"><el-input v-model="form.title" maxlength="100" show-word-limit placeholder="例如：便携阅读灯，功能完好" /></el-form-item>
      <div class="form-grid">
        <el-form-item label="商品分类" prop="categoryId"><el-select v-model="form.categoryId" placeholder="选择分类"><el-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" :disabled="c.enabled === false" /></el-select></el-form-item>
        <el-form-item label="商品成色"><el-select v-model="form.condition"><el-option v-for="(label, value) in conditions" :key="value" :value="value" :label="label" /></el-select></el-form-item>
        <el-form-item label="售价（元）" prop="price"><el-input-number v-model="form.price" :min="0" :max="99999999.99" :precision="2" :step="1" /></el-form-item>
        <el-form-item label="原价（选填）"><el-input-number v-model="form.originalPrice" :min="0" :max="99999999.99" :precision="2" placeholder="选填" /></el-form-item>
      </div>
      <el-form-item label="商品描述" prop="description"><el-input v-model="form.description" type="textarea" :rows="7" maxlength="5000" show-word-limit placeholder="介绍使用情况、功能、瑕疵与包含的物品，请如实描述。" /></el-form-item>
      <ProductAiAssistant ref="aiAssistant" :title="form.title" :description="form.description" :condition="form.condition" :price="form.price" :original-price="form.originalPrice" :location="form.location" :product-id="id" :conditions="conditions" :busy="saving || uploading || loading"
        @update:category-id="form.categoryId = $event" @update:description="form.description = $event" />
      <el-form-item label="交接地点" prop="location"><el-input v-model="form.location" maxlength="100" placeholder="例如：校内公共交接点，具体位置可另行约定" /></el-form-item>
      <p class="muted small">请勿在商品标题、描述和图片中公开个人联系方式或其他敏感信息。</p>
      <div class="actions"><el-button native-type="submit" :loading="saving" :disabled="loading || uploading">保存商品</el-button><el-button type="primary" :loading="saving" :disabled="loading || uploading" @click="save(true)">保存并上架</el-button></div>
    </el-form>
  </el-card>
</template>

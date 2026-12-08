<script setup>
import { onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { catalogApi, conditions, statuses, money, editable } from '@/api/catalog'
import { messagesApi } from '@/api/messages'
import FavoriteButton from '@/components/FavoriteButton.vue'
import { tradesApi } from '@/api/trades'
import { reportsApi } from '@/api/reports'
import { ElMessage } from 'element-plus'
const route = useRoute(); const auth = useAuthStore()
const router = useRouter()
const openingMessage = ref(false)
const applying = ref(false); const applyDialog = ref(false); const buyerNote = ref(''); const applyError = ref('')
async function openApplication() {
  if (!auth.user) { await router.push({ name: 'login', query: { redirect: route.fullPath } }); return }
  buyerNote.value = ''; applyError.value = ''; applyDialog.value = true
}
async function apply() {
  if (applying.value || !product.value) return
  const activeRequest = request
  applying.value = true; applyError.value = ''
  try {
    const trade = await tradesApi.apply(product.value.id, buyerNote.value)
    if (activeRequest !== request) return
    applyDialog.value = false; ElMessage.success('购买申请已提交'); await router.push(`/trades/${trade.id}`)
  } catch (e) { if (activeRequest === request) applyError.value = e.userMessage || '申请失败，请重试' }
  finally { if (activeRequest === request) applying.value = false }
}
async function contactSeller() {
  if (openingMessage.value || !product.value) return
  if (!auth.user) {
    await router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  openingMessage.value = true
  const activeRequest = request
  try {
    const conversation = await messagesApi.open(product.value.id)
    if (activeRequest !== request) return
    await router.push(`/messages/${conversation.id}`)
  } catch { /* Shared request layer displays the error. */ }
  finally { if (activeRequest === request) openingMessage.value = false }
}
const reportDialog = ref(false); const reportReason = ref(''); const reportError = ref(''); const reporting = ref(false)
function openReport() {
  if (!auth.user) { router.push({ name: 'login', query: { redirect: route.fullPath } }); return }
  reportReason.value = ''; reportError.value = ''; reportDialog.value = true
}
async function submitReport() {
  if (reporting.value || !product.value) return
  const activeRequest = request
  reporting.value = true; reportError.value = ''
  try {
    await reportsApi.create(product.value.id, reportReason.value)
    if (activeRequest !== request) return
    reportDialog.value = false
    ElMessage.success('举报已提交，感谢你的反馈')
  } catch (e) { if (activeRequest === request) reportError.value = e.userMessage || '举报提交失败' }
  finally { if (activeRequest === request) reporting.value = false }
}
const product = ref(null); const loading = ref(false); const error = ref(''); const selected = ref(0)
let request = 0
async function load() {
  const activeRequest = ++request
  loading.value = true; error.value = ''; product.value = null; selected.value = 0
  applying.value = false; openingMessage.value = false
  applyDialog.value = false; buyerNote.value = ''; applyError.value = ''
  try { const result = await catalogApi.detail(route.params.id); if (activeRequest === request) product.value = result }
  catch (e) { if (activeRequest === request) error.value = e.userMessage || '商品不可见' }
  finally { if (activeRequest === request) loading.value = false }
}
watch(() => route.params.id, load, { immediate: true })
watch(() => auth.user?.id, load)
onUnmounted(() => { request++ })
</script>
<template>
  <div class="page-heading"><RouterLink to="/products">全部商品</RouterLink><el-button @click="load" :loading="loading">刷新状态</el-button></div>
  <el-result v-if="error" icon="info" title="商品暂不可见" :sub-title="error"><template #extra><RouterLink to="/products">继续浏览</RouterLink></template></el-result>
  <div v-loading="loading" class="catalog-area">
    <template v-if="product">
      <div class="detail-grid">
        <div>
          <el-image v-if="product.images.length" class="detail-cover" :src="product.images[selected]?.url" :preview-src-list="product.images.map(i => i.url)" :initial-index="selected" fit="contain" />
          <el-empty v-else description="暂未添加图片" />
          <div class="thumbnails"><button v-for="(image, index) in product.images" :key="image.id" :class="{ active: selected === index }" @click="selected = index" :aria-label="`查看第 ${index + 1} 张图片`"><img :src="image.url" alt="" /></button></div>
        </div>
        <el-card shadow="never">
          <p class="muted">{{ product.categoryName }} · {{ conditions[product.condition] }}</p>
          <h1>{{ product.title }}</h1><p><strong class="price detail-price">¥{{ money(product.price) }}</strong><del v-if="product.originalPrice != null" class="muted original-price">原价 ¥{{ money(product.originalPrice) }}</del></p>
          <el-tag :type="product.status === 'ON_SALE' ? 'success' : 'info'">{{ statuses[product.status] }}</el-tag>
          <div class="section-gap"><FavoriteButton :key="product.id" :product-id="product.id" :favorited="product.favorited" :disabled="!product.favorited && product.status !== 'ON_SALE'" @change="product.favorited = $event" /></div>
          <p class="section-gap">交接地点：{{ product.location }}</p>
          <div class="seller-row"><el-avatar :src="product.seller.avatarUrl || ''">{{ product.seller.nickname.slice(0, 1) }}</el-avatar><span>{{ product.seller.nickname }}</span><el-button v-if="auth.user?.id !== product.seller.id" :loading="openingMessage" @click="contactSeller">私信</el-button></div>
          <p class="muted small">发布于 {{ new Date(product.createdAt).toLocaleString('zh-CN') }}</p>
          <RouterLink v-if="auth.user?.id === product.seller.id && editable(product.status)" :to="`/products/${product.id}/edit`" class="primary-link">编辑商品</RouterLink>
          <el-button v-if="auth.user?.id !== product.seller.id && product.status === 'ON_SALE'" type="primary" @click="openApplication">申请购买</el-button>
          <el-button v-else-if="auth.user?.id !== product.seller.id" disabled>当前商品不可申请</el-button>
          <div v-if="auth.user?.id === product.seller.id" class="section-gap"><RouterLink :to="`/my/sales?productId=${product.id}`">查看收到的购买申请</RouterLink></div>
          <div v-if="auth.user && auth.user.id !== product.seller.id" class="section-gap"><el-button text type="danger" @click="openReport">举报商品</el-button></div>
        </el-card>
      </div>
      <el-card shadow="never" class="section-gap"><h2>物品详情</h2><p class="product-description">{{ product.description }}</p></el-card>
      <p class="muted small section-gap">请如实沟通物品情况，选择公共地点交接，确认物品后再完成线下交易。</p>
    </template>
  </div>
  <el-dialog v-model="applyDialog" title="申请购买" width="min(500px, 94vw)" :close-on-click-modal="!applying" :close-on-press-escape="!applying" :show-close="!applying">
    <p>{{ product?.title }}</p><p class="muted">提交后等待卖家接受。请先通过私信沟通物品情况和线下交接。</p>
    <el-alert v-if="applyError" :title="applyError" type="error" :closable="false" class="error-message" />
    <el-form label-position="top" @submit.prevent="apply"><el-form-item label="购买备注"><el-input v-model="buyerNote" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="选填，介绍购买意向或希望的交接时间" /></el-form-item><el-button native-type="submit" type="primary" :loading="applying">提交购买申请</el-button></el-form>
  </el-dialog>
  <el-dialog v-model="reportDialog" title="举报商品" width="min(480px, 94vw)" :close-on-click-modal="!reporting" :close-on-press-escape="!reporting" :show-close="!reporting">
    <p>{{ product?.title }}</p><p class="muted">举报后管理员会核实处理，处置结果将通过站内通知反馈。</p>
    <el-alert v-if="reportError" :title="reportError" type="error" :closable="false" class="error-message" />
    <el-form label-position="top" @submit.prevent="submitReport"><el-form-item label="举报理由"><el-input v-model="reportReason" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="请描述商品存在的问题，例如虚假信息、违禁品、涉嫌违规交易等" /></el-form-item><el-button native-type="submit" type="danger" :loading="reporting" :disabled="!reportReason.trim()">提交举报</el-button></el-form>
  </el-dialog>
</template>

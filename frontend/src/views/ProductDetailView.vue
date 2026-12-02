<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { catalogApi, conditions, statuses, money, editable } from '@/api/catalog'
import { messagesApi } from '@/api/messages'
const route = useRoute(); const auth = useAuthStore()
const router = useRouter()
const openingMessage = ref(false)
async function contactSeller() {
  if (openingMessage.value || !product.value) return
  if (!auth.user) {
    await router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  openingMessage.value = true
  try {
    const conversation = await messagesApi.open(product.value.id)
    await router.push(`/messages/${conversation.id}`)
  } catch { /* Shared request layer displays the error. */ }
  finally { openingMessage.value = false }
}
const product = ref(null); const loading = ref(false); const error = ref(''); const selected = ref(0)
async function load() {
  loading.value = true; error.value = ''; product.value = null; selected.value = 0
  try { product.value = await catalogApi.detail(route.params.id) }
  catch (e) { error.value = e.userMessage || '商品不可见' }
  finally { loading.value = false }
}
watch(() => route.params.id, load, { immediate: true })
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
          <div class="thumbnails"><button v-for="(image, index) in product.images" :key="image.id" :class="{ active: selected === index }" @click="selected = index" :aria-label="`查看第 ${index + 1} 张图片`"><img :src="image.url" alt="商品缩略图" /></button></div>
        </div>
        <el-card shadow="never">
          <p class="muted">{{ product.categoryName }} · {{ conditions[product.condition] }}</p>
          <h1>{{ product.title }}</h1><p><strong class="price detail-price">¥{{ money(product.price) }}</strong><del v-if="product.originalPrice != null" class="muted original-price">原价 ¥{{ money(product.originalPrice) }}</del></p>
          <el-tag :type="product.status === 'ON_SALE' ? 'success' : 'info'">{{ statuses[product.status] }}</el-tag>
          <p class="section-gap">交接地点：{{ product.location }}</p>
          <div class="seller-row"><el-avatar :src="product.seller.avatarUrl || ''">{{ product.seller.nickname.slice(0, 1) }}</el-avatar><span>{{ product.seller.nickname }}</span><el-button v-if="auth.user?.id !== product.seller.id" :loading="openingMessage" @click="contactSeller">私信</el-button></div>
          <p class="muted small">发布于 {{ new Date(product.createdAt).toLocaleString('zh-CN') }}</p>
          <RouterLink v-if="auth.user?.id === product.seller.id && editable(product.status)" :to="`/products/${product.id}/edit`" class="primary-link">编辑商品</RouterLink>
          <el-button v-else disabled>交易申请暂未开放</el-button>
        </el-card>
      </div>
      <el-card shadow="never" class="section-gap"><h2>物品详情</h2><p class="product-description">{{ product.description }}</p></el-card>
      <p class="muted small section-gap">请如实沟通物品情况，选择公共地点交接，确认物品后再完成线下交易。</p>
    </template>
  </div>
</template>

<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { favoritesApi } from '@/api/favorites'
import ProductCard from '@/components/ProductCard.vue'
const rows = ref([]); const total = ref(0); const page = ref(1)
const loading = ref(false); const removing = ref(null); const error = ref('')
let request = 0
async function load() {
  const id = ++request; loading.value = true; error.value = ''
  try {
    const result = await favoritesApi.mine({ page: page.value, size: 12 })
    if (id !== request) return
    rows.value = result.records; total.value = result.total
    if (!rows.value.length && page.value > 1) {
      const nextPage = Math.max(1, Math.ceil(total.value / 12))
      if (nextPage < page.value) {
        page.value = nextPage
        await load()
      }
    }
  } catch (e) { if (id === request) error.value = e.userMessage || '收藏加载失败' }
  finally { if (id === request) loading.value = false }
}
async function remove(row) {
  if (removing.value != null) return
  removing.value = row.productId
  try { await favoritesApi.remove(row.productId); await load() }
  catch { /* Shared request layer displays the error. */ }
  finally { removing.value = null }
}
onMounted(load)
onUnmounted(() => { request++ })
</script>
<template>
  <div class="page-heading"><div><p class="eyebrow">个人中心</p><h1>我的收藏</h1><p class="muted">按收藏时间排列；售出和下架记录仍会保留。</p></div><div class="actions"><RouterLink to="/products">继续浏览</RouterLink><el-button @click="load" :loading="loading">刷新收藏</el-button></div></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button @click="load">重试</el-button></el-alert>
  <div v-loading="loading" class="catalog-area" aria-live="polite">
    <div v-if="!error && rows.length" class="product-grid">
      <section v-for="row in rows" :key="row.productId" class="favorite-entry">
        <ProductCard v-if="row.product" :product="row.product" :detail-accessible="row.detailAccessible" :show-favorite="false" />
        <el-card v-else shadow="never" class="unavailable-favorite"><el-empty description="商品暂不可用" :image-size="70" /><p class="muted small">该商品暂不展示内容，你仍可取消收藏。</p></el-card>
        <p v-if="row.product && !row.detailAccessible" class="muted small">当前仅展示商品摘要，图片和详情暂不可见。</p>
        <div class="favorite-actions"><span class="muted small">{{ new Date(row.favoritedAt).toLocaleString('zh-CN') }}</span><el-button :loading="removing === row.productId" :disabled="removing != null" @click="remove(row)">取消收藏</el-button></div>
      </section>
    </div>
    <el-empty v-else-if="!loading && !error" description="还没有收藏商品"><RouterLink to="/products">去发现好物</RouterLink></el-empty>
  </div>
  <el-pagination v-if="!error && total > 12" v-model:current-page="page" :total="total" :page-size="12" :disabled="loading" layout="prev, pager, next, total" @current-change="load" />
</template>

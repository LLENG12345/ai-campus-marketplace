<script setup>
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { catalogApi, conditions } from '@/api/catalog'
import { useAuthStore } from '@/stores/auth'
import ProductCard from '@/components/ProductCard.vue'
import CampusIcon from '@/components/CampusIcon.vue'
const props = defineProps({ home: Boolean })
const categoryIcons = { 教材书籍: 'book', 数码电子: 'laptop', 生活用品: 'cup', 服饰鞋包: 'shirt', 运动用品: 'ball', 学习办公: 'pencil', 美妆个护: 'bottle', 交通出行: 'bike', 文娱用品: 'game', 其他闲置: 'more' }
const route = useRoute(); const router = useRouter()
const auth = useAuthStore()
const categories = ref([]); const records = ref([]); const total = ref(0); const busy = ref(false); const error = ref('')
const category = computed(() => {
  const raw = String(route.query.categoryId ?? '').trim()
  return /^[1-9]\d*$/.test(raw) ? raw : ''
})
const page = computed(() => {
  const parsed = Math.trunc(Number(route.query.page))
  return Number.isSafeInteger(parsed) && parsed >= 1 ? parsed : 1
})
const filters = reactive({ keyword: '', minPrice: '', maxPrice: '', condition: '', sort: 'LATEST' })
const validationError = ref('')
let request = 0
let categoriesLoaded = false

function sameQuery(a, b) {
  const keysA = Object.keys(a).filter(k => a[k] !== undefined && a[k] !== '')
  const keysB = Object.keys(b).filter(k => b[k] !== undefined && b[k] !== '')
  return keysA.length === keysB.length && keysA.every(k => String(a[k]) === String(b[k]))
}

async function ensureCategories() {
  if (categoriesLoaded) return
  try {
    categories.value = await catalogApi.categories()
    categoriesLoaded = true
  } catch { /* Category nav stays minimal on transient error */ }
}

async function load() {
  const id = ++request; busy.value = true; error.value = ''
  ensureCategories()
  try {
    const params = { size: 12, page: page.value }
    for (const key of ['keyword', 'minPrice', 'maxPrice', 'condition', 'sort']) {
      const val = String(route.query[key] ?? '').trim()
      if (val && val !== 'undefined') params[key] = val
    }
    if (category.value) params.categoryId = category.value
    const result = await catalogApi.list(params)
    if (id !== request) return
    records.value = result.records; total.value = result.total
    if (!records.value.length && page.value > 1) {
      const lastPage = Math.max(1, Math.ceil(total.value / 12))
      if (lastPage < page.value) {
        const nextQuery = { ...route.query }
        if (lastPage === 1) delete nextQuery.page
        else nextQuery.page = String(lastPage)
        router.replace({ path: route.path, query: nextQuery })
      }
    }
  } catch (e) { if (id === request) error.value = e.userMessage || '加载失败，请重试' }
  finally { if (id === request) busy.value = false }
}
function choose(id) {
  const query = { ...route.query }; delete query.page
  if (id) query.categoryId = String(id); else delete query.categoryId
  router.push({ path: '/products', query })
}
function submit() {
  validationError.value = ''
  const minText = String(filters.minPrice ?? '').trim()
  const maxText = String(filters.maxPrice ?? '').trim()
  for (const value of [minText, maxText]) {
    if (value !== '' && (!/^\d{1,8}(\.\d{1,2})?$/.test(value) || Number(value) > 99999999.99)) {
      validationError.value = '价格须为 0～99999999.99，最多两位小数'; return
    }
  }
  if (minText !== '' && maxText !== '' && Number(minText) > Number(maxText)) {
    validationError.value = '最低价格不能高于最高价格'; return
  }
  const query = { ...route.query }; delete query.page
  for (const key of Object.keys(filters)) {
    const value = String(filters[key] ?? '').trim()
    if (value && !(key === 'sort' && value === 'LATEST')) query[key] = value; else delete query[key]
  }
  if (route.path === '/products' && sameQuery(query, route.query)) load()
  else router.push({ path: '/products', query })
}
function reset() {
  validationError.value = ''
  Object.assign(filters, { keyword: '', minPrice: '', maxPrice: '', condition: '', sort: 'LATEST' })
  if (route.path === '/products' && !Object.keys(route.query).length) load()
  else router.push('/products')
}
function changePage(value) { router.push({ path: route.path, query: { ...route.query, page: value } }) }
watch(() => route.fullPath, () => {
  for (const key of Object.keys(filters)) filters[key] = String(route.query[key] ?? (key === 'sort' ? 'LATEST' : ''))
  validationError.value = ''; load()
}, { immediate: true })
watch(() => auth.user?.id, load)
onMounted(ensureCategories)
onUnmounted(() => { request++ })
</script>
<template>
  <section v-if="props.home" class="market-intro">
    <div><p class="eyebrow"><CampusIcon name="tag" />校园里的闲置交换</p><h1>让<span>好物</span>，继续被需要。</h1><p class="muted">从教材到日常用品，发现身边的闲置，也为自己的物品寻找新主人。</p></div>
    <RouterLink class="primary-link publish-link" to="/products/new"><CampusIcon name="edit" />发布闲置</RouterLink>
  </section>
  <div class="page-heading catalog-heading"><div><h2><CampusIcon name="sprout" />{{ props.home ? '最新上架' : '全部商品' }}</h2><span class="muted">浏览真实发布的商品，按分类发现所需</span></div><RouterLink v-if="props.home" to="/products">查看全部</RouterLink><RouterLink v-else to="/products/new">发布闲置</RouterLink></div>
  <el-card shadow="never" class="search-panel">
    <el-form label-position="top" @submit.prevent="submit">
      <div class="search-fields">
        <el-form-item label="关键词" class="keyword-field"><el-input v-model="filters.keyword" maxlength="100" clearable placeholder="搜索标题或描述" /></el-form-item>
        <el-form-item label="最低价格"><el-input v-model="filters.minPrice" inputmode="decimal" clearable placeholder="不限" /></el-form-item>
        <el-form-item label="最高价格"><el-input v-model="filters.maxPrice" inputmode="decimal" clearable placeholder="不限" /></el-form-item>
        <el-form-item label="成色"><el-select v-model="filters.condition" clearable value-on-clear="" placeholder="全部成色"><el-option v-for="(label, value) in conditions" :key="value" :label="label" :value="value" /></el-select></el-form-item>
        <el-form-item label="排序"><el-select v-model="filters.sort"><el-option label="最新发布" value="LATEST" /><el-option label="价格从低到高" value="PRICE_ASC" /><el-option label="价格从高到低" value="PRICE_DESC" /></el-select></el-form-item>
      </div>
      <el-alert v-if="validationError" :title="validationError" type="error" :closable="false" class="error-message" />
      <div class="actions"><el-button type="primary" native-type="submit" :loading="busy">搜索</el-button><el-button @click="reset">重置筛选</el-button><span class="muted small">共 {{ total }} 件商品</span></div>
    </el-form>
  </el-card>
  <nav class="category-nav" aria-label="商品分类">
    <button :class="{ active: !category }" :aria-pressed="!category" @click="choose('')">全部</button>
    <button v-for="c in categories" :key="c.id" :class="{ active: category === String(c.id) }" :aria-pressed="category === String(c.id)" @click="choose(c.id)"><CampusIcon :name="categoryIcons[c.name] || 'tag'" />{{ c.name }}</button>
  </nav>
  <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button @click="load">重新加载</el-button></el-alert>
  <div v-loading="busy" class="catalog-area" aria-live="polite">
    <div class="product-grid" v-if="!error && records.length"><ProductCard v-for="product in records" :key="product.id" :product="product" @favorite-change="product.favorited = $event" /></div>
    <el-empty v-else-if="!busy && !error" description="没有符合条件的上架商品"><el-button @click="reset">清除筛选</el-button></el-empty>
  </div>
  <el-pagination v-if="!error && total > 12" layout="prev, pager, next, total" :total="total" :page-size="12" :current-page="page" @current-change="changePage" />
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { catalogApi } from '@/api/catalog'
import ProductCard from '@/components/ProductCard.vue'
import CampusIcon from '@/components/CampusIcon.vue'
const props = defineProps({ home: Boolean })
const categoryIcons = { 教材书籍: 'book', 数码电子: 'laptop', 生活用品: 'cup', 服饰鞋包: 'shirt', 运动用品: 'ball', 学习办公: 'pencil', 美妆个护: 'bottle', 交通出行: 'bike', 文娱用品: 'game', 其他闲置: 'more' }
const route = useRoute(); const router = useRouter()
const categories = ref([]); const records = ref([]); const total = ref(0); const busy = ref(false); const error = ref('')
const category = computed(() => String(route.query.categoryId || ''))
const page = computed(() => Math.max(1, Number(route.query.page) || 1))
let request = 0
async function load() {
  const id = ++request; busy.value = true; error.value = ''
  try {
    const [cats, result] = await Promise.all([catalogApi.categories(), catalogApi.list({ categoryId: category.value || undefined, page: page.value, size: 12 })])
    if (id !== request) return
    categories.value = cats; records.value = result.records; total.value = result.total
  } catch (e) { if (id === request) error.value = e.userMessage || '加载失败，请重试' }
  finally { if (id === request) busy.value = false }
}
function choose(id) { router.push({ path: '/products', query: id ? { categoryId: id } : {} }) }
function changePage(value) { router.push({ path: route.path, query: { ...route.query, page: value } }) }
watch(() => route.fullPath, load, { immediate: true })
</script>
<template>
  <section v-if="props.home" class="market-intro">
    <div><p class="eyebrow"><CampusIcon name="tag" />校园里的闲置交换</p><h1>让<span>好物</span>，继续被需要。</h1><p class="muted">从教材到日常用品，发现身边的闲置，也为自己的物品寻找新主人。</p></div>
    <RouterLink class="primary-link publish-link" to="/products/new"><CampusIcon name="edit" />发布闲置</RouterLink>
  </section>
  <div class="page-heading catalog-heading"><div><h2><CampusIcon name="sprout" />{{ props.home ? '最新上架' : '全部商品' }}</h2><span class="muted">浏览真实发布的商品，按分类发现所需</span></div><RouterLink v-if="props.home" to="/products">查看全部</RouterLink><RouterLink v-else to="/products/new">发布闲置</RouterLink></div>
  <nav class="category-nav" aria-label="商品分类">
    <button :class="{ active: !category }" :aria-pressed="!category" @click="choose('')">全部</button>
    <button v-for="c in categories" :key="c.id" :class="{ active: category === String(c.id) }" :aria-pressed="category === String(c.id)" @click="choose(c.id)"><CampusIcon :name="categoryIcons[c.name] || 'tag'" />{{ c.name }}</button>
  </nav>
  <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button @click="load">重新加载</el-button></el-alert>
  <div v-loading="busy" class="catalog-area" aria-live="polite">
    <div class="product-grid" v-if="!error && records.length"><ProductCard v-for="product in records" :key="product.id" :product="product" /></div>
    <el-empty v-else-if="!busy && !error" description="这里还没有上架的商品"><RouterLink to="/products/new">发布第一件闲置</RouterLink></el-empty>
  </div>
  <el-pagination v-if="!error && total > 12" layout="prev, pager, next, total" :total="total" :page-size="12" :current-page="page" @current-change="changePage" />
</template>

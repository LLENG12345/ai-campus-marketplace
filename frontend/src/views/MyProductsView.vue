<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { catalogApi, statuses, money, editable } from '@/api/catalog'
const rows = ref([]); const total = ref(0); const page = ref(1); const status = ref(''); const loading = ref(false); const acting = ref(false); const error = ref('')
let requestId = 0
async function load() {
  const version = ++requestId
  loading.value = true; error.value = ''
  try {
    const data = await catalogApi.mine({ page: page.value, size: 10, status: status.value || undefined })
    if (version !== requestId) return
    rows.value = data.records; total.value = data.total
    if (!rows.value.length && page.value > 1) {
      const nextPage = Math.max(1, Math.ceil(total.value / 10))
      if (nextPage < page.value) {
        page.value = nextPage
        await load()
      }
    }
  }
  catch (e) { if (version === requestId) error.value = e.userMessage || '加载失败' }
  finally { if (version === requestId) loading.value = false }
}
function filter() { page.value = 1; load() }
async function act(row, action) {
  if (acting.value) return
  acting.value = true
  try {
    await ElMessageBox.confirm(action === 'delete' ? '删除后商品将不再展示，历史记录会保留。确定删除？' : `确定${action === 'publish' ? '上架' : '下架'}这件商品？`, '确认操作', { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' })
    await catalogApi[action](row.id)
    ElMessage.success('操作成功')
    await load()
  } catch { /* cancelled or request layer displays error */ }
  finally { acting.value = false }
}
onMounted(load)
onUnmounted(() => { requestId++ })
</script>
<template>
  <div class="page-heading"><div><p class="eyebrow">个人中心</p><h1>我的发布</h1></div><RouterLink class="primary-link" to="/products/new">发布闲置</RouterLink></div>
  <div class="toolbar"><el-select v-model="status" clearable value-on-clear="" placeholder="全部状态" aria-label="商品状态" :disabled="loading" @change="filter"><el-option v-for="(label, value) in statuses" :key="value" :value="value" :label="label" /></el-select><el-button :loading="loading" @click="load">刷新</el-button></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div v-loading="loading" class="catalog-area">
    <article v-for="row in rows" :key="row.id" class="manage-product">
      <img v-if="row.images.length" :src="row.images[0].url" :alt="row.title" />
      <div class="manage-product-info"><RouterLink :to="`/products/${row.id}`"><h3>{{ row.title }}</h3></RouterLink><p><strong class="price">¥{{ money(row.price) }}</strong> · {{ statuses[row.status] }}</p><span class="muted small">{{ row.categoryName }}{{ row.categoryEnabled ? '' : '（分类已停用）' }}</span></div>
      <div class="actions">
        <RouterLink v-if="editable(row.status)" :to="`/products/${row.id}/edit`">编辑</RouterLink>
        <el-button v-if="['DRAFT', 'OFF_SHELF'].includes(row.status)" :disabled="acting" @click="act(row, 'publish')">上架</el-button>
        <el-button v-if="row.status === 'ON_SALE'" :disabled="acting" @click="act(row, 'off')">下架</el-button>
        <el-button v-if="editable(row.status)" type="danger" plain :disabled="acting" @click="act(row, 'delete')">删除</el-button>
        <span v-if="row.status === 'BLOCKED'" class="muted small">违规下架，不能自行恢复</span>
      </div>
    </article>
    <el-empty v-if="!loading && !error && !rows.length" description="还没有符合条件的发布" />
  </div>
  <el-pagination v-if="total > 10" v-model:current-page="page" :total="total" :page-size="10" :disabled="loading" layout="prev, pager, next, total" @current-change="load" />
</template>

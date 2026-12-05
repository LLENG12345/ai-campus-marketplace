<script setup>
import { onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { adminTradesApi, tradeStatuses } from '@/api/trades'
import { money } from '@/api/catalog'
import TradeStatusTag from '@/components/TradeStatusTag.vue'
const route = useRoute(); const router = useRouter()
const rows = ref([]); const total = ref(0); const loading = ref(false); const error = ref(''); const validationError = ref('')
const filters = reactive({ status: '', tradeId: '', productId: '', buyerId: '', sellerId: '', keyword: '', page: 1, size: 20 })
const idLabels = { tradeId: '交易编号', productId: '商品编号', buyerId: '买家编号', sellerId: '卖家编号' }
let request = 0
async function load() {
  validationError.value = ''
  const params = { page: filters.page, size: filters.size }
  const statusText = String(filters.status ?? '').trim()
  if (statusText) params.status = statusText
  const keywordText = String(filters.keyword ?? '').trim()
  if (keywordText) params.keyword = keywordText
  for (const key of Object.keys(idLabels)) {
    const raw = String(filters[key] ?? '').trim()
    if (raw === '') continue
    if (!/^[1-9]\d*$/.test(raw)) {
      validationError.value = `${idLabels[key]}须为正整数`
      return
    }
    params[key] = Number(raw)
  }
  const id = ++request; loading.value = true; error.value = ''
  try {
    const result = await adminTradesApi.list(params)
    if (id !== request) return
    rows.value = result.records; total.value = result.total
    if (!rows.value.length && filters.page > 1) {
      const nextPage = Math.max(1, Math.ceil(total.value / filters.size))
      if (nextPage < filters.page) {
        filters.page = nextPage
        await load()
      }
    }
  } catch (e) { if (id === request) { rows.value = []; total.value = 0; error.value = e.userMessage || '交易列表暂不可用' } }
  finally { if (id === request) loading.value = false }
}
function filter() { filters.page = 1; load() }
function reset() {
  validationError.value = ''
  Object.assign(filters, { status: '', tradeId: '', productId: '', buyerId: '', sellerId: '', keyword: '', page: 1 })
  if (Object.keys(route.query).length) router.replace('/admin/trades')
  else load()
}
watch(() => route.query.productId, (value) => {
  const raw = String(value ?? '').trim()
  filters.productId = /^[1-9]\d*$/.test(raw) ? raw : ''
  filter()
}, { immediate: true })
onUnmounted(() => { request++ })
</script>
<template>
  <div class="page-heading"><div><h1>交易管理</h1><p class="muted">只读查询交易快照和历史；不提供修改交易状态操作。</p></div><el-button :loading="loading" @click="load">刷新列表</el-button></div>
  <el-form :inline="true" :model="filters" label-position="top" @submit.prevent="filter">
    <el-form-item label="交易状态"><el-select v-model="filters.status" clearable value-on-clear="" placeholder="全部状态" style="width: 160px"><el-option v-for="(name, value) in tradeStatuses" :key="value" :label="name" :value="value" /></el-select></el-form-item>
    <el-form-item v-for="(label, key) in idLabels" :key="key" :label="label"><el-input v-model="filters[key]" :aria-label="label" inputmode="numeric" clearable style="width: 120px" /></el-form-item>
    <el-form-item label="快照商品标题"><el-input v-model="filters.keyword" aria-label="快照商品标题" maxlength="100" clearable /></el-form-item>
    <el-form-item label="查询"><el-button type="primary" native-type="submit" :loading="loading">筛选交易</el-button><el-button @click="reset">重置</el-button></el-form-item>
  </el-form>
  <el-alert v-if="validationError" :title="validationError" type="warning" :closable="false" class="error-message" />
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div class="table-wrap"><el-table :data="rows" v-loading="loading" empty-text="暂无符合条件的交易">
    <el-table-column prop="id" label="交易编号" width="110" />
    <el-table-column label="商品快照" min-width="190"><template #default="{ row }">{{ row.product.title }}<p class="muted small">商品 #{{ row.product.productId }} · ¥{{ money(row.product.price) }}</p></template></el-table-column>
    <el-table-column label="买卖双方" min-width="180"><template #default="{ row }">买家：{{ row.buyer.nickname }}（#{{ row.buyer.id }}）<br />卖家：{{ row.seller.nickname }}（#{{ row.seller.id }}）</template></el-table-column>
    <el-table-column label="交易状态" width="120"><template #default="{ row }"><TradeStatusTag :status="row.status" /></template></el-table-column>
    <el-table-column prop="reason" label="状态原因" min-width="180" show-overflow-tooltip />
    <el-table-column label="创建时间" min-width="160"><template #default="{ row }">{{ new Date(row.createdAt).toLocaleString('zh-CN') }}</template></el-table-column>
    <el-table-column label="查看" width="100"><template #default="{ row }"><RouterLink :to="`/admin/trades/${row.id}`">交易详情</RouterLink></template></el-table-column>
  </el-table></div>
  <el-pagination v-if="total" v-model:current-page="filters.page" :total="total" :page-size="filters.size" :disabled="loading" layout="prev, pager, next, total" @current-change="load" />
</template>

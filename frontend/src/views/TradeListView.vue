<script setup>
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { money } from '@/api/catalog'
import { tradesApi, tradeStatuses, tradeReasons } from '@/api/trades'
import TradeStatusTag from '@/components/TradeStatusTag.vue'
import TradeActions from '@/components/TradeActions.vue'
const props = defineProps({ selling: Boolean })
const route = useRoute(); const router = useRouter()
const records = ref([]); const total = ref(0); const loading = ref(false); const error = ref('')
const page = computed(() => {
  const parsed = Math.trunc(Number(route.query.page))
  return Number.isSafeInteger(parsed) && parsed >= 1 ? parsed : 1
})
const status = computed({ get: () => String(route.query.status ?? ''), set: value => filter(value || '') })
let request = 0
async function load() {
  const id = ++request; loading.value = true; error.value = ''
  try {
    const productIdRaw = String(route.query.productId ?? '').trim()
    const productId = /^[1-9]\d*$/.test(productIdRaw) ? productIdRaw : undefined
    const statusParam = String(route.query.status ?? '').trim() || undefined
    const result = await tradesApi[props.selling ? 'sales' : 'purchases']({
      page: page.value, size: 10, status: statusParam, productId,
    })
    if (id !== request) return
    records.value = result.records; total.value = result.total
    if (!records.value.length && page.value > 1) {
      const lastPage = Math.max(1, Math.ceil(total.value / 10))
      if (lastPage < page.value) {
        const nextQuery = { ...route.query }
        if (lastPage === 1) delete nextQuery.page
        else nextQuery.page = String(lastPage)
        router.replace({ path: route.path, query: nextQuery })
      }
    }
  } catch (e) { if (id === request) error.value = e.userMessage || '加载失败，请重试' }
  finally { if (id === request) loading.value = false }
}
function filter(value) { const query = { ...route.query }; delete query.page; if (value) query.status = value; else delete query.status; router.push({ path: route.path, query }) }
function changePage(value) { router.push({ path: route.path, query: { ...route.query, page: value } }) }
watch(() => [route.fullPath, props.selling], load, { immediate: true })
onUnmounted(() => { request++ })
</script>
<template>
  <div class="page-heading"><div><p class="eyebrow">个人中心</p><h1>{{ selling ? '我的出售与收到申请' : '我的购买' }}</h1><p class="muted">{{ selling ? '查看每件商品收到的购买意向，接受前请与买家沟通。' : '跟进购买申请，收到物品后再确认完成。' }}</p></div><RouterLink :to="selling ? '/my/purchases' : '/my/sales'">{{ selling ? '我的购买' : '我的出售与收到申请' }}</RouterLink></div>
  <div class="toolbar trade-toolbar"><el-select v-model="status" aria-label="交易状态" clearable value-on-clear="" :disabled="loading" placeholder="全部状态"><el-option v-for="(label, value) in tradeStatuses" :key="value" :label="label" :value="value" /></el-select><el-button v-if="selling" :disabled="loading" @click="filter('PENDING')">待处理申请</el-button><el-button :loading="loading" @click="load">刷新记录</el-button></div>
  <p v-if="route.query.productId" class="muted">正在查看指定商品的申请。<RouterLink :to="selling ? '/my/sales' : '/my/purchases'">{{ selling ? '显示全部出售记录' : '显示全部购买记录' }}</RouterLink></p>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div v-loading="loading" class="catalog-area" aria-live="polite">
    <el-card v-for="trade in records" :key="trade.id" shadow="never" class="trade-list-card">
      <div class="page-heading"><div><RouterLink :to="`/trades/${trade.id}`"><h2>{{ trade.product.title }}</h2></RouterLink><strong class="price">¥{{ money(trade.product.price) }}</strong></div><TradeStatusTag :status="trade.status" /></div>
      <p>{{ selling ? '买家' : '卖家' }}：{{ selling ? trade.buyer.nickname : trade.seller.nickname }}<span class="muted"> · 交易 #{{ trade.id }}</span></p>
      <p class="trade-note muted">申请备注：{{ trade.buyerNote || '未填写' }}</p>
      <p v-if="trade.status !== 'PENDING'" class="muted">{{ tradeReasons[trade.reasonCode] }}：{{ trade.reason }}</p>
      <el-alert v-if="trade.productChanged" title="商品信息已更新，需买家撤回后重新申请。" type="warning" :closable="false" />
      <div class="trade-list-footer"><span class="muted small">{{ new Date(trade.createdAt).toLocaleString('zh-CN') }}</span><RouterLink :to="`/trades/${trade.id}`">交易详情与历史</RouterLink><TradeActions :trade="trade" :disabled="loading" @updated="load" /></div>
    </el-card>
    <el-empty v-if="!loading && !error && !records.length" :description="selling ? '还没有符合条件的购买申请' : '还没有符合条件的购买记录'"><RouterLink to="/products">浏览商品</RouterLink></el-empty>
  </div>
  <el-pagination v-if="!error && total > 10" :current-page="page" :page-size="10" :total="total" :disabled="loading" layout="prev, pager, next, total" @current-change="changePage" />
</template>

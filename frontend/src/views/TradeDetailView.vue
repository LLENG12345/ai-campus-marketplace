<script setup>
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { tradesApi, adminTradesApi, tradeStatuses, tradeReasons } from '@/api/trades'
import { money, statuses, conditions } from '@/api/catalog'
import TradeStatusTag from '@/components/TradeStatusTag.vue'
import TradeActions from '@/components/TradeActions.vue'
const route = useRoute(); const router = useRouter(); const auth = useAuthStore()
const props = defineProps({ adminReadOnly: Boolean })
const detail = ref(null); const loading = ref(false); const error = ref(''); const contacting = ref(false)
const trade = computed(() => detail.value?.trade)
const peer = computed(() => trade.value && (auth.user?.id === trade.value.buyer.id ? trade.value.seller : trade.value.buyer))
const canOpenProductDetail = computed(() => {
  if (!trade.value || trade.value.productDeleted) return false
  if (trade.value.productStatus === 'ON_SALE') return true
  return !props.adminReadOnly
    && ['ACCEPTED', 'COMPLETED'].includes(trade.value.status)
    && ['RESERVED', 'SOLD'].includes(trade.value.productStatus)
})
let request = 0
async function load() {
  const id = ++request; loading.value = true; contacting.value = false; error.value = ''
  try { const result = await (props.adminReadOnly ? adminTradesApi : tradesApi).detail(route.params.id); if (id === request) detail.value = result }
  catch (e) { if (id === request) { error.value = e.userMessage || '无法读取交易'; detail.value = null } }
  finally { if (id === request) loading.value = false }
}
async function contact() {
  if (contacting.value || !trade.value) return
  const activeRequest = request
  const tradeId = trade.value.id
  contacting.value = true
  try {
    const conversation = await tradesApi.conversation(tradeId)
    if (activeRequest !== request) return
    await router.push(`/messages/${conversation.id}`)
  } catch { /* Shared HTTP layer displays errors. */ }
  finally { if (activeRequest === request) contacting.value = false }
}
watch(() => [route.params.id, props.adminReadOnly], () => { detail.value = null; load() }, { immediate: true })
onUnmounted(() => { request++ })
</script>
<template>
  <div class="page-heading"><div><p class="eyebrow">{{ adminReadOnly ? '管理员只读查询' : '交易记录' }}</p><h1>交易详情</h1></div><div class="actions"><RouterLink v-if="adminReadOnly" to="/admin/trades">返回交易管理</RouterLink><template v-else><RouterLink to="/my/purchases">我的购买</RouterLink><RouterLink to="/my/sales">我的出售</RouterLink></template><el-button :loading="loading" @click="load">刷新状态</el-button></div></div>
  <el-result v-if="error" icon="info" title="交易暂不可见" :sub-title="error" />
  <div v-loading="loading" class="catalog-area" aria-live="polite">
    <template v-if="trade">
      <div class="trade-detail-grid">
        <el-card shadow="never">
          <div class="page-heading"><span class="muted">交易 #{{ trade.id }}</span><TradeStatusTag :status="trade.status" /></div>
          <h2>{{ trade.product.title }}</h2><p><strong class="price detail-price">¥{{ money(trade.product.price) }}</strong></p>
          <p>{{ trade.product.categoryName }} · {{ conditions[trade.product.condition] }}</p><p>约定交接地点：{{ trade.product.location }}</p>
          <p class="muted small">以上为申请时的商品快照，保留历史约定；当前商品{{ trade.productDeleted ? '已删除' : statuses[trade.productStatus] }}。</p>
          <RouterLink v-if="canOpenProductDetail" :to="`/products/${trade.product.productId}`">查看当前商品</RouterLink>
          <el-alert v-if="trade.productChanged" class="section-gap" title="商品信息已更新，需买家撤回后重新申请。" type="warning" :closable="false" />
        </el-card>
        <el-card shadow="never">
          <h2>交易进度</h2><p>买家：{{ trade.buyer.nickname }}（#{{ trade.buyer.id }}）<br />卖家：{{ trade.seller.nickname }}（#{{ trade.seller.id }}）</p>
          <p class="trade-note">申请备注：{{ trade.buyerNote || '未填写' }}</p><p class="trade-note muted">{{ tradeReasons[trade.reasonCode] }}：{{ trade.reason }}</p>
          <template v-if="!adminReadOnly">
            <el-button :loading="contacting" @click="contact">{{ peer.enabled ? '联系对方' : '查看已有私信' }}</el-button>
            <p v-if="!peer.enabled" class="muted small">对方账号暂不可用，已有会话仍可查看。</p>
          </template>
          <p v-if="adminReadOnly" class="muted small section-gap">后台只读，不提供强制完成或修改交易状态的操作。</p>
          <template v-else><p class="muted small section-gap">仅在确认已收到物品并完成线下交付后确认完成。平台不提供在线支付。</p><TradeActions :trade="trade" :disabled="loading" @updated="load" /></template>
        </el-card>
      </div>
      <el-card shadow="never" class="section-gap"><h2>状态变化历史</h2><el-timeline>
        <el-timeline-item v-for="history in detail.history" :key="history.id" :timestamp="new Date(history.createdAt).toLocaleString('zh-CN')" placement="top">
          <strong>{{ history.fromStatus ? `${tradeStatuses[history.fromStatus]} → ` : '发起申请 → ' }}{{ tradeStatuses[history.toStatus] }}</strong>
          <p class="trade-note">{{ history.reason }}</p><span class="muted small">{{ tradeReasons[history.reasonCode] }} · 操作者 #{{ history.actorId }}</span>
        </el-timeline-item>
      </el-timeline></el-card>
    </template>
  </div>
</template>

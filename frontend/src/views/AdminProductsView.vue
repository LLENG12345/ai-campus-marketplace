<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { catalogAdminApi, statuses, money } from '@/api/catalog'
import { adminAiApi } from '@/api/ai'
const rows = ref([]); const categories = ref([]); const total = ref(0); const loading = ref(false); const saving = ref(false); const error = ref(''); const blockError = ref(''); const dialog = ref(false); const target = ref(null); const formRef = ref(); const form = reactive({ reason: '' })
const filters = reactive({ categoryId: '', status: '', page: 1, size: 20 })
const rules = { reason: [{ required: true, whitespace: true, max: 255, message: '请填写下架原因', trigger: 'blur' }] }
let requestId = 0
// AI 高风险复核：仅展示每个商品最近一次 HIGH 预检；内容变更后（stale）不代表当前描述仍高风险。
const risks = ref([]); const riskLoading = ref(false); const riskError = ref(''); const riskDrawer = ref(false); const riskStaleOnly = ref(false)
const riskPage = ref(1); const riskSize = 20; const riskTotal = ref(0)
const riskMap = computed(() => Object.fromEntries(risks.value.map((item) => [item.productId, item])))
async function loadRisks(page = riskPage.value) {
  riskLoading.value = true; riskError.value = ''
  try {
    const data = await adminAiApi.risks({ level: 'HIGH', stale: riskStaleOnly.value ? false : undefined, page, size: riskSize })
    if (!data.records.length && page > 1) {
      riskPage.value = Math.max(1, Math.ceil(data.total / riskSize))
      return await loadRisks(riskPage.value)
    }
    riskPage.value = page; riskTotal.value = data.total; risks.value = data.records
  } catch (e) { riskError.value = e.userMessage || 'AI 风险加载失败' }
  finally { riskLoading.value = false }
}
function filterRisks() { riskPage.value = 1; loadRisks(1) }
function openRiskDrawer() { riskDrawer.value = true; riskPage.value = 1; loadRisks(1) }
async function load() {
  const version = ++requestId
  loading.value = true; error.value = ''
  try {
    const result = await catalogAdminApi.products({ ...filters, status: filters.status || undefined, categoryId: filters.categoryId || undefined })
    if (version !== requestId) return
    rows.value = result.records; total.value = result.total
    if (!rows.value.length && filters.page > 1) {
      const nextPage = Math.max(1, Math.ceil(total.value / filters.size))
      if (nextPage < filters.page) {
        filters.page = nextPage
        await load()
      }
    }
  }
  catch (e) { if (version === requestId) error.value = e.userMessage || '加载失败' }
  finally { if (version === requestId) loading.value = false }
}
function filter() { filters.page = 1; load() }
function open(row) { target.value = row; form.reason = ''; blockError.value = ''; dialog.value = true }
async function block() {
  if (saving.value || !(await formRef.value.validate().catch(() => false))) return
  saving.value = true; blockError.value = ''
  try {
    await ElMessageBox.confirm('将终止该商品尚未结束的购买申请及已接受交易，并停止公开展示。已完成交易保持不变，卖家无法自行恢复上架。确认执行？', '确认违规下架', { type: 'warning', confirmButtonText: '确认违规下架', cancelButtonText: '返回检查' })
    await catalogAdminApi.block(target.value.id, form.reason); dialog.value = false; ElMessage.success('商品已违规下架，相关有效交易已关闭并记录原因'); await load()
    if (riskDrawer.value) await loadRisks()
  }
  catch (e) { if (e && e !== 'cancel' && e !== 'close') blockError.value = e.userMessage || '下架失败' }
  finally { saving.value = false }
}
onMounted(() => {
  load()
  loadRisks()
  catalogAdminApi.categories().then((cats) => { categories.value = cats }).catch(() => { /* request layer reports errors */ })
})
onUnmounted(() => { requestId++ })
</script>
<template>
  <div class="page-heading"><div><h1>商品管理</h1><p class="muted">查看各状态商品，对违规内容进行下架处理。</p></div><el-button :loading="loading" @click="load">刷新</el-button></div>
  <div class="toolbar"><el-select v-model="filters.status" clearable value-on-clear="" placeholder="全部状态" aria-label="商品状态" :disabled="loading" @change="filter"><el-option v-for="(label, value) in statuses" :key="value" :label="label" :value="value" /></el-select><el-select v-model="filters.categoryId" clearable value-on-clear="" placeholder="全部分类" aria-label="商品分类" :disabled="loading" @change="filter"><el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" /></el-select><el-button type="warning" plain :disabled="loading" @click="openRiskDrawer">AI 高风险复核（{{ riskTotal }}）</el-button></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div class="table-wrap"><el-table :data="rows" v-loading="loading" empty-text="暂无符合条件的商品">
    <el-table-column prop="id" label="ID" width="80" /><el-table-column label="商品" min-width="200"><template #default="{ row }"><RouterLink :to="`/products/${row.id}`">{{ row.title }}</RouterLink><p class="muted small">{{ row.categoryName }}</p></template></el-table-column>
    <el-table-column label="卖家" min-width="140"><template #default="{ row }">{{ row.seller.nickname }}（{{ row.seller.id }}）</template></el-table-column>
    <el-table-column label="价格" width="120"><template #default="{ row }">¥{{ money(row.price) }}</template></el-table-column><el-table-column label="状态" width="120"><template #default="{ row }">{{ statuses[row.status] }}</template></el-table-column>
    <el-table-column label="AI 风险" width="110"><template #default="{ row }"><el-tooltip v-if="riskMap[row.id]" :content="`${(riskMap[row.id].reasons || []).join('；') || '高风险'}${riskMap[row.id].stale ? '（内容已变更，需重新检测）' : ''}`" placement="top"><el-tag type="danger" effect="dark">{{ riskMap[row.id].stale ? '高/待重检' : '高' }}</el-tag></el-tooltip><span v-else class="muted">-</span></template></el-table-column>
    <el-table-column label="操作" width="180"><template #default="{ row }"><el-button v-if="['DRAFT', 'ON_SALE', 'OFF_SHELF', 'RESERVED'].includes(row.status)" type="danger" plain @click="open(row)">违规下架</el-button><span v-else class="muted">当前不可下架</span><p><RouterLink :to="{ path: '/admin/trades', query: { productId: row.id } }">相关交易</RouterLink></p></template></el-table-column>
  </el-table></div>
  <el-pagination v-if="total > filters.size" v-model:current-page="filters.page" :total="total" :page-size="filters.size" :disabled="loading" layout="prev, pager, next, total" @current-change="load" />
  <el-dialog v-model="dialog" title="违规下架" width="min(480px, 94vw)" :close-on-click-modal="!saving" :close-on-press-escape="!saving" :show-close="!saving" destroy-on-close>
    <p>{{ target?.title }}</p><el-alert title="所有待处理申请及已接受交易将被取消并记录违规原因，停止公开展示；已结束的交易及商品快照保留。卖家无法自行恢复。" type="warning" :closable="false" class="section-gap" />
    <el-alert v-if="blockError" :title="blockError" type="error" :closable="false" class="error-message" />
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="block"><el-form-item label="下架原因" prop="reason"><el-input v-model="form.reason" type="textarea" maxlength="255" show-word-limit /></el-form-item><div class="actions"><el-button :disabled="saving" @click="dialog = false">取消</el-button><el-button type="danger" :loading="saving" native-type="submit">确认下架并记录</el-button></div></el-form>
  </el-dialog>
  <el-drawer v-model="riskDrawer" title="AI 高风险复核" size="min(560px, 96vw)" :close-on-click-modal="!saving" destroy-on-close>
    <p class="muted">展示每个商品最近一次 HIGH 风险预检。风险检测基于检测当时的标题与描述；内容变更后标签会提示「待重检」。下架前请人工核实。</p>
    <div class="toolbar"><el-checkbox v-model="riskStaleOnly" :disabled="riskLoading" @change="filterRisks">仅看内容未变更的风险</el-checkbox><el-button :loading="riskLoading" @click="loadRisks()">刷新</el-button></div>
    <el-alert v-if="riskError" :title="riskError" type="error" :closable="false" class="error-message" />
    <div class="table-wrap" v-loading="riskLoading">
      <el-table :data="risks" empty-text="暂无 AI 高风险记录" style="min-width: 460px">
        <el-table-column label="商品" min-width="160"><template #default="{ row }"><strong>{{ row.productTitle || `商品 ${row.productId}` }}</strong><p class="muted small">ID {{ row.productId }}<span v-if="row.stale"> · 内容已变更</span></p></template></el-table-column>
        <el-table-column label="风险原因" min-width="200"><template #default="{ row }"><ul class="risk-reasons"><li v-for="(reason, index) in row.reasons" :key="index">{{ reason }}</li><li v-if="!row.reasons?.length" class="muted">未返回原因</li></ul></template></el-table-column>
        <el-table-column label="操作" width="120"><template #default="{ row }"><el-button type="danger" plain @click="open({ id: row.productId, title: row.productTitle })">违规下架</el-button></template></el-table-column>
      </el-table>
    </div>
    <el-pagination v-if="riskTotal > riskSize" v-model:current-page="riskPage" :total="riskTotal" :page-size="riskSize" :disabled="riskLoading" layout="prev, pager, next, total" @current-change="loadRisks" />
  </el-drawer>
</template>

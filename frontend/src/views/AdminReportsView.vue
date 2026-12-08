<script setup>
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { adminReportsApi, reportStatuses } from '@/api/reports'
const rows = ref([]); const total = ref(0); const loading = ref(false); const saving = ref(false); const error = ref('')
const dialog = ref(false); const target = ref(null); const handleError = ref('')
const filters = reactive({ status: '', page: 1, size: 20 })
const form = reactive({ decision: 'RESOLVE', note: '' })
let requestId = 0
async function load() {
  const version = ++requestId
  loading.value = true; error.value = ''
  try {
    const result = await adminReportsApi.list({ ...filters, status: filters.status || undefined })
    if (version !== requestId) return
    rows.value = result.records; total.value = result.total
    if (!rows.value.length && filters.page > 1) {
      const nextPage = Math.max(1, Math.ceil(total.value / filters.size))
      if (nextPage < filters.page) { filters.page = nextPage; await load() }
    }
  } catch (e) { if (version === requestId) error.value = e.userMessage || '加载失败' }
  finally { if (version === requestId) loading.value = false }
}
function filter() { filters.page = 1; load() }
function open(row) {
  target.value = row
  form.decision = row.status === 'PENDING' ? 'RESOLVE' : row.status
  form.note = ''
  handleError.value = ''
  dialog.value = true
}
async function handle() {
  if (saving.value || !target.value) return
  if (!form.note || !form.note.trim()) { handleError.value = '请填写处理说明'; return }
  saving.value = true; handleError.value = ''
  try {
    await adminReportsApi.handle(target.value.id, form.decision, form.note.trim())
    dialog.value = false
    ElMessage.success(form.decision === 'RESOLVE' ? '举报已处置并下架商品' : '举报已驳回')
    await load()
  } catch (e) { if (e && e !== 'cancel' && e !== 'close') handleError.value = e.userMessage || '处理失败' }
  finally { saving.value = false }
}
onMounted(load)
onUnmounted(() => { requestId++ })
</script>
<template>
  <div class="page-heading"><div><h1>举报管理</h1><p class="muted">核实用户举报，结合 AI 风险信息人工判断，处置后可下架商品或驳回。</p></div><el-button :loading="loading" @click="load">刷新</el-button></div>
  <div class="toolbar"><el-select v-model="filters.status" clearable value-on-clear="" placeholder="全部状态" aria-label="举报状态" :disabled="loading" @change="filter"><el-option v-for="(label, value) in reportStatuses" :key="value" :label="label" :value="value" /></el-select></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div class="table-wrap"><el-table :data="rows" v-loading="loading" empty-text="暂无举报">
    <el-table-column prop="id" label="ID" width="70" />
    <el-table-column label="商品" min-width="180"><template #default="{ row }"><RouterLink :to="`/products/${row.productId}`">{{ row.productTitle }}</RouterLink><p class="muted small">商品 ID {{ row.productId }}</p></template></el-table-column>
    <el-table-column label="举报人" width="140"><template #default="{ row }">{{ row.reporterNickname }}（{{ row.reporterId }}）</template></el-table-column>
    <el-table-column label="举报理由" min-width="180"><template #default="{ row }"><span>{{ row.reason }}</span></template></el-table-column>
    <el-table-column label="AI 风险" width="150"><template #default="{ row }"><el-tooltip v-if="row.aiRiskLevel" :content="(row.aiRiskReasons || []).join('；') || '高风险' + (row.aiRiskStale ? '（内容已变更，需重检）' : '')" placement="top"><el-tag type="danger" effect="dark">{{ row.aiRiskStale ? '高/待重检' : row.aiRiskLevel }}</el-tag></el-tooltip><span v-else class="muted">-</span></template></el-table-column>
    <el-table-column label="状态" width="150"><template #default="{ row }">{{ reportStatuses[row.status] || row.status }}</template></el-table-column>
    <el-table-column label="提交时间" width="170"><template #default="{ row }"><span class="muted small">{{ new Date(row.createdAt).toLocaleString('zh-CN') }}</span></template></el-table-column>
    <el-table-column label="操作" width="110"><template #default="{ row }"><el-button v-if="row.status === 'PENDING'" type="primary" plain @click="open(row)">处理</el-button><span v-else class="muted small">已处理</span></template></el-table-column>
  </el-table></div>
  <el-pagination v-if="total > filters.size" v-model:current-page="filters.page" :total="total" :page-size="filters.size" :disabled="loading" layout="prev, pager, next, total" @current-change="load" />
  <el-dialog v-model="dialog" title="处理举报" width="min(520px, 94vw)" :close-on-click-modal="!saving" :close-on-press-escape="!saving" :show-close="!saving" destroy-on-close>
    <p><strong>{{ target?.productTitle }}</strong> · 商品 ID {{ target?.productId }}</p>
    <p class="muted">举报理由：{{ target?.reason }}</p>
    <el-alert v-if="target?.aiRiskLevel" :title="`AI 高风险提示（${target.aiRiskStale ? '内容已变更，待重检' : '当前内容'}）：${(target.aiRiskReasons || []).join('；') || '存在风险'}`" type="warning" :closable="false" class="section-gap" />
    <el-alert v-if="handleError" :title="handleError" type="error" :closable="false" class="error-message" />
    <el-form label-position="top" @submit.prevent="handle">
      <el-form-item label="处理决定"><el-radio-group v-model="form.decision" :disabled="saving"><el-radio value="RESOLVE">处置并违规下架商品</el-radio><el-radio value="DISMISS">驳回举报</el-radio></el-radio-group></el-form-item>
      <el-form-item label="处理说明"><el-input v-model="form.note" type="textarea" :rows="3" maxlength="255" show-word-limit :placeholder="form.decision === 'RESOLVE' ? '说明下架原因，将写入管理日志' : '说明驳回理由'" /></el-form-item>
      <div class="actions"><el-button :disabled="saving" @click="dialog = false">取消</el-button><el-button type="primary" :loading="saving" native-type="submit">{{ form.decision === 'RESOLVE' ? '确认处置并下架' : '确认驳回' }}</el-button></div>
    </el-form>
  </el-dialog>
</template>

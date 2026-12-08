<script setup>
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import { adminAiApi } from '@/api/ai'

const query = reactive({ type: '', status: '', page: 1, size: 20 })
const result = reactive({ records: [], total: 0 })
const loading = ref(false)
const error = ref('')
let requestId = 0
let lastSize = query.size

const types = { CLASSIFY: '分类建议', DESCRIBE: '描述生成', RISK_CHECK: '风险预检' }
const statuses = { SUCCESS: '成功', FAILED: '失败', INVALID: '返回不可解析' }
const levels = { LOW: '低', MEDIUM: '中', HIGH: '高' }
const formatTime = (time) => new Date(time).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })

async function load() {
  const version = ++requestId
  loading.value = true
  error.value = ''
  try {
    const data = await adminAiApi.logs({ ...query, type: query.type || undefined, status: query.status || undefined })
    if (version !== requestId) return
    Object.assign(result, data)
  } catch (err) {
    if (version === requestId) error.value = err.userMessage
  } finally {
    if (version === requestId) loading.value = false
  }
}
function filter() { query.page = 1; load() }
function handlePageChange(newPage, newSize) {
  if (newSize !== lastSize) { lastSize = newSize; query.size = newSize; query.page = 1 } else { query.page = newPage }
  load()
}
onMounted(load)
onUnmounted(() => { requestId++ })
</script>
<template>
  <div class="page-heading">
    <div>
      <h1>AI 调用日志</h1>
      <span class="muted">记录每次 AI 调用的类型、状态、耗时与结构化结果；不保存密钥、原始提示词和完整描述。</span>
    </div>
    <el-button :loading="loading" @click="load">刷新日志</el-button>
  </div>
  <div class="toolbar">
    <el-select v-model="query.type" clearable value-on-clear="" placeholder="全部类型" aria-label="调用类型" :disabled="loading" @change="filter">
      <el-option v-for="(label, value) in types" :key="value" :label="label" :value="value" />
    </el-select>
    <el-select v-model="query.status" clearable value-on-clear="" placeholder="全部状态" aria-label="调用状态" :disabled="loading" @change="filter">
      <el-option v-for="(label, value) in statuses" :key="value" :label="label" :value="value" />
    </el-select>
  </div>
  <el-card shadow="never">
    <el-alert v-if="error" :title="error" type="error" :closable="false" class="error-message" />
    <div class="table-wrap" v-loading="loading">
      <el-table :data="result.records" empty-text="暂无 AI 调用记录" style="min-width: 980px">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="类型" width="110"><template #default="{ row }">{{ types[row.callType] || row.callType }}</template></el-table-column>
        <el-table-column prop="userId" label="用户" width="80" />
        <el-table-column prop="productId" label="商品" width="80"><template #default="{ row }">{{ row.productId ?? '-' }}</template></el-table-column>
        <el-table-column prop="model" label="模型" width="130" />
        <el-table-column label="状态" width="120"><template #default="{ row }">{{ statuses[row.status] || row.status }}</template></el-table-column>
        <el-table-column prop="errorCode" label="错误码" width="150"><template #default="{ row }">{{ row.errorCode || '-' }}</template></el-table-column>
        <el-table-column label="风险" width="80"><template #default="{ row }">{{ row.riskLevel ? levels[row.riskLevel] : '-' }}</template></el-table-column>
        <el-table-column prop="latencyMs" label="耗时(ms)" width="100" />
        <el-table-column label="结果摘要" min-width="240"><template #default="{ row }"><span class="muted small">{{ row.resultJson }}</span></template></el-table-column>
        <el-table-column label="时间" width="180"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
      </el-table>
    </div>
    <el-pagination v-model:current-page="query.page" v-model:page-size="query.size" :page-sizes="[10, 20, 50, 100]" :total="result.total" :disabled="loading" layout="total, sizes, prev, pager, next" @change="handlePageChange" />
  </el-card>
</template>

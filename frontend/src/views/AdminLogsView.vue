<script setup>
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import { adminApi } from '@/api'
const query = reactive({ page: 1, size: 20 })
const result = reactive({ records: [], total: 0 })
const loading = ref(false)
const error = ref('')
let requestId = 0
let lastSize = query.size
const actions = { DISABLE_USER: '禁用用户', ENABLE_USER: '恢复用户', CREATE_CATEGORY: '新增分类', UPDATE_CATEGORY: '修改分类', BLOCK_PRODUCT: '违规下架商品' }
const targets = { USER: '用户', PRODUCT: '商品', CATEGORY: '分类', REPORT: '举报' }
const formatTime = (time) =>
  new Date(time).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
async function load() {
  const version = ++requestId
  loading.value = true
  error.value = ''
  try {
    const data = await adminApi.logs(query)
    if (version !== requestId) return
    Object.assign(result, data)
  } catch (err) {
    if (version === requestId) error.value = err.userMessage
  } finally {
    if (version === requestId) loading.value = false
  }
}
onMounted(load)
onUnmounted(() => { requestId++ })
function handlePageChange(newPage, newSize) {
  if (newSize !== lastSize) {
    lastSize = newSize
    query.size = newSize
    query.page = 1
  } else {
    query.page = newPage
  }
  load()
}
</script>
<template>
  <div class="page-heading">
    <div>
      <h1>管理操作日志</h1>
      <span class="muted">记录管理员对平台资源的操作。时间以 UTC+8 显示。</span>
    </div>
    <el-button :loading="loading" @click="load">刷新日志</el-button>
  </div>
  <el-card shadow="never">
    <el-alert v-if="error" :title="error" type="error" :closable="false" class="error-message" />
    <div class="table-wrap" v-loading="loading">
      <el-table :data="result.records" empty-text="暂无管理操作记录" style="min-width: 850px">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="adminId" label="管理员 ID" width="110" />
        <el-table-column label="操作" width="140">
          <template #default="{ row }">{{ actions[row.action] || row.action }}</template>
        </el-table-column>
        <el-table-column label="操作对象" width="130">
          <template #default="{ row }">{{ targets[row.targetType] || row.targetType }} #{{ row.targetId }}</template>
        </el-table-column>
        <el-table-column prop="reason" label="操作原因" min-width="210" />
        <el-table-column label="操作时间" width="200">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
    </div>
    <el-pagination
      v-model:current-page="query.page"
      v-model:page-size="query.size"
      :page-sizes="[10, 20, 50, 100]"
      :total="result.total"
      :disabled="loading"
      layout="total, sizes, prev, pager, next"
      @change="handlePageChange"
    />
  </el-card>
</template>

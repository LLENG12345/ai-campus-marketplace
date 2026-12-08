<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { notificationsApi, notificationTypes } from '@/api/notifications'
import { useNotificationsStore } from '@/stores/notifications'
const router = useRouter()
const store = useNotificationsStore()
const rows = ref([]); const total = ref(0); const page = ref(1)
const loading = ref(false); const error = ref(''); const markingAll = ref(false)
let request = 0
async function load() {
  const id = ++request; loading.value = true; error.value = ''
  try {
    const result = await notificationsApi.list({ page: page.value, size: 20 })
    if (id !== request) return
    rows.value = result.records; total.value = result.total
    if (!rows.value.length && page.value > 1) {
      const next = Math.max(1, Math.ceil(total.value / 20))
      if (next < page.value) { page.value = next; await load() }
    }
  } catch (e) { if (id === request) error.value = e.userMessage || '通知加载失败' }
  finally { if (id === request) loading.value = false }
}
async function open(row) {
  if (!row.read) {
    try { await notificationsApi.markRead(row.id); row.read = true; store.refresh(true) }
    catch { /* request layer displays the error */ }
  }
  if (row.refType === 'TRADE' && row.refId) await router.push(`/trades/${row.refId}`)
  else if (row.refType === 'PRODUCT' && row.refId) await router.push(`/products/${row.refId}`)
}
async function markAll() {
  if (markingAll.value) return
  markingAll.value = true
  try {
    await notificationsApi.markAllRead()
    rows.value.forEach((row) => { row.read = true })
    store.refresh(true)
  } catch { /* request layer displays the error */ }
  finally { markingAll.value = false }
}
onMounted(() => { load(); store.refresh(true) })
onUnmounted(() => { request++ })
</script>
<template>
  <div class="page-heading"><div><p class="eyebrow">个人中心</p><h1>通知中心</h1><p class="muted">交易进展与平台处理结果都会在这里提醒你。</p></div><div class="actions"><el-button :disabled="rows.every(r => r.read)" :loading="markingAll" @click="markAll">全部已读</el-button><el-button :loading="loading" @click="load">刷新</el-button></div></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button @click="load">重试</el-button></el-alert>
  <div v-loading="loading" class="catalog-area" aria-live="polite">
    <el-table v-if="rows.length" :data="rows" row-class-name="notification-row" @row-click="open" class="notification-table">
      <el-table-column label="" width="48"><template #default="{ row }"><span v-if="!row.read" class="unread-dot" aria-hidden="true"></span></template></el-table-column>
      <el-table-column label="类型" width="120"><template #default="{ row }"><el-tag size="small" :type="row.read ? 'info' : 'primary'">{{ notificationTypes[row.type] || row.type }}</el-tag></template></el-table-column>
      <el-table-column label="内容" min-width="280"><template #default="{ row }"><div :class="{ 'is-unread': !row.read }"><strong>{{ row.title }}</strong><p class="muted small">{{ row.content }}</p></div></template></el-table-column>
      <el-table-column label="时间" width="170"><template #default="{ row }"><span class="muted small">{{ new Date(row.createdAt).toLocaleString('zh-CN') }}</span></template></el-table-column>
    </el-table>
    <el-empty v-else-if="!loading && !error" description="还没有通知" />
  </div>
  <el-pagination v-if="total > 20" v-model:current-page="page" :total="total" :page-size="20" :disabled="loading" layout="prev, pager, next, total" @current-change="load" />
</template>

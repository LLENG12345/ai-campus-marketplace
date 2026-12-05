<script setup>
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { adminApi } from '@/api'
const keyword = ref('')
const query = reactive({ keyword: '', page: 1, size: 20 })
const result = reactive({ records: [], total: 0 })
const loading = ref(false)
const error = ref('')
const dialog = ref(false)
const selected = ref(null)
const reason = reactive({ value: '' })
const reasonForm = ref()
const submitting = ref(false)
const operationError = ref('')
let requestId = 0
let lastSize = query.size
const rules = {
  value: [
    {
      required: true,
      whitespace: true,
      max: 255,
      message: '请填写 1～255 字操作原因',
      trigger: 'blur',
    },
  ],
}
async function load() {
  const version = ++requestId
  loading.value = true
  error.value = ''
  try {
    const data = await adminApi.users(query)
    if (version !== requestId) return
    Object.assign(result, data)
  } catch (err) {
    if (version === requestId) error.value = err.userMessage
  } finally {
    if (version === requestId) loading.value = false
  }
}
async function search() {
  query.keyword = keyword.value.trim()
  query.page = 1
  await load()
}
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
function open(user) {
  selected.value = user
  reason.value = ''
  operationError.value = ''
  dialog.value = true
  reasonForm.value?.clearValidate()
}
async function change() {
  if (submitting.value || !(await reasonForm.value.validate().catch(() => false))) return
  submitting.value = true
  operationError.value = ''
  try {
    await adminApi.status(selected.value.id, {
      enabled: !selected.value.enabled,
      reason: reason.value,
    })
    dialog.value = false
    ElMessage.success('用户状态已更新，操作已记录')
    await load()
  } catch (err) {
    operationError.value = err.userMessage
  } finally {
    submitting.value = false
  }
}
onMounted(load)
onUnmounted(() => { requestId++ })
</script>
<template>
  <div class="page-heading">
    <div>
      <h1>用户管理</h1>
      <span class="muted">查询校园账号，禁用或恢复普通用户。每次操作都需填写原因。</span>
    </div>
  </div>
  <el-card shadow="never">
    <form class="toolbar" @submit.prevent="search">
      <el-input
        v-model="keyword"
        aria-label="搜索用户"
        placeholder="用户名、邮箱或昵称"
        clearable
        maxlength="100"
        :disabled="loading"
      />
      <el-button native-type="submit" type="primary" :loading="loading">搜索</el-button>
    </form>
    <el-alert v-if="error" :title="error" type="error" :closable="false" class="error-message" />
    <div class="table-wrap" v-loading="loading">
      <el-table :data="result.records" empty-text="没有匹配的用户" style="min-width: 780px">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="username" label="用户名" min-width="130" />
        <el-table-column prop="email" label="邮箱" min-width="190" />
        <el-table-column prop="nickname" label="昵称" min-width="120" />
        <el-table-column label="角色" width="100">
          <template #default="{ row }">{{ row.role === 'ADMIN' ? '管理员' : '普通用户' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'danger'">
              {{ row.enabled ? '正常' : '已禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="110">
          <template #default="{ row }">
            <el-button
              v-if="row.role === 'USER'"
              :type="row.enabled ? 'danger' : 'primary'"
              link
              :disabled="loading"
              @click="open(row)"
            >
              {{ row.enabled ? '禁用' : '恢复' }}
            </el-button>
            <span v-else class="muted">受保护</span>
          </template>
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
  <el-dialog
    v-model="dialog"
    :title="`${selected?.enabled ? '禁用' : '恢复'}用户：${selected?.username || ''}`"
    width="min(480px, 92vw)"
    :close-on-click-modal="!submitting"
    :close-on-press-escape="!submitting"
    :show-close="!submitting"
  >
    <p class="muted">
      {{
        selected?.enabled
          ? '禁用后，该用户无法登录，已有会话也将失效。'
          : '恢复后，用户需要重新登录。'
      }}
    </p>
    <el-alert
      v-if="operationError"
      :title="operationError"
      type="error"
      :closable="false"
      class="error-message"
    />
    <el-form
      ref="reasonForm"
      :model="reason"
      :rules="rules"
      label-position="top"
      @submit.prevent="change"
    >
      <el-form-item label="操作原因" prop="value">
        <el-input
          v-model="reason.value"
          type="textarea"
          :rows="3"
          maxlength="255"
          show-word-limit
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="dialog = false">取消</el-button>
      <el-button
        :type="selected?.enabled ? 'danger' : 'primary'"
        :loading="submitting"
        @click="change"
      >
        确认{{ selected?.enabled ? '禁用' : '恢复' }}
      </el-button>
    </template>
  </el-dialog>
</template>

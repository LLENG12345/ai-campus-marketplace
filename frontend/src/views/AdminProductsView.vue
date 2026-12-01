<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { catalogAdminApi, statuses, money } from '@/api/catalog'
const rows = ref([]); const categories = ref([]); const total = ref(0); const loading = ref(false); const saving = ref(false); const error = ref(''); const dialog = ref(false); const target = ref(null); const formRef = ref(); const form = reactive({ reason: '' })
const filters = reactive({ categoryId: '', status: '', page: 1, size: 20 })
const rules = { reason: [{ required: true, whitespace: true, max: 255, message: '请填写下架原因', trigger: 'blur' }] }
async function load() {
  loading.value = true; error.value = ''
  try { const result = await catalogAdminApi.products({ ...filters, status: filters.status || undefined, categoryId: filters.categoryId || undefined }); rows.value = result.records; total.value = result.total }
  catch (e) { error.value = e.userMessage || '加载失败' }
  finally { loading.value = false }
}
function filter() { filters.page = 1; load() }
function open(row) { target.value = row; form.reason = ''; dialog.value = true }
async function block() {
  if (saving.value || !(await formRef.value.validate().catch(() => false))) return
  saving.value = true
  try { await catalogAdminApi.block(target.value.id, form.reason); dialog.value = false; ElMessage.success('商品已违规下架并记录原因'); await load() }
  catch { /* request layer reports errors */ }
  finally { saving.value = false }
}
onMounted(async () => { await load(); try { categories.value = await catalogAdminApi.categories() } catch { /* request layer reports errors */ } })
</script>
<template>
  <div class="page-heading"><div><h1>商品管理</h1><p class="muted">查看各状态商品，对违规内容进行下架处理。</p></div><el-button @click="load">刷新</el-button></div>
  <div class="toolbar"><el-select v-model="filters.status" clearable placeholder="全部状态" aria-label="商品状态" @change="filter"><el-option v-for="(label, value) in statuses" :key="value" :label="label" :value="value" /></el-select><el-select v-model="filters.categoryId" clearable placeholder="全部分类" aria-label="商品分类" @change="filter"><el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" /></el-select></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div class="table-wrap"><el-table :data="rows" v-loading="loading" empty-text="暂无符合条件的商品">
    <el-table-column prop="id" label="ID" width="80" /><el-table-column label="商品" min-width="200"><template #default="{ row }"><RouterLink :to="`/products/${row.id}`">{{ row.title }}</RouterLink><p class="muted small">{{ row.categoryName }}</p></template></el-table-column>
    <el-table-column label="卖家" min-width="140"><template #default="{ row }">{{ row.seller.nickname }}（{{ row.seller.id }}）</template></el-table-column>
    <el-table-column label="价格" width="120"><template #default="{ row }">¥{{ money(row.price) }}</template></el-table-column><el-table-column label="状态" width="120"><template #default="{ row }">{{ statuses[row.status] }}</template></el-table-column>
    <el-table-column label="操作" width="150"><template #default="{ row }"><el-button v-if="['DRAFT', 'ON_SALE', 'OFF_SHELF'].includes(row.status)" type="danger" plain @click="open(row)">违规下架</el-button><span v-else class="muted">当前不可下架</span></template></el-table-column>
  </el-table></div>
  <el-pagination v-if="total > filters.size" v-model:current-page="filters.page" :total="total" :page-size="filters.size" layout="prev, pager, next, total" @current-change="load" />
  <el-dialog v-model="dialog" title="违规下架" width="min(480px, 94vw)" :close-on-click-modal="!saving" :close-on-press-escape="!saving" :show-close="!saving" destroy-on-close>
    <p>{{ target?.title }}</p><p class="muted">下架后将停止公开展示，卖家无法自行恢复。</p>
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="block"><el-form-item label="下架原因" prop="reason"><el-input v-model="form.reason" type="textarea" maxlength="255" show-word-limit /></el-form-item><el-button type="danger" :loading="saving" native-type="submit">确认下架并记录</el-button></el-form>
  </el-dialog>
</template>

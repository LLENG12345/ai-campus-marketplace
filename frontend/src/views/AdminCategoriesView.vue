<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { catalogAdminApi } from '@/api/catalog'
const rows = ref([]); const loading = ref(false); const saving = ref(false); const dialog = ref(false); const error = ref(''); const formRef = ref()
const form = reactive({ id: null, name: '', enabled: true, sortOrder: 0, reason: '' })
const rules = {
  name: [{ required: true, whitespace: true, max: 40, message: '请输入 1～40 字分类名称', trigger: 'blur' }],
  sortOrder: [{ required: true, type: 'number', min: 0, max: 9999, message: '请输入 0～9999 的显示顺序', trigger: 'change' }],
  reason: [{ required: true, whitespace: true, max: 255, message: '请填写操作原因', trigger: 'blur' }],
}
async function load() {
  loading.value = true; error.value = ''
  try { rows.value = await catalogAdminApi.categories() }
  catch (e) { error.value = e.userMessage || '加载失败' }
  finally { loading.value = false }
}
function open(row) { Object.assign(form, { id: row?.id || null, name: row?.name || '', enabled: row?.enabled ?? true, sortOrder: row?.sortOrder ?? 0, reason: '' }); dialog.value = true }
async function save() {
  if (saving.value || !(await formRef.value.validate().catch(() => false))) return
  saving.value = true
  try { const { id, ...data } = form; await catalogAdminApi.saveCategory(id, data); dialog.value = false; ElMessage.success('分类已保存'); await load() }
  catch { /* request layer reports errors */ }
  finally { saving.value = false }
}
onMounted(load)
</script>
<template>
  <div class="page-heading"><div><h1>商品分类</h1><p class="muted">停用分类不会删除已有商品的分类信息。</p></div><el-button type="primary" @click="open(null)">新增分类</el-button></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button @click="load">重新加载</el-button></el-alert>
  <div class="table-wrap"><el-table :data="rows" v-loading="loading" empty-text="暂无分类" style="min-width: 600px">
    <el-table-column prop="name" label="名称" min-width="160" /><el-table-column prop="sortOrder" label="顺序" width="100" /><el-table-column label="状态" width="120"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag></template></el-table-column><el-table-column label="操作" width="120"><template #default="{ row }"><el-button @click="open(row)">编辑</el-button></template></el-table-column>
  </el-table></div>
  <el-dialog v-model="dialog" :title="form.id ? '编辑分类' : '新增分类'" width="min(480px, 94vw)" :close-on-click-modal="!saving" :close-on-press-escape="!saving" :show-close="!saving" destroy-on-close>
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="save">
      <el-form-item label="分类名称" prop="name"><el-input v-model="form.name" maxlength="40" /></el-form-item>
      <el-form-item label="显示顺序" prop="sortOrder"><el-input-number v-model="form.sortOrder" :min="0" :max="9999" :precision="0" :value-on-clear="0" /></el-form-item>
      <el-form-item label="启用状态"><el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" /></el-form-item>
      <el-form-item label="操作原因" prop="reason"><el-input v-model="form.reason" type="textarea" maxlength="255" show-word-limit /></el-form-item>
      <div class="actions"><el-button :disabled="saving" @click="dialog = false">取消</el-button><el-button type="primary" native-type="submit" :loading="saving">保存并记录</el-button></div>
    </el-form>
  </el-dialog>
</template>

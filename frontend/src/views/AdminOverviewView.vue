<script setup>
import { onMounted, ref } from 'vue'
import { adminApi } from '@/api'
const data = ref(null); const loading = ref(false); const error = ref('')
async function load() {
  if (loading.value) return
  loading.value = true; error.value = ''
  try { data.value = await adminApi.overview() }
  catch (e) { error.value = e.userMessage || '统计暂不可用'; data.value = null }
  finally { loading.value = false }
}
onMounted(load)
</script>
<template>
  <div class="page-heading"><div><h1>基础概览</h1><p class="muted">来自数据库的当前统计，刷新后更新。</p></div><el-button :loading="loading" @click="load">刷新统计</el-button></div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <el-skeleton v-if="loading && !data" :rows="3" animated />
  <el-row v-if="data" v-loading="loading" :gutter="20" class="section-gap">
    <el-col :xs="24" :sm="8"><el-card shadow="never"><el-statistic title="用户数量" :value="data?.userCount ?? 0" /><p class="muted small">全部已注册账号，包含管理员及禁用账号。</p></el-card></el-col>
    <el-col :xs="24" :sm="8"><el-card shadow="never"><el-statistic title="商品数量" :value="data?.productCount ?? 0" /><p class="muted small">全部商品记录，包含草稿、违规及逻辑删除商品。</p></el-card></el-col>
    <el-col :xs="24" :sm="8"><el-card shadow="never"><el-statistic title="已完成交易数量" :value="data?.completedTradeCount ?? 0" /><p class="muted small">仅计入 COMPLETED，取消、拒绝及待处理均不计入。</p></el-card></el-col>
  </el-row>
  <p v-if="!data && !loading" class="muted">暂无可展示的统计数据，请刷新重试。</p>
</template>

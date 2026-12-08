<script setup>
import UserLayout from './UserLayout.vue'
</script>
<template>
  <UserLayout>
    <p class="eyebrow">平台管理</p>
    <nav class="nav admin-nav" aria-label="后台导航">
      <RouterLink to="/admin/overview">基础概览</RouterLink>
      <RouterLink to="/admin/users">用户管理</RouterLink>
      <RouterLink to="/admin/products">商品管理</RouterLink>
      <RouterLink to="/admin/trades">交易管理</RouterLink>
      <RouterLink to="/admin/categories">商品分类</RouterLink>
      <RouterLink to="/admin/operation-logs">管理操作日志</RouterLink>
      <RouterLink to="/admin/ai-logs">AI 调用日志</RouterLink>
      <RouterLink to="/admin/reports">举报管理</RouterLink>
    </nav>
    <RouterView />
  </UserLayout>
</template>

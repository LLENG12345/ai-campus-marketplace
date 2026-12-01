<script setup>
import { useAuthStore } from '@/stores/auth'
const auth = useAuthStore()
</script>
<template>
  <section class="hero">
    <p class="eyebrow">AI 校园二手交易平台</p>
    <h1>
      闲置有新去处，
      <br />
      校园有更多可能。
    </h1>
    <p class="muted">
      从一本读完的教材，到一件用不上的好物。
      <br />
      和同校同学分享物品的下一段故事。
    </p>
    <div class="actions">
      <RouterLink
        :to="auth.user ? '/profile' : '/register'"
        class="el-button el-button--primary el-button--large"
      >
        {{ auth.user ? '进入个人中心' : '创建校园账号' }}
      </RouterLink>
      <RouterLink v-if="!auth.user" to="/login" class="el-button el-button--large">
        已有账号，去登录
      </RouterLink>
    </div>
  </section>
  <div class="page-heading">
    <div>
      <h2>从这里开始</h2>
      <span class="muted">账号与个人中心已开放，商品功能将在下一轮上线。</span>
    </div>
    <el-tag type="info">第一轮 · 基础服务</el-tag>
  </div>
  <section class="grid" aria-label="平台服务">
    <el-card shadow="never">
      <h3>管理你的校园名片</h3>
      <p class="muted">维护昵称、学校和联系方式。联系方式仅在个人资料中查看。</p>
      <RouterLink :to="auth.user ? '/profile' : '/login'">前往个人中心 →</RouterLink>
    </el-card>
    <el-card shadow="never">
      <h3>发现校园好物</h3>
      <p class="muted">教材、数码与生活用品，让闲置在校园里继续发挥价值。</p>
      <el-tag type="info">商品浏览暂未开放</el-tag>
    </el-card>
    <el-card shadow="never">
      <h3>更轻松地分享闲置</h3>
      <p class="muted">后续将支持商品发布与 AI 辅助，帮助你更清晰地介绍物品。</p>
      <el-tag type="info">发布与 AI 暂未开放</el-tag>
    </el-card>
  </section>
</template>

<template>
  <el-result icon="info" title="页面不存在" sub-title="请检查地址，或返回首页继续浏览。">
    <template #extra>
      <RouterLink to="/" class="el-button el-button--primary">返回首页</RouterLink>
    </template>
  </el-result>
</template>

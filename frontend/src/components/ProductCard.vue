<script setup>
import { conditions, money } from '@/api/catalog'
defineProps({ product: { type: Object, required: true } })
</script>
<template>
  <RouterLink :to="`/products/${product.id}`" class="product-card">
    <div class="product-cover">
      <img v-if="product.images.length" :src="product.images[0].url" :alt="product.title" loading="lazy" />
      <span v-else class="muted">暂无图片</span>
    </div>
    <div class="product-card-body">
      <span class="muted small">{{ product.categoryName }} · {{ conditions[product.condition] }}</span>
      <h3>{{ product.title }}</h3>
      <strong class="price">¥{{ money(product.price) }}</strong>
      <p class="muted small location">{{ product.location }}</p>
      <span class="muted small">{{ product.seller.nickname }}</span>
    </div>
  </RouterLink>
</template>

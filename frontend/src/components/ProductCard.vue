<script setup>
import { conditions, money, statuses } from '@/api/catalog'
import FavoriteButton from './FavoriteButton.vue'
defineProps({ product: { type: Object, required: true }, detailAccessible: { type: Boolean, default: true }, showFavorite: { type: Boolean, default: true } })
const emit = defineEmits(['favorite-change'])
</script>
<template>
  <article class="product-tile">
  <component :is="detailAccessible ? 'RouterLink' : 'div'" :to="detailAccessible ? `/products/${product.id}` : undefined" class="product-card">
    <div class="product-cover">
      <img v-if="product.images.length" :src="product.images[0].url" :alt="product.title" loading="lazy" />
      <span v-else class="muted">暂无图片</span>
    </div>
    <div class="product-card-body">
      <span class="muted small">{{ product.categoryName }} · {{ conditions[product.condition] }}</span>
      <h3>{{ product.title }}</h3>
      <el-tag v-if="product.status !== 'ON_SALE'" type="info" size="small">{{ statuses[product.status] }}</el-tag>
      <strong class="price">¥{{ money(product.price) }}</strong>
      <p class="muted small location">{{ product.location }}</p>
      <span class="muted small">{{ product.seller.nickname }}</span>
    </div>
  </component>
  <div v-if="showFavorite" class="product-favorite"><FavoriteButton :product-id="product.id" :favorited="product.favorited" @change="emit('favorite-change', $event)" /></div>
  </article>
</template>

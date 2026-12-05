<script setup>
import { computed } from 'vue'
import { tradeStatuses } from '@/api/trades'
const props = defineProps({ status: { type: String, required: true } })
const type = computed(() => ({ PENDING: 'warning', ACCEPTED: 'primary', COMPLETED: 'success', REJECTED: 'info', CANCELLED: 'info' })[props.status] || 'info')
</script>
<template><el-tag :type="type">{{ tradeStatuses[status] || status }}</el-tag></template>

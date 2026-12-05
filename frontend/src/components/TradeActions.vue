<script setup>
import { onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { tradesApi } from '@/api/trades'
const props = defineProps({ trade: { type: Object, required: true }, disabled: Boolean })
const emit = defineEmits(['updated'])
const busy = ref(false)
let alive = true
onUnmounted(() => { alive = false })
async function act(action) {
  if (busy.value || props.disabled) return
  const tradeId = props.trade.id
  busy.value = true
  try {
    let reason
    if (['reject', 'cancel'].includes(action)) {
      const result = await ElMessageBox.prompt(action === 'reject' ? '请填写拒绝原因。' : '请与对方沟通后填写取消原因。', action === 'reject' ? '拒绝申请' : '取消交易', {
        inputType: 'textarea', inputPlaceholder: '原因为 1～255 字', confirmButtonText: '确认操作', cancelButtonText: '返回',
        inputValidator: (value) => !!value?.trim() && value.length <= 255 || '请填写 1～255 字原因',
      })
      reason = result.value.trim()
    } else {
      await ElMessageBox.confirm(action === 'accept' ? '接受后商品将预订给这位买家，其他待处理申请会关闭。确定接受？' : '请确认已收到物品并完成线下交付。确认后商品将标记售出，交易不可撤回。', action === 'accept' ? '接受申请' : '确认交易完成', {
        type: 'warning', confirmButtonText: '确认操作', cancelButtonText: '返回',
      })
    }
    if (!alive || props.trade.id !== tradeId) return
    await tradesApi[action](tradeId, reason)
    if (!alive) return
    ElMessage.success('交易状态已更新')
    emit('updated')
  } catch (error) {
    if (alive && error?.response?.status === 409) emit('updated')
    // Shared HTTP errors are displayed by the request layer; closing a confirmation is harmless.
  } finally { if (alive) busy.value = false }
}
</script>
<template>
  <div class="actions trade-actions">
    <el-button v-if="trade.actions.accept" type="primary" :loading="busy" :disabled="disabled" @click="act('accept')">接受申请</el-button>
    <el-button v-if="trade.actions.reject" :loading="busy" :disabled="disabled" @click="act('reject')">拒绝申请</el-button>
    <el-button v-if="trade.actions.cancel" plain :loading="busy" :disabled="disabled" @click="act('cancel')">{{ trade.status === 'PENDING' ? '撤回申请' : '取消交易' }}</el-button>
    <el-button v-if="trade.actions.complete" type="primary" :loading="busy" :disabled="disabled" @click="act('complete')">确认完成</el-button>
  </div>
</template>

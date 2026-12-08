<script setup>
import { computed, onMounted, ref } from 'vue'
import { aiApi } from '@/api/ai'

const props = defineProps({
  title: { type: String, default: '' },
  description: { type: String, default: '' },
  condition: { type: String, default: 'GOOD' },
  price: { type: [Number, String], default: 0 },
  originalPrice: { type: [Number, String], default: null },
  location: { type: String, default: '' },
  productId: { type: [Number, String], default: null },
  busy: { type: Boolean, default: false },
  conditions: { type: Object, default: () => ({}) },
})
const emit = defineEmits(['update:categoryId', 'update:description', 'risk'])

const status = ref(null)
const statusError = ref('')
const available = computed(() => status.value?.enabled === true)
// 与后端 AiContentHash 对齐的轻量规范化，仅用于前端判断“结果是否已过期”。
const normalize = (value) =>
  String(value || '')
    .trim()
    .replace(/[\s\u3000]+/g, ' ')
    .toLowerCase()
const snapshot = () => normalize(props.title) + '\n' + normalize(props.description)

const classifyLoading = ref(false)
const classifyError = ref('')
const suggestion = ref(null)
const describeLoading = ref(false)
const describeError = ref('')
const preview = ref(null)
const describeMode = ref('GENERATE')
const riskLoading = ref(false)
const riskError = ref('')
const risk = ref(null)
const riskAt = ref('')

const riskStale = computed(
  () => !!risk.value && riskAt.value !== snapshot(),
)

onMounted(async () => {
  try {
    status.value = await aiApi.status()
  } catch (error) {
    statusError.value = error.userMessage || 'AI 服务状态未知'
  }
})

async function classify() {
  if (classifyLoading.value || props.busy) return
  classifyError.value = ''
  suggestion.value = null
  if (!props.title.trim() || !props.description.trim()) {
    classifyError.value = '请先填写商品标题和描述，再让 AI 推荐分类'
    return
  }
  classifyLoading.value = true
  try {
    suggestion.value = await aiApi.classify({
      title: props.title.trim(),
      description: props.description.trim(),
    })
  } catch (error) {
    classifyError.value = error.userMessage || '分类推荐失败'
  } finally {
    classifyLoading.value = false
  }
}

function adoptCategory(categoryId) {
  emit('update:categoryId', categoryId)
}

async function describe(mode, refresh = false) {
  if (describeLoading.value || props.busy) return
  describeError.value = ''
  preview.value = null
  if (!props.title.trim()) {
    describeError.value = '请先填写商品标题'
    return
  }
  if (mode === 'POLISH' && !props.description.trim()) {
    describeError.value = '润色需要先填写现有描述'
    return
  }
  describeMode.value = mode
  describeLoading.value = true
  try {
    preview.value = await aiApi.describe({
      mode,
      title: props.title.trim(),
      condition: props.condition,
      price: Number(props.price) || 0,
      originalPrice: props.originalPrice === null || props.originalPrice === '' ? null : Number(props.originalPrice),
      location: props.location || null,
      description: props.description || null,
      refresh,
    })
  } catch (error) {
    describeError.value = error.userMessage || '描述生成失败'
  } finally {
    describeLoading.value = false
  }
}

function adoptDescription() {
  if (!preview.value) return
  emit('update:description', preview.value.description)
}

async function checkRisk(options = {}) {
  if (riskLoading.value || (props.busy && !options.force)) return null
  riskError.value = ''
  if (!props.title.trim() || !props.description.trim()) {
    riskError.value = '请先填写商品标题和描述'
    return null
  }
  riskLoading.value = true
  const checkedSnapshot = snapshot()
  // 上架新建商品时父组件先创建草稿再传入 productId，使高风险记录能关联到商品供管理端复核。
  const reviewProductId = options.productId || props.productId
  try {
    const result = await aiApi.riskCheck({
      title: props.title.trim(),
      description: props.description.trim(),
      productId: reviewProductId ? Number(reviewProductId) : null,
    })
    risk.value = result
    riskAt.value = checkedSnapshot
    emit('risk', result)
    return result
  } catch (error) {
    riskError.value = error.userMessage || '风险预检失败'
    return null
  } finally {
    riskLoading.value = false
  }
}

/** 供父组件在“保存并上架”前调用：返回最新风险结果或 null（AI 未启用时）。
 *  父组件此时已经把 saving 置 true（busy），因此 force 用于跳过该忙碌判定。 */
defineExpose({ available, ensureRisk: checkRisk })

const levelLabel = { LOW: '低风险', MEDIUM: '中风险', HIGH: '高风险' }
const levelType = { LOW: 'success', MEDIUM: 'warning', HIGH: 'danger' }
</script>
<template>
  <el-card v-if="available" shadow="never" class="ai-panel">
    <template #header>
      <div class="ai-head"><strong>AI 助手</strong><span class="muted small">由 DeepSeek 提供，结果仅供参考</span></div>
    </template>

    <section class="ai-block">
      <div class="ai-row">
        <div><strong>智能分类</strong><p class="muted small">根据标题和描述推荐分类，仅在你确认后填入。</p></div>
        <el-button :loading="classifyLoading" :disabled="busy" @click="classify">推荐分类</el-button>
      </div>
      <el-alert v-if="classifyError" :title="classifyError" type="warning" :closable="false" />
      <div v-if="suggestion" class="ai-suggestion">
        <p>
          <template v-if="suggestion.categoryId">
            建议分类：<strong>{{ suggestion.categoryName }}</strong>
          </template>
          <template v-else>未能确定合适分类，请手动选择。</template>
        </p>
        <p v-if="suggestion.reason" class="muted small">{{ suggestion.reason }}</p>
        <div class="ai-actions">
          <el-button v-if="suggestion.categoryId" size="small" type="primary" :disabled="busy" @click="adoptCategory(suggestion.categoryId)">采用此分类</el-button>
          <el-button v-for="alt in suggestion.alternatives" :key="alt.categoryId" size="small" :disabled="busy" @click="adoptCategory(alt.categoryId)">改用 {{ alt.categoryName }}</el-button>
        </div>
      </div>
    </section>

    <section class="ai-block">
      <div class="ai-row">
        <div><strong>描述生成</strong><p class="muted small">先预览，满意后再替换现有描述。</p></div>
        <div class="ai-actions">
          <el-button :loading="describeLoading" :disabled="busy" @click="describe('GENERATE')">生成描述</el-button>
          <el-button :loading="describeLoading" :disabled="busy || !description.trim()" @click="describe('POLISH')">润色现有描述</el-button>
        </div>
      </div>
      <el-alert v-if="describeError" :title="describeError" type="warning" :closable="false" />
      <div v-if="preview" class="ai-suggestion">
        <p class="ai-preview">{{ preview.description }}</p>
        <p v-if="preview.notes" class="muted small">{{ preview.notes }}</p>
        <div class="ai-actions">
          <el-button size="small" type="primary" :disabled="busy" @click="adoptDescription">采用这段描述</el-button>
          <el-button size="small" :disabled="busy || describeLoading" @click="describe(describeMode, true)">重新生成</el-button>
        </div>
      </div>
    </section>

    <section class="ai-block">
      <div class="ai-row">
        <div><strong>内容风险预检</strong><p class="muted small">上架前检查是否含违规或敏感内容；结果为高风控时需二次确认。</p></div>
        <el-button :loading="riskLoading" :disabled="busy" @click="checkRisk">开始检测</el-button>
      </div>
      <el-alert v-if="riskError" :title="riskError" type="warning" :closable="false" />
      <el-alert v-if="riskStale" title="商品内容已修改，当前风险结果已过期，请重新检测。" type="info" :closable="false" />
      <div v-if="risk" class="ai-suggestion">
        <p>
          <el-tag :type="levelType[risk.level]" effect="dark">{{ levelLabel[risk.level] }}</el-tag>
          <span class="muted small"> 检测时间：{{ new Date(risk.checkedAt).toLocaleString('zh-CN', { hour12: false }) }}</span>
        </p>
        <ul v-if="risk.reasons.length" class="ai-list">
          <li v-for="(reason, index) in risk.reasons" :key="index">{{ reason }}</li>
        </ul>
        <ul v-if="risk.suggestions.length" class="ai-list ai-suggestions">
          <li v-for="(item, index) in risk.suggestions" :key="index">{{ item }}</li>
        </ul>
      </div>
    </section>
  </el-card>
</template>
<style scoped>
.ai-panel { margin-bottom: 18px; }
.ai-head { display: flex; align-items: baseline; gap: 10px; }
.ai-block { padding: 12px 0; border-top: 1px solid var(--el-border-color-lighter); }
.ai-block:first-of-type { border-top: 0; padding-top: 0; }
.ai-row { display: flex; justify-content: space-between; gap: 12px; align-items: flex-start; }
.ai-row p { margin: 2px 0 0; }
.ai-actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 8px; }
.ai-suggestion { margin-top: 10px; padding: 10px 12px; border-radius: 8px; background: var(--el-fill-color-lighter); }
.ai-suggestion p { margin: 0 0 6px; }
.ai-preview { white-space: pre-wrap; }
.ai-list { margin: 4px 0; padding-left: 20px; }
.ai-suggestions { color: var(--el-color-primary); }
</style>

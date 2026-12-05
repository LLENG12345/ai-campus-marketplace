<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { messagesApi } from '@/api/messages'
import { useAuthStore } from '@/stores/auth'
import { useMessagesStore } from '@/stores/messages'

const route = useRoute()
const auth = useAuthStore()
const badge = useMessagesStore()
const rawId = computed(() => route.params.id)
const hasRouteId = computed(() => rawId.value !== undefined && rawId.value !== '')
const activeId = computed(() => {
  if (!hasRouteId.value) return null
  const text = String(rawId.value)
  if (!/^[1-9]\d*$/.test(text)) return NaN
  const parsed = Number(text)
  return Number.isSafeInteger(parsed) ? parsed : NaN
})
const conversations = ref([])
const total = ref(0)
const page = ref(1)
const listLoading = ref(false)
const listError = ref('')
const conversation = ref(null)
const records = ref([])
const loading = ref(false)
const loadingOlder = ref(false)
const hasOlder = ref(false)
const threadError = ref('')
const syncError = ref('')
const draft = ref('')
const sending = ref(false)
const sendError = ref('')
const pendingSend = ref(null)
const scrollArea = ref()
const atBottom = ref(true)
const readThrough = ref(0)
const peerReadThrough = ref(0)
let generation = 0
let tailEpoch = 0
let polling = false
let markingRead = false
let listVersion = 0
let timer

function createClientId() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  const bytes = new Uint8Array(16)
  if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
    crypto.getRandomValues(bytes)
  } else {
    for (let i = 0; i < bytes.length; i++) bytes[i] = Math.floor(Math.random() * 256)
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = [...bytes].map((b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

const shortTime = (value) => value ? new Date(value).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' }) : ''
const mine = (message) => message.senderId === auth.user?.id
const isRead = (message) => mine(message) ? message.id <= peerReadThrough.value : message.id <= readThrough.value
const latestId = () => records.value.at(-1)?.id || 0

async function loadInbox() {
  const version = ++listVersion
  listLoading.value = true
  try {
    const result = await messagesApi.inbox({ page: page.value, size: 20 })
    if (version !== listVersion) return
    conversations.value = result.records
    total.value = result.total
    listError.value = ''
    if (conversation.value) {
      const matched = result.records.find(item => item.id === conversation.value.id)
      if (matched) conversation.value = { ...conversation.value, peer: matched.peer }
    }
  } catch (error) { if (version === listVersion) listError.value = error.userMessage || '无法加载会话' }
  finally { if (version === listVersion) listLoading.value = false }
}

function merge(incoming) {
  const unique = new Map(records.value.map(message => [message.id, message]))
  for (const message of incoming) unique.set(message.id, message)
  records.value = [...unique.values()].sort((a, b) => a.id - b.id)
}

async function scrollToBottom() {
  await nextTick()
  if (scrollArea.value) scrollArea.value.scrollTop = scrollArea.value.scrollHeight
  atBottom.value = true
}

async function markVisibleRead() {
  const id = activeId.value
  const throughId = latestId()
  if (!Number.isSafeInteger(id) || loading.value || markingRead || !atBottom.value || document.visibilityState !== 'visible' || throughId <= readThrough.value) return
  const version = generation
  markingRead = true
  try {
    const result = await messagesApi.read(id, throughId)
    if (version !== generation) return
    readThrough.value = Math.max(readThrough.value, result.readThroughId)
    peerReadThrough.value = Math.max(peerReadThrough.value, result.peerReadThroughId)
    conversation.value = result
    const row = conversations.value.find(item => item.id === id)
    if (row) row.unreadCount = result.unreadCount
    await badge.refresh(true)
  } catch (error) { if (version === generation) syncError.value = error.userMessage || '已读状态同步失败，稍后会重试' }
  finally { if (version === generation) markingRead = false }
}

function onScroll() {
  const el = scrollArea.value
  if (!el) return
  atBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 40
  if (atBottom.value) markVisibleRead()
}

async function openConversation() {
  const version = ++generation
  tailEpoch++
  conversation.value = null
  records.value = []
  threadError.value = ''; syncError.value = ''; sendError.value = ''
  draft.value = ''; pendingSend.value = null
  sending.value = false; loadingOlder.value = false; markingRead = false
  readThrough.value = 0; peerReadThrough.value = 0; hasOlder.value = false
  if (!hasRouteId.value) { loading.value = false; return }
  if (!Number.isSafeInteger(activeId.value) || activeId.value < 1) {
    threadError.value = '会话地址不合法'
    loading.value = false
    return
  }
  loading.value = true
  try {
    const [detail, history] = await Promise.all([messagesApi.detail(activeId.value), messagesApi.history(activeId.value)])
    if (version !== generation) return
    conversation.value = detail
    records.value = history.records
    hasOlder.value = history.hasMore
    readThrough.value = history.readThroughId
    peerReadThrough.value = history.peerReadThroughId
    await scrollToBottom()
  } catch (error) { if (version === generation) threadError.value = error.userMessage || '无法打开会话' }
  finally { if (version === generation) { loading.value = false; await markVisibleRead() } }
}

async function loadOlder() {
  if (loadingOlder.value || !records.value.length || !Number.isSafeInteger(activeId.value)) return
  const version = generation
  const epoch = tailEpoch
  const id = activeId.value
  const previousHeight = scrollArea.value?.scrollHeight || 0
  const previousTop = scrollArea.value?.scrollTop || 0
  loadingOlder.value = true
  try {
    const result = await messagesApi.history(id, { beforeId: records.value[0].id })
    if (version !== generation || epoch !== tailEpoch) return
    merge(result.records); hasOlder.value = result.hasMore
    await nextTick()
    if (scrollArea.value) scrollArea.value.scrollTop = previousTop + scrollArea.value.scrollHeight - previousHeight
    syncError.value = ''
  } catch (error) { if (version === generation) syncError.value = error.userMessage || '历史消息加载失败' }
  finally { if (version === generation) loadingOlder.value = false }
}

async function poll() {
  if (polling || document.visibilityState !== 'visible' || !auth.user) return
  polling = true
  const version = generation
  try {
    if (Number.isSafeInteger(activeId.value) && conversation.value && !loading.value) {
      const id = activeId.value
      const result = await messagesApi.history(id, { afterId: latestId() })
      if (version !== generation) return
      const follow = atBottom.value
      merge(result.records)
      readThrough.value = Math.max(readThrough.value, result.readThroughId)
      peerReadThrough.value = Math.max(peerReadThrough.value, result.peerReadThroughId)
      if (result.records.length && follow) await scrollToBottom()
      syncError.value = ''
      await markVisibleRead()
    }
    await Promise.all([loadInbox(), badge.refresh()])
  } catch (error) { if (version === generation) syncError.value = error.userMessage || '消息同步失败，稍后自动重试' }
  finally { polling = false }
}

async function send() {
  if (sending.value || !conversation.value?.peer.enabled || !draft.value.trim() || !Number.isSafeInteger(activeId.value)) return
  const version = generation
  const id = activeId.value
  const text = draft.value.trim()
  if (!pendingSend.value || pendingSend.value.content !== text) {
    pendingSend.value = { content: text, clientId: createClientId() }
  }
  const payload = { ...pendingSend.value }
  sending.value = true; sendError.value = ''
  try {
    const result = await messagesApi.send(id, payload)
    if (version !== generation) return
    merge([result])
    if (draft.value.trim() === text) draft.value = ''
    pendingSend.value = null
    // Fetch messages that may have arrived during sending before acknowledging the tail.
    try {
      const tail = await messagesApi.history(id)
      if (version !== generation) return
      tailEpoch++
      records.value = tail.records
      hasOlder.value = tail.hasMore
      readThrough.value = Math.max(readThrough.value, tail.readThroughId)
      peerReadThrough.value = Math.max(peerReadThrough.value, tail.peerReadThroughId)
      await scrollToBottom()
      await markVisibleRead()
    } catch {
      if (version === generation) syncError.value = '消息已发送，正在等待后续同步；可以点击刷新消息。'
    }
    await loadInbox()
  } catch (error) {
    if (version === generation) {
      sendError.value = error.userMessage || '发送失败，原消息已保留，请重试'
      if (error.response?.status === 409) {
        messagesApi.detail(id).then((detail) => {
          if (version === generation) conversation.value = detail
        }).catch(() => {})
      }
    }
  }
  finally { if (version === generation) sending.value = false }
}

function keydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing && event.keyCode !== 229) {
    event.preventDefault()
    send()
  }
}

function onVisibility() { if (document.visibilityState === 'visible') poll() }
watch(() => route.params.id, openConversation, { immediate: true })
onMounted(() => {
  loadInbox()
  timer = window.setInterval(poll, 3000)
  document.addEventListener('visibilitychange', onVisibility)
  window.addEventListener('focus', onVisibility)
})
onUnmounted(() => {
  generation++; listVersion++
  clearInterval(timer)
  document.removeEventListener('visibilitychange', onVisibility)
  window.removeEventListener('focus', onVisibility)
})
</script>

<template>
  <div class="page-heading"><div><p class="eyebrow">和对方聊一聊</p><h1>私信</h1></div><el-button @click="poll">刷新消息</el-button></div>
  <div class="messenger" :class="{ 'has-conversation': hasRouteId }">
    <aside class="conversation-list" :class="{ 'mobile-hidden': hasRouteId }" aria-label="私信会话列表">
      <h2>我的会话<span v-if="badge.unread" class="unread-dot" aria-label="有未读私信"></span></h2>
      <el-alert v-if="listError" :title="listError" type="error" :closable="false"><el-button @click="loadInbox">重试</el-button></el-alert>
      <p v-if="listLoading && !conversations.length" class="muted">正在加载…</p>
      <el-empty v-else-if="!listError && !conversations.length" description="还没有私信，浏览商品后可以联系卖家" />
      <RouterLink v-for="item in conversations" :key="item.id" :to="`/messages/${item.id}`" class="conversation-row" :class="{ selected: activeId === item.id }">
        <el-avatar :src="item.peer.avatarUrl || ''">{{ item.peer.nickname.slice(0, 1) }}</el-avatar>
        <div class="conversation-summary"><div class="conversation-title"><strong>{{ item.peer.nickname }}</strong><span v-if="item.unreadCount > 0" class="unread-dot" :aria-label="`${item.unreadCount} 条未读消息`"></span></div><p class="message-preview">{{ item.preview }}</p><time>{{ shortTime(item.lastMessageAt) }}</time></div>
      </RouterLink>
      <el-pagination v-if="total > 20" v-model:current-page="page" :total="total" :page-size="20" layout="prev, pager, next" @current-change="loadInbox" size="small" />
    </aside>

    <section v-if="hasRouteId" class="conversation-panel" aria-label="私信对话">
      <header class="conversation-header"><RouterLink to="/messages" class="conversation-back">会话列表</RouterLink><template v-if="conversation"><el-avatar :size="36" :src="conversation.peer.avatarUrl || ''">{{ conversation.peer.nickname.slice(0, 1) }}</el-avatar><strong>{{ conversation.peer.nickname }}</strong></template></header>
      <div v-if="threadError" class="thread-error"><el-alert :title="threadError" type="error" :closable="false" /><el-button @click="openConversation">重试</el-button></div>
      <p v-else-if="loading" class="thread-error muted">正在加载对话…</p>
      <template v-else-if="conversation">
        <el-alert v-if="syncError" :title="syncError" type="warning" :closable="false" />
        <div ref="scrollArea" class="chat-scroll" @scroll="onScroll" aria-label="消息记录" tabindex="0">
          <div class="older-messages" v-if="hasOlder"><el-button :loading="loadingOlder" @click="loadOlder">加载更早消息</el-button></div>
          <el-empty v-if="!records.length" description="发送一句问候，开始了解这件物品" />
          <article v-for="message in records" :key="message.id" class="chat-message" :class="{ mine: mine(message) }">
            <time>{{ shortTime(message.createdAt) }}</time>
            <div class="message-line"><p class="message-bubble">{{ message.content }}</p><span class="read-receipt" :class="{ read: isRead(message) }">{{ isRead(message) ? '已读' : '未读' }}</span></div>
          </article>
        </div>
        <el-button v-if="!atBottom" class="new-message-jump" @click="async () => { await scrollToBottom(); await markVisibleRead() }">回到最新消息</el-button>
        <div class="message-compose">
          <el-alert v-if="!conversation.peer.enabled" title="对方账号暂不可用，历史消息仍可查看" type="info" :closable="false" />
          <el-alert v-if="sendError" :title="sendError" type="error" :closable="false" />
          <el-input v-model="draft" type="textarea" :rows="3" maxlength="2000" show-word-limit resize="none" aria-label="私信内容" placeholder="询问商品情况或约定交接细节" :disabled="!conversation.peer.enabled || sending" @keydown="keydown" />
          <div class="compose-footer"><span class="muted small">Enter 发送，Shift + Enter 换行</span><el-button type="primary" :loading="sending" :disabled="!draft.trim() || !conversation.peer.enabled" @click="send">{{ sendError ? '重试发送' : '发送' }}</el-button></div>
        </div>
      </template>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Bot, CalendarCheck, HelpCircle, Paperclip, Send, Settings, Smile, Sparkles } from 'lucide-vue-next'
import { useRoute } from 'vue-router'
import { applicationApi, candidateInsightApi, conversationApi, type CandidateInsight, type ConversationItem, type ConversationMessage } from '@/services/api'
import { applicationStatus } from '@/services/adapters/status.adapter'
import { isConversationRealtimeConnected, onConversationRealtimeEvent, type ConversationRealtimeEvent } from '@/services/conversationRealtime'

const route = useRoute()
const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api'
const emojiOptions = ['😀', '😂', '🙂', '👍', '🎉', '🙏', '💪', '👌', '👏', '🚀', '✨', '✅']
const conversations = ref<ConversationItem[]>([])
const activeId = ref('')
const draft = ref('')
const messages = ref<ConversationMessage[]>([])
const searchKeyword = ref('')
const messageScroller = ref<HTMLElement | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const emojiPicker = ref<HTMLElement | null>(null)
const emojiOpen = ref(false)

const listLoading = ref(false)
const messageLoading = ref(false)
const sending = ref(false)
const inviting = ref(false)
const uploadingAttachment = ref(false)
const listError = ref('')
const messageError = ref('')
const actionError = ref('')
const insight = ref<CandidateInsight | null>(null)
const insightLoading = ref(false)
const insightError = ref('')
const insightLoadedKey = ref('')
let stopRealtime: (() => void) | undefined
let refreshTimer: number | undefined

const filteredConversations = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()
  if (!keyword) return conversations.value
  return conversations.value.filter((item) => {
    const text = [displayName(item), item.jobName, item.participantRole, item.lastMessage].filter(Boolean).join(' ').toLowerCase()
    return text.includes(keyword)
  })
})

const activeConversation = computed(() => {
  return conversations.value.find((item) => conversationKey(item) === activeId.value) || filteredConversations.value[0] || conversations.value[0]
})

const matchScore = computed(() => Math.max(0, Math.min(100, Number(activeConversation.value?.matchScore || 0))))
const activeStatusView = computed(() => applicationStatus(activeConversation.value?.status))
const activeInsightKey = computed(() => {
  const conversation = activeConversation.value
  if (!conversation?.resumeId || !conversation.jobId) return ''
  return [conversation.resumeId, conversation.jobId, conversation.applicationId || '', activeId.value].join(':')
})

onMounted(() => {
  document.addEventListener('click', closeEmojiOnOutsideClick)
  stopRealtime = onConversationRealtimeEvent(handleRealtimeEvent)
  void loadConversations()
  refreshTimer = window.setInterval(refreshActiveConversation, 30000)
})

onUnmounted(() => {
  document.removeEventListener('click', closeEmojiOnOutsideClick)
  stopRealtime?.()
  if (refreshTimer) window.clearInterval(refreshTimer)
})

watch(activeId, (id) => {
  if (id) void loadMessages(id)
})

watch(activeInsightKey, (key) => {
  insight.value = null
  insightError.value = ''
  if (key) void loadCandidateInsight()
})

watch(() => route.query.conversationId, (value) => {
  const id = typeof value === 'string' ? value : ''
  if (id && conversations.value.some((item) => conversationKey(item) === id)) activeId.value = id
})

async function loadConversations(preferredId = activeId.value, silent = false) {
  if (!silent) {
    listLoading.value = true
    listError.value = ''
  }
  try {
    const page = await conversationApi.list({ pageNum: 1, pageSize: 50 })
    conversations.value = page.records || []
    const queryId = typeof route.query.conversationId === 'string' ? route.query.conversationId : ''
    const targetId = queryId || preferredId
    const preferredStillExists = conversations.value.some((item) => conversationKey(item) === targetId)
    activeId.value = preferredStillExists ? targetId : conversations.value[0] ? conversationKey(conversations.value[0]) : ''
    if (!activeId.value) messages.value = []
  } catch {
    if (!silent) {
      listError.value = '请求失败'
      conversations.value = []
      activeId.value = ''
      messages.value = []
    }
  } finally {
    if (!silent) listLoading.value = false
  }
}

async function refreshActiveConversation() {
  if (listLoading.value || messageLoading.value) return
  const preferredId = activeId.value
  await loadConversations(preferredId, true)
  if (isConversationRealtimeConnected()) return
  if (activeId.value) await loadMessages(activeId.value, true)
}

async function loadMessages(conversationId: string, silent = false) {
  if (!silent) messageLoading.value = true
  messageError.value = ''
  actionError.value = ''
  try {
    const page = await conversationApi.messages(conversationId, { pageNum: 1, pageSize: 100 })
    messages.value = page.records || []
    clearUnread(conversationId)
  } catch {
    if (!silent) {
      messageError.value = '请求失败'
      messages.value = []
    }
  } finally {
    if (!silent) messageLoading.value = false
    if (!messageError.value) await scrollToBottom()
  }
}

async function sendMessage() {
  const text = draft.value.trim()
  if (!text || !activeId.value || sending.value) return
  sending.value = true
  actionError.value = ''
  try {
    const created = await conversationApi.sendMessage(activeId.value, text)
    appendMessage(created)
    draft.value = ''
    await loadConversations(activeId.value)
    await scrollToBottom()
  } catch {
    actionError.value = '请求失败'
  } finally {
    sending.value = false
  }
}

async function loadCandidateInsight(force = false) {
  const conversation = activeConversation.value
  const key = activeInsightKey.value
  if (!conversation?.resumeId || !conversation.jobId || !key) {
    insight.value = null
    insightError.value = ''
    return
  }
  if (!force && insightLoadedKey.value === key && (insight.value || insightError.value)) return
  insightLoading.value = true
  insightError.value = ''
  insightLoadedKey.value = key
  try {
    insight.value = await candidateInsightApi.generate(conversation.resumeId, {
      applicationId: conversation.applicationId,
      jobId: conversation.jobId,
      conversationId: activeId.value
    })
  } catch {
    insight.value = null
    insightError.value = '请求失败'
  } finally {
    insightLoading.value = false
  }
}

async function scheduleInterview() {
  const conversation = activeConversation.value
  if (!conversation?.resumeId || !conversation.jobId || !activeId.value || inviting.value) {
    actionError.value = '请求失败'
    return
  }
  inviting.value = true
  actionError.value = ''
  try {
    await applicationApi.invite(conversation.resumeId, conversation.jobId)
    const created = await conversationApi.sendMessage(activeId.value, `已发送面试邀约：${displayName(conversation)} - ${conversation.jobName || '候选岗位'}`)
    appendMessage(created)
    ElMessage.success('邀约成功')
    await loadConversations(activeId.value)
    await scrollToBottom()
  } catch {
    actionError.value = '请求失败'
  } finally {
    inviting.value = false
  }
}

function openFilePicker() {
  if (!activeConversation.value || !activeId.value || uploadingAttachment.value) return
  fileInput.value?.click()
}

async function uploadAttachment(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || !activeId.value || uploadingAttachment.value) return
  uploadingAttachment.value = true
  actionError.value = ''
  try {
    const created = await conversationApi.uploadAttachment(activeId.value, file)
    appendMessage(created)
    await loadConversations(activeId.value)
    await scrollToBottom()
  } catch {
    actionError.value = '请求失败'
  } finally {
    uploadingAttachment.value = false
  }
}

function appendEmoji(emoji: string) {
  if (!activeConversation.value) return
  draft.value += emoji
}

function closeEmojiOnOutsideClick(event: MouseEvent) {
  if (!emojiOpen.value) return
  const target = event.target
  if (target instanceof Node && emojiPicker.value?.contains(target)) return
  emojiOpen.value = false
}

function conversationKey(conversation: ConversationItem) {
  return String(conversation.conversationId || conversation.id || '')
}

function handleRealtimeEvent(event: ConversationRealtimeEvent) {
  if (!event.conversationId) return
  if (event.type === 'message.created' && event.message) {
    if (event.conversationId === activeId.value) {
      appendMessage(event.message)
      void markConversationRead(event.conversationId)
      void scrollToBottom()
    }
    void loadConversations(activeId.value, true)
    notifyUnreadUpdated()
    return
  }
  if (event.type === 'conversation.read') {
    void loadConversations(activeId.value, true)
    notifyUnreadUpdated()
  }
}

function appendMessage(message: ConversationMessage) {
  const exists = messages.value.some((item) => String(item.id) === String(message.id))
  if (!exists) messages.value.push(message)
}

async function markConversationRead(conversationId: string) {
  try {
    await conversationApi.markRead(conversationId)
    clearUnread(conversationId)
    return
  } catch {
    // Compatible with an already-running backend that only marks read while loading messages.
  }
  await conversationApi.messages(conversationId, { pageNum: 1, pageSize: 1, markRead: true })
  clearUnread(conversationId)
}

function clearUnread(conversationId: string) {
  conversations.value = conversations.value.map((item) => conversationKey(item) === conversationId ? { ...item, unreadCount: 0 } : item)
  notifyUnreadUpdated()
}

function notifyUnreadUpdated() {
  window.dispatchEvent(new CustomEvent('tg-conversation-unread-updated'))
}

function displayName(conversation?: ConversationItem) {
  return conversation?.participantName || conversation?.candidateName || conversation?.title || '会话对象'
}

function messageRole(message: ConversationMessage) {
  return message.role || (message.senderType === 'enterprise' ? 'hr' : message.senderType) || 'personal'
}

function isAttachment(message: ConversationMessage) {
  return message.messageType === 'attachment' || Boolean(message.attachmentUrl)
}

function fileUrl(url?: string) {
  if (!url) return '#'
  if (/^https?:\/\//i.test(url)) return url
  const path = url.startsWith('/') ? url : `/${url}`
  return `${API_BASE_URL.replace(/\/$/, '')}${path}`
}

function formatFileSize(size?: number) {
  const value = Number(size || 0)
  if (!value) return ''
  if (value < 1024) return `${value} B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`
  return `${(value / 1024 / 1024).toFixed(1)} MB`
}

async function scrollToBottom() {
  await nextTick()
  const target = messageScroller.value
  if (target) target.scrollTop = target.scrollHeight
}

function formatTime(value?: string) {
  if (!value) return ''
  const normalized = String(value).replace(' ', 'T')
  const date = new Date(normalized)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

function formatConversationTime(conversation: ConversationItem) {
  return formatTime(conversation.lastMessageAt || conversation.time)
}

function insightList(items?: string[]) {
  return Array.isArray(items) ? items.filter(Boolean).slice(0, 3) : []
}

function statusBadgeClass(variant: string) {
  if (variant === 'success') return 'border-[#15803d]/20 bg-[#dcfce7] text-[#15803d]'
  if (variant === 'warning') return 'border-[#b45309]/20 bg-[#fef3c7] text-[#b45309]'
  if (variant === 'error') return 'border-[#ba1a1a]/20 bg-[#ffdad6] text-[#ba1a1a]'
  if (variant === 'info') return 'border-[#0037b0]/20 bg-[#dce1ff] text-[#0037b0]'
  return 'border-[#747686]/20 bg-[#747686]/10 text-[#747686]'
}
</script>

<template>
  <div class="h-[calc(100vh-64px-48px)] overflow-hidden bg-[#f8f9ff] text-[#121c2a]">
    <div class="grid h-full grid-cols-[416px_1fr_416px] gap-6">
      <aside class="overflow-hidden rounded-xl border border-[#c4c5d7] bg-white shadow-sm">
        <div class="flex h-15 items-center justify-between border-b border-[#c4c5d7] px-4 py-4">
          <h2 class="text-[20px] font-semibold leading-7">消息列表</h2>
        </div>
        <div class="border-b border-[#d9e3f6] p-3">
          <label class="relative block">
            <span class="absolute left-3 top-1/2 -translate-y-1/2 text-[#747686]">⌕</span>
            <input v-model="searchKeyword" class="w-full rounded-lg border border-transparent bg-[#eff4ff] py-2.5 pl-10 pr-3 text-[14px] outline-none transition placeholder:text-[#747686] focus:border-[#0037b0] focus:bg-white" placeholder="搜索候选人..." />
          </label>
        </div>
        <div class="custom-scrollbar h-[calc(100vh-64px-48px-125px)] overflow-y-auto">
          <div v-if="listLoading" class="px-5 py-10 text-center text-[14px] font-semibold text-[#0037b0]">加载中...</div>
          <div v-else-if="listError" class="mx-5 mt-5 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-8 text-center text-[14px] font-bold text-[#ba1a1a]">请求失败</div>
          <div v-else-if="!filteredConversations.length" class="px-5 py-10 text-center text-[14px] font-semibold text-[#747686]">暂无会话</div>
          <button v-for="conversation in filteredConversations" v-else :key="conversationKey(conversation)" class="relative flex w-full gap-3 border-l-4 px-5 py-4 text-left transition" :class="activeId === conversationKey(conversation) ? 'border-[#0037b0] bg-[#e6eeff]' : 'border-transparent hover:bg-[#f8f9ff]'" @click="activeId = conversationKey(conversation)">
            <div class="relative h-10 w-10 shrink-0 overflow-hidden rounded-full bg-[#e6eeff]">
              <div class="grid h-full w-full place-items-center text-[14px] font-semibold text-[#0037b0]">{{ displayName(conversation).slice(0, 1) }}</div>
            </div>
            <div class="min-w-0 flex-1">
              <div class="flex items-center justify-between gap-2">
                <h3 class="truncate text-[14px] font-semibold leading-[22px]">{{ displayName(conversation) }}</h3>
                <span class="shrink-0 text-[12px] text-[#0037b0]">{{ formatConversationTime(conversation) }}</span>
              </div>
              <p class="mt-1 truncate text-[12px] leading-[18px] text-[#434655]">{{ conversation.lastMessage || '暂无消息' }}</p>
              <p class="mt-1 truncate text-[12px] leading-[18px] text-[#747686]">{{ conversation.jobName || conversation.participantRole || '候选人会话' }}</p>
            </div>
            <span v-if="conversation.unreadCount" class="absolute right-4 top-4 rounded-full bg-[#ba1a1a] px-2 py-0.5 text-[11px] font-bold text-white">{{ conversation.unreadCount }}</span>
          </button>
        </div>
      </aside>

      <main class="flex min-w-0 flex-col overflow-hidden rounded-xl border border-[#c4c5d7] bg-white shadow-sm">
        <header class="flex h-[76px] items-center justify-between border-b border-[#c4c5d7] px-6">
          <div class="flex min-w-0 items-center gap-3">
            <div class="relative h-11 w-11 shrink-0 overflow-hidden rounded-full bg-[#e6eeff]"><div class="grid h-full w-full place-items-center font-semibold text-[#0037b0]">{{ displayName(activeConversation).slice(0, 1) }}</div></div>
            <div class="min-w-0"><h2 class="truncate text-[20px] font-semibold leading-7">{{ activeConversation ? displayName(activeConversation) : '消息中心' }}</h2><p class="mt-0.5 truncate text-[12px] text-[#434655]">{{ activeConversation?.jobName || activeConversation?.participantRole || '请选择会话' }}</p></div>
          </div>
        </header>

        <section ref="messageScroller" class="custom-scrollbar relative flex-1 overflow-y-auto bg-white p-6">
          <div class="absolute inset-0 opacity-[0.045]" style="background-image: radial-gradient(#0037b0 1px, transparent 1px); background-size: 18px 18px;" />
          <div v-if="messageLoading" class="relative z-10 grid h-full place-items-center text-[14px] font-semibold text-[#0037b0]">加载中...</div>
          <div v-else-if="messageError" class="relative z-10 grid h-full place-items-center text-[16px] font-bold text-[#ba1a1a]">请求失败</div>
          <div v-else-if="!activeConversation" class="relative z-10 grid h-full place-items-center text-[14px] font-semibold text-[#747686]">暂无会话</div>
          <div v-else-if="!messages.length" class="relative z-10 grid h-full place-items-center text-[14px] font-semibold text-[#747686]">暂无消息</div>
          <div v-else class="relative z-10 space-y-6">
            <div class="mx-auto mb-8 w-max rounded-full bg-[#e6eeff] px-4 py-1.5 text-[12px] text-[#434655]">消息记录</div>
            <div v-for="message in messages" :key="message.id" class="flex" :class="messageRole(message) === 'hr' ? 'justify-end' : 'justify-start'">
              <div class="max-w-[76%]">
                <div class="rounded-2xl px-5 py-3 text-[14px] leading-[23px] shadow-sm" :class="messageRole(message) === 'hr' ? 'rounded-tr-md bg-[#1d4ed8] font-medium text-white' : 'rounded-tl-md bg-[#dce2f3] text-[#121c2a]'">
                  <a v-if="isAttachment(message)" class="flex min-w-[220px] items-center gap-3 rounded-lg border border-current/20 px-3 py-2 transition hover:bg-white/10" :href="fileUrl(message.attachmentUrl)" target="_blank" rel="noopener">
                    <Paperclip class="h-5 w-5 shrink-0" />
                    <span class="min-w-0 flex-1 truncate">{{ message.attachmentName || message.content || '附件' }}</span>
                    <span class="shrink-0 text-[12px] opacity-80">{{ formatFileSize(message.attachmentSize) }}</span>
                  </a>
                  <template v-else>{{ message.content || message.text }}</template>
                </div>
                <p class="mt-2 text-[12px] text-[#434655]" :class="messageRole(message) === 'hr' ? 'text-right' : ''">{{ formatTime(message.sentAt || message.createdAt) }}</p>
              </div>
            </div>
          </div>
        </section>

        <footer class="border-t border-[#c4c5d7] bg-white p-4">
          <div class="mb-3 flex flex-wrap items-center gap-3">
            <button class="inline-flex items-center gap-2 rounded-full bg-[#0037b0] px-4 py-2 text-[14px] font-medium text-white disabled:cursor-not-allowed disabled:opacity-60" type="button" :disabled="!activeConversation || inviting" @click="scheduleInterview"><CalendarCheck class="h-4 w-4" />{{ inviting ? '邀约中...' : '一键邀约' }}</button>
            <span v-if="actionError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-3 py-1.5 text-[13px] font-semibold text-[#ba1a1a]">请求失败</span>
          </div>
          <div class="rounded-xl border border-[#c4c5d7] bg-[#f8f9ff] p-3">
            <textarea v-model="draft" class="min-h-[56px] w-full resize-none bg-transparent text-[14px] leading-[22px] outline-none placeholder:text-[#747686]" :disabled="!activeConversation || sending" placeholder="输入消息..." @keydown.enter.prevent="sendMessage" />
            <div class="flex items-center justify-between">
              <div ref="emojiPicker" class="relative flex gap-2 text-[#747686]">
                <input ref="fileInput" class="hidden" type="file" @change="uploadAttachment" />
                <button class="rounded-lg p-2 hover:bg-[#dee9fc] disabled:cursor-not-allowed disabled:opacity-50" type="button" :disabled="!activeConversation || uploadingAttachment" :title="uploadingAttachment ? '上传中' : '上传文件'" @click="openFilePicker"><Paperclip class="h-5 w-5" /></button>
                <button class="rounded-lg p-2 hover:bg-[#dee9fc] disabled:cursor-not-allowed disabled:opacity-50" type="button" :disabled="!activeConversation" title="表情" @click="emojiOpen = !emojiOpen"><Smile class="h-5 w-5" /></button>
                <div v-if="emojiOpen && activeConversation" class="absolute bottom-11 left-8 z-20 grid w-[188px] grid-cols-6 gap-1 rounded-lg border border-[#c4c5d7] bg-white p-2 shadow-xl">
                  <button v-for="emoji in emojiOptions" :key="emoji" class="grid h-7 w-7 place-items-center rounded-md text-[18px] hover:bg-[#eff4ff]" type="button" @click="appendEmoji(emoji)">{{ emoji }}</button>
                </div>
              </div>
              <button class="grid h-11 w-11 place-items-center rounded-lg bg-[#0037b0] text-white shadow-sm hover:bg-[#0039b5] disabled:cursor-not-allowed disabled:opacity-60" type="button" :disabled="!activeConversation || sending || !draft.trim()" @click="sendMessage"><Send class="h-5 w-5" /></button>
            </div>
          </div>
        </footer>
      </main>

      <aside class="overflow-hidden rounded-xl border border-[#c4c5d7] bg-white shadow-sm">
        <header class="border-b border-[#c4c5d7] bg-[#e6eeff] px-5 py-4">
          <h2 class="flex items-center gap-2 text-[20px] font-semibold leading-7 text-[#0037b0]"><Bot class="h-5 w-5" /><Sparkles class="h-5 w-5 text-[#f59e0b]" />候选人信息</h2>
        </header>
        <div class="space-y-6 p-5">
          <section class="rounded-xl border border-[#d9e3f6] bg-[#f8f9ff] p-5">
            <div class="flex items-center gap-5">
              <div class="relative h-16 w-16 shrink-0"><svg class="h-full w-full -rotate-90" viewBox="0 0 36 36"><path d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831" fill="none" stroke="#d9e3f6" stroke-width="3" /><path d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831" fill="none" stroke="#10b981" stroke-linecap="round" stroke-width="3" :stroke-dasharray="`${matchScore}, 100`" /></svg><span class="absolute inset-0 grid place-items-center font-mono text-[14px] font-bold">{{ matchScore }}%</span></div>
              <div><h3 class="font-semibold">投递匹配度</h3><p class="mt-1 text-[12px] leading-[18px] text-[#434655]">{{ activeConversation?.jobName || '暂无岗位信息' }}</p></div>
            </div>
          </section>

          <section>
            <h3 class="mb-3 flex items-center gap-2 text-[14px] font-semibold"><Settings class="h-4 w-4" />基础资料</h3>
            <div class="space-y-3 rounded-lg border border-[#c4c5d7] bg-white p-4 text-[14px] leading-[22px] text-[#434655]">
              <p><span class="font-semibold text-[#121c2a]">候选人：</span>{{ activeConversation ? displayName(activeConversation) : '暂无' }}</p>
              <p><span class="font-semibold text-[#121c2a]">期望岗位：</span>{{ activeConversation?.expectedPosition || activeConversation?.participantRole || '暂无' }}</p>
              <p><span class="font-semibold text-[#121c2a]">所在城市：</span>{{ activeConversation?.currentCity || '暂无' }}</p>
              <div class="flex items-center gap-2">
                <span class="font-semibold text-[#121c2a]">投递状态：</span>
                <span :class="['inline-flex rounded-full border px-2.5 py-0.5 text-[12px] font-semibold leading-5', statusBadgeClass(activeStatusView.variant)]">{{ activeConversation?.status ? activeStatusView.label : '暂无' }}</span>
              </div>
            </div>
          </section>

          <section>
            <h3 class="mb-3 flex items-center gap-2 text-[14px] font-semibold">
              <span class="group relative inline-flex">
                <button class="rounded p-0.5 text-[#434655] hover:bg-[#eff4ff] hover:text-[#0037b0]" type="button" aria-label="AI 洞察说明">
                  <HelpCircle class="h-4 w-4" />
                </button>
                <span class="pointer-events-none absolute left-0 top-6 z-20 w-[260px] rounded-lg border border-[#c4c5d7] bg-white p-3 text-[12px] font-medium leading-[18px] text-[#434655] opacity-0 shadow-xl transition group-hover:opacity-100">
                  根据候选人资料、岗位要求、投递状态和最近对话生成，仅作为 HR 沟通参考，不会自动改变投递状态。
                </span>
              </span>
              <span>AI 洞察</span>
              <button v-if="activeConversation?.resumeId && activeConversation?.jobId" class="ml-auto text-[12px] font-semibold text-[#0037b0] disabled:cursor-wait disabled:text-[#747686]" type="button" :disabled="insightLoading" @click="loadCandidateInsight(true)">
                {{ insightLoading ? '生成中' : insight ? '刷新' : '生成' }}
              </button>
            </h3>
            <div class="custom-scrollbar max-h-[42vh] overflow-y-auto rounded-lg bg-[#e6eeff] p-4 pr-3 text-[14px] leading-[24px] text-[#434655]">
              <div v-if="insightLoading" class="font-semibold text-[#0037b0]">AI 洞察生成中...</div>
              <div v-else-if="insightError" class="space-y-3">
                <p class="font-semibold text-[#ba1a1a]">请求失败</p>
                <button class="rounded-md bg-white px-3 py-1.5 text-[12px] font-semibold text-[#0037b0]" type="button" @click="loadCandidateInsight(true)">重试</button>
              </div>
              <div v-else-if="insight" class="space-y-4">
                <p class="font-semibold text-[#0037b0]">{{ insight.summary || '暂无总结' }}</p>
                <div v-if="insightList(insight.highlights).length">
                  <p class="mb-1 text-[12px] font-bold text-[#121c2a]">匹配亮点</p>
                  <ul class="space-y-1">
                    <li v-for="item in insightList(insight.highlights)" :key="item" class="rounded-md bg-white/70 px-3 py-2">{{ item }}</li>
                  </ul>
                </div>
                <div v-if="insightList(insight.risks).length">
                  <p class="mb-1 text-[12px] font-bold text-[#121c2a]">需要确认</p>
                  <ul class="space-y-1">
                    <li v-for="item in insightList(insight.risks)" :key="item" class="rounded-md bg-white/70 px-3 py-2">{{ item }}</li>
                  </ul>
                </div>
                <div v-if="insightList(insight.questions).length">
                  <p class="mb-1 text-[12px] font-bold text-[#121c2a]">建议追问</p>
                  <ul class="space-y-1">
                    <li v-for="item in insightList(insight.questions)" :key="item" class="rounded-md bg-white/70 px-3 py-2">{{ item }}</li>
                  </ul>
                </div>
                <p v-if="insight.suggestion" class="rounded-md border border-[#c4c5d7] bg-white px-3 py-2 font-medium text-[#121c2a]">{{ insight.suggestion }}</p>
              </div>
              <p v-else class="font-semibold text-[#0037b0]">暂无洞察</p>
            </div>
          </section>
        </div>
      </aside>
    </div>
  </div>
</template>

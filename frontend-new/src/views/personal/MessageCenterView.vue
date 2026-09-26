<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { Bot, Building2, Paperclip, Search, Send, Smile } from 'lucide-vue-next'
import { useRoute } from 'vue-router'
import { conversationApi, type ConversationItem, type ConversationMessage } from '@/services/api'
import { isConversationRealtimeConnected, onConversationRealtimeEvent, type ConversationRealtimeEvent } from '@/services/conversationRealtime'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'

const route = useRoute()
const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api'
const emojiOptions = ['😀', '😂', '🙂', '👍', '🎉', '🙏', '💪', '👌', '👏', '🚀', '✨', '✅']
const activeId = ref('')
const draft = ref('')
const keyword = ref('')
const messageScroller = ref<HTMLElement | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const emojiPicker = ref<HTMLElement | null>(null)
const emojiOpen = ref(false)

const conversations = ref<ConversationItem[]>([])
const messages = ref<ConversationMessage[]>([])
const listLoading = ref(false)
const messageLoading = ref(false)
const sending = ref(false)
const uploadingAttachment = ref(false)
const listError = ref('')
const messageError = ref('')
const actionError = ref('')
let refreshTimer: number | undefined
let stopRealtime: (() => void) | undefined

const enterpriseConversations = computed(() => {
  const text = keyword.value.trim().toLowerCase()
  if (!text) return conversations.value
  return conversations.value.filter((item) => {
    const content = [displayTitle(item), item.jobName, item.lastMessage, item.enterpriseName].filter(Boolean).join(' ').toLowerCase()
    return content.includes(text)
  })
})

const currentConversation = computed(() => {
  return conversations.value.find((item) => conversationKey(item) === activeId.value) || enterpriseConversations.value[0] || conversations.value[0]
})

onMounted(() => {
  window.addEventListener('tg-conversation-unread-updated', handleConversationUnreadUpdated)
  document.addEventListener('click', closeEmojiOnOutsideClick)
  stopRealtime = onConversationRealtimeEvent(handleRealtimeEvent)
  void loadConversations()
  refreshTimer = window.setInterval(refreshActiveConversation, 30000)
})

onUnmounted(() => {
  window.removeEventListener('tg-conversation-unread-updated', handleConversationUnreadUpdated)
  document.removeEventListener('click', closeEmojiOnOutsideClick)
  stopRealtime?.()
  if (refreshTimer) window.clearInterval(refreshTimer)
})

watch(activeId, (id) => {
  if (id) void loadMessages(id, true)
})

watch(() => route.query.conversationId, (value) => {
  const id = typeof value === 'string' ? value : ''
  if (id && conversations.value.some((item) => conversationKey(item) === id)) {
    activeId.value = id
  }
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
  if (activeId.value) await loadMessages(activeId.value, true, true)
}

async function handleConversationUnreadUpdated() {
  await loadConversations(activeId.value, true)
}

async function loadMessages(conversationId: string, markRead = false, silent = false) {
  if (!silent) messageLoading.value = true
  messageError.value = ''
  actionError.value = ''
  try {
    if (markRead) await markConversationRead(conversationId)
    const page = await conversationApi.messages(conversationId, { pageNum: 1, pageSize: 100, markRead: false })
    messages.value = page.records || []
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

function selectConversation(id: string) {
  if (activeId.value === id) {
    void loadMessages(id, true)
    return
  }
  activeId.value = id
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

function openFilePicker() {
  if (!currentConversation.value || !activeId.value || uploadingAttachment.value) return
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
  if (!currentConversation.value) return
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

function clearUnread(conversationId: string) {
  conversations.value = conversations.value.map((item) => conversationKey(item) === conversationId ? { ...item, unreadCount: 0 } : item)
  notifyUnreadUpdated()
}

function unreadCount(conversation?: ConversationItem) {
  return Math.max(0, Number(conversation?.unreadCount || 0))
}

function unreadLabel(conversation: ConversationItem) {
  const count = unreadCount(conversation)
  return count > 99 ? '99+' : String(count)
}

function notifyUnreadUpdated() {
  window.dispatchEvent(new CustomEvent('tg-conversation-unread-updated'))
}

function displayTitle(conversation?: ConversationItem) {
  if (!conversation) return '消息中心'
  return conversation.enterpriseName || conversation.participantName || conversation.title || '企业 HR'
}

function messageIsMine(message: ConversationMessage) {
  return message.senderType === 'personal' || message.role === 'personal'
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
  const date = new Date(String(value).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

function formatConversationTime(conversation: ConversationItem) {
  return formatTime(conversation.lastMessageAt || conversation.time)
}
</script>

<template>
  <div class="flex h-[calc(100vh-64px-48px)] min-h-0 flex-col overflow-hidden bg-[#f8f9ff] text-[#121c2a]">
    <div class="flex min-h-0 flex-1 overflow-hidden rounded-xl border border-[#c4c5d7] bg-white shadow-sm">
      <aside class="flex min-h-0 w-[30%] min-w-[320px] flex-col border-r border-[#c4c5d7] bg-[#eff4ff]/30">
        <div class="border-b border-[#c4c5d7] p-4">
          <div class="relative">
            <Search class="absolute left-3 top-1/2 h-[18px] w-[18px] -translate-y-1/2 text-[#747686]" />
            <input v-model="keyword" class="w-full rounded-lg border border-[#c4c5d7] bg-white py-2 pl-10 pr-4 text-[14px] leading-[22px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="搜索对话..." />
          </div>
        </div>

        <div class="min-h-0 flex-1 overflow-y-auto">
          <div v-if="listLoading" class="px-5 py-10 text-center text-[14px] font-semibold text-[#0037b0]">加载中...</div>
          <div v-else-if="listError" class="mx-4 mt-4 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-8 text-center text-[14px] font-bold text-[#ba1a1a]">请求失败</div>
          <div v-else-if="!enterpriseConversations.length" class="px-5 py-10 text-center text-[14px] font-semibold text-[#747686]">暂无企业消息</div>
          <button v-for="item in enterpriseConversations" v-else :key="conversationKey(item)" class="relative block w-full border-b border-[#c4c5d7]/50 p-4 text-left transition-colors hover:bg-[#dee9fc]" type="button" :class="activeId === conversationKey(item) && 'border-l-4 border-[#0037b0] bg-[#1d4ed8]/10 shadow-inner'" @click="selectConversation(conversationKey(item))">
            <div class="flex items-start gap-3">
              <div class="relative grid h-12 w-12 shrink-0 place-items-center rounded-xl bg-[#dce2f3] text-[#5e6572] shadow-sm">
                <Building2 class="h-5 w-5" />
                <span v-if="unreadCount(item)" class="absolute -right-1.5 -top-1.5 grid min-h-5 min-w-5 place-items-center rounded-full bg-[#ba1a1a] px-1.5 text-[10px] font-bold leading-none text-white ring-2 ring-white">{{ unreadLabel(item) }}</span>
              </div>
              <div class="min-w-0 flex-1">
                <div class="mb-1 flex items-center justify-between gap-2"><span class="truncate text-[14px] font-bold leading-[22px] text-[#121c2a]">{{ displayTitle(item) }}</span><span class="shrink-0 text-[12px] leading-[18px]" :class="unreadCount(item) ? 'font-bold text-[#ba1a1a]' : 'text-[#747686]'">{{ formatConversationTime(item) }}</span></div>
                <p class="truncate text-[14px] leading-[22px]" :class="unreadCount(item) ? 'font-semibold text-[#121c2a]' : 'text-[#434655]'">{{ item.lastMessage || '暂无消息' }}</p>
                <p class="mt-1 truncate text-[12px] leading-[18px] text-[#747686]">{{ item.jobName || item.participantRole || '企业会话' }}</p>
              </div>
            </div>
          </button>
        </div>
      </aside>

      <section class="flex min-h-0 flex-1 flex-col bg-white">
        <header class="flex items-center border-b border-[#c4c5d7] bg-white p-4">
          <div class="flex min-w-0 items-center gap-3">
            <div class="grid h-10 w-10 shrink-0 place-items-center rounded-full bg-[#0037b0]/10"><Bot class="h-5 w-5 text-[#0037b0]" /></div>
            <div class="min-w-0">
              <h3 class="truncate text-[20px] font-bold leading-7 text-[#121c2a]">{{ displayTitle(currentConversation) }}</h3>
              <p class="truncate text-[12px] leading-[18px] text-[#434655]">{{ currentConversation?.jobName || '企业消息' }}</p>
            </div>
          </div>
        </header>

        <div ref="messageScroller" class="min-h-0 flex-1 space-y-6 overflow-y-auto bg-[#f8f9ff] p-6">
          <div v-if="messageLoading" class="grid h-full place-items-center text-[14px] font-semibold text-[#0037b0]">加载中...</div>
          <div v-else-if="messageError" class="grid h-full place-items-center text-[16px] font-bold text-[#ba1a1a]">请求失败</div>
          <div v-else-if="!currentConversation" class="grid h-full place-items-center text-[14px] font-semibold text-[#747686]">暂无企业消息</div>
          <div v-else-if="!messages.length" class="grid h-full place-items-center text-[14px] font-semibold text-[#747686]">暂无消息</div>
          <template v-else>
            <div class="flex justify-center"><span class="rounded-full bg-[#e6eeff] px-4 py-1 text-[12px] font-medium leading-[18px] text-[#434655]">消息记录</span></div>

            <div v-for="message in messages" :key="message.id" :class="messageIsMine(message) ? 'flex justify-end' : 'flex justify-start'">
              <div v-if="messageIsMine(message)" class="flex max-w-[80%] flex-col items-end">
                <div class="rounded-2xl rounded-tr-none bg-[#1d4ed8] px-5 py-4 text-[14px] leading-7 text-white shadow-md">
                  <a v-if="isAttachment(message)" class="flex min-w-[220px] items-center gap-3 rounded-lg border border-white/30 px-3 py-2 transition hover:bg-white/10" :href="fileUrl(message.attachmentUrl)" target="_blank" rel="noopener">
                    <Paperclip class="h-5 w-5 shrink-0" />
                    <span class="min-w-0 flex-1 truncate">{{ message.attachmentName || message.content || '附件' }}</span>
                    <span class="shrink-0 text-[12px] opacity-80">{{ formatFileSize(message.attachmentSize) }}</span>
                  </a>
                  <template v-else>{{ message.content || message.text }}</template>
                </div>
                <span class="mt-1 text-[12px] leading-[18px] text-[#434655]">{{ formatTime(message.sentAt || message.createdAt) }}</span>
              </div>
              <div v-else class="flex max-w-[85%] gap-3">
                <div class="mt-1 grid h-8 w-8 shrink-0 place-items-center rounded-lg bg-[#dce2f3]"><Building2 class="h-[18px] w-[18px] text-[#0037b0]" /></div>
                <div>
                  <div class="rounded-2xl rounded-tl-none border border-[#c4c5d7] bg-[#f0f7ff] px-6 py-5 text-[14px] leading-7 text-[#121c2a] shadow-sm">
                    <a v-if="isAttachment(message)" class="flex min-w-[220px] items-center gap-3 rounded-lg border border-[#c4c5d7] bg-white/70 px-3 py-2 transition hover:bg-white" :href="fileUrl(message.attachmentUrl)" target="_blank" rel="noopener">
                      <Paperclip class="h-5 w-5 shrink-0 text-[#0037b0]" />
                      <span class="min-w-0 flex-1 truncate">{{ message.attachmentName || message.content || '附件' }}</span>
                      <span class="shrink-0 text-[12px] text-[#747686]">{{ formatFileSize(message.attachmentSize) }}</span>
                    </a>
                    <p v-else>{{ message.content || message.text }}</p>
                  </div>
                  <div class="mt-2 flex items-center gap-3 text-[12px] leading-[18px] text-[#434655]"><span>{{ formatTime(message.sentAt || message.createdAt) }}</span></div>
                </div>
              </div>
            </div>
          </template>
        </div>

        <div class="shrink-0 border-t border-[#c4c5d7] bg-white p-4">
          <div class="overflow-hidden rounded-xl border border-[#c4c5d7]/50 bg-[#eff4ff] shadow-inner focus-within:border-[#0037b0]">
            <textarea v-model="draft" class="min-h-[100px] w-full resize-none border-none bg-transparent p-4 text-[14px] leading-[22px] outline-none disabled:cursor-not-allowed disabled:opacity-60" :disabled="!currentConversation || sending" placeholder="输入您的回复..." rows="3" @keydown.enter.prevent="sendMessage" />
            <div class="flex items-center justify-between border-t border-[#c4c5d7]/30 bg-white/50 p-3">
              <div ref="emojiPicker" class="relative flex items-center gap-2 text-[#434655]">
                <input ref="fileInput" class="hidden" type="file" @change="uploadAttachment" />
                <button class="rounded-lg p-2 hover:bg-[#dee9fc] disabled:cursor-not-allowed disabled:opacity-50" type="button" :disabled="!currentConversation || uploadingAttachment" :title="uploadingAttachment ? '上传中' : '上传文件'" @click="openFilePicker"><Paperclip class="h-5 w-5" /></button>
                <button class="rounded-lg p-2 hover:bg-[#dee9fc] disabled:cursor-not-allowed disabled:opacity-50" type="button" :disabled="!currentConversation" title="表情" @click="emojiOpen = !emojiOpen"><Smile class="h-5 w-5" /></button>
                <div v-if="emojiOpen && currentConversation" class="absolute bottom-11 left-8 z-20 grid w-[188px] grid-cols-6 gap-1 rounded-lg border border-[#c4c5d7] bg-white p-2 shadow-xl">
                  <button v-for="emoji in emojiOptions" :key="emoji" class="grid h-7 w-7 place-items-center rounded-md text-[18px] hover:bg-[#eff4ff]" type="button" @click="appendEmoji(emoji)">{{ emoji }}</button>
                </div>
              </div>
              <div class="flex items-center gap-3">
                <span v-if="actionError" class="text-[13px] font-semibold text-[#ba1a1a]">请求失败</span>
                <button class="flex items-center gap-2 rounded-full bg-[#1d4ed8] px-6 py-2 font-bold text-white shadow-md transition hover:bg-[#0037b0] active:scale-95 disabled:cursor-not-allowed disabled:opacity-60" type="button" :disabled="!currentConversation || sending || !draft.trim()" @click="sendMessage">发送<Send class="h-5 w-5" /></button>
              </div>
            </div>
          </div>
          <p class="mt-3 text-center text-[12px] leading-[18px] text-[#747686]">企业消息来自真实投递会话。</p>
        </div>
      </section>
    </div>

    <FooterInfoLinks :links="[
      { label: '服务条款', type: 'terms' },
      { label: '隐私政策', type: 'privacy' },
      { label: '联系支持', type: 'support' }
    ]" />
  </div>
</template>

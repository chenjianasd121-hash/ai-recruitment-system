<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { Bell, Camera, Loader2, RefreshCw, Save, Settings, UserRound, X } from 'lucide-vue-next'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { notificationApi, type NotificationItem } from '@/services/api/notificationApi'
import { conversationApi, type ConversationItem } from '@/services/api/conversationApi'
import { profileApi, type PersonalProfile } from '@/services/api/profileApi'
import { enterpriseApi } from '@/services/api/enterpriseApi'
import { onConversationRealtimeEvent, type ConversationRealtimeEvent } from '@/services/conversationRealtime'
import { useJobRecommendationsStore } from '@/stores/jobRecommendations'
import type { UserInfo } from '@/types/auth'

const props = defineProps<{ role?: 'PERSONAL' | 'ENTERPRISE' | 'ADMIN' }>()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const jobRecommendations = useJobRecommendationsStore()
defineEmits<{ logout: [] }>()

type HeaderNotification = NotificationItem & {
  source?: 'notification' | 'conversation'
  conversationId?: string
  unreadCount?: number
}

const notifications = ref<HeaderNotification[]>([])
const notificationsOpen = ref(false)
const notificationsLoading = ref(false)
const profileOpen = ref(false)
const profileSaving = ref(false)
const profileLoading = ref(false)
const avatarUploading = ref(false)
const avatarRemoving = ref(false)
const profileNotice = ref('')
const profileNoticeTone = ref<'success' | 'warning' | 'error'>('success')
const avatarInput = ref<HTMLInputElement | null>(null)
const notificationsPopover = ref<HTMLElement | null>(null)

const profileForm = reactive({
  username: '',
  displayName: '',
  avatarUrl: ''
})
const profileMeta = reactive({
  userId: '',
  phone: '',
  email: '',
  userRole: ''
})

const displayName = computed(() => {
  if (props.role === 'ADMIN') return auth.user?.displayName || auth.user?.username || 'SuperAdmin'
  return auth.user?.displayName || auth.user?.username || '未登录用户'
})

const roleLabel = computed(() => {
  if (props.role === 'ADMIN') return '高级系统管理员'
  if (props.role === 'PERSONAL') return '求职者'
  if (props.role === 'ENTERPRISE') return '企业'
  return auth.user?.userRole || '访客'
})

const adminTitleMap: Record<string, string> = {
  '/admin/home': '首页',
  '/admin/tasks': 'AI 解析任务',
  '/admin/trace': '匹配溯源',
  '/admin/users': '用户管理',
  '/admin/audit': '企业审计',
  '/admin/resume': '简历库',
  '/admin/jobs': '职位池',
  '/admin/security': '安全日志',
  '/admin/monitoring': '银河麒麟监控',
  '/admin/models': 'AI 模型信息',
  '/admin/notifications': '通知中心',
  '/admin/settings': '系统设置'
}

const adminTitle = computed(() => adminTitleMap[route.path] || '首页')
const personalTitleMap: Record<string, string> = {
  '/personal/dashboard': '个人工作台',
  '/personal/resume': '简历中心',
  '/personal/competencies': '个人能力图谱',
  '/personal/recommendations': 'AI 岗位推荐',
  '/personal/messages': '消息中心',
  '/personal/submissions': '投递记录',
  '/personal/profile': '个人中心'
}
const personalHeaderTitle = computed(() => personalTitleMap[route.path] || '个人工作台')
const enterpriseTitleMap: Record<string, string> = {
  '/enterprise/dashboard': '企业工作台',
  '/enterprise/positions': '职位管理',
  '/enterprise/skills-map': '职位能力图谱',
  '/enterprise/recommendations': '候选人推荐',
  '/enterprise/messages': '消息中心',
  '/enterprise/delivery': '投递处理',
  '/enterprise/company': '企业资料'
}
const enterpriseHeaderTitle = computed(() => enterpriseTitleMap[route.path] || '企业工作台')
const nonAdminHeaderTitle = computed(() => props.role === 'ENTERPRISE' ? enterpriseHeaderTitle.value : personalHeaderTitle.value)
const personalRecommendationRunning = computed(() => props.role === 'PERSONAL' && jobRecommendations.running)
const isPersonalResumePage = computed(() => props.role === 'PERSONAL' && route.path === '/personal/resume')
const unreadCount = computed(() => notifications.value.filter((item) => !item.read).length)
const avatarText = computed(() => displayName.value.slice(0, 1).toUpperCase())
const currentAvatar = computed(() => auth.user?.avatarUrl || '')
const hasAvatarToRemove = computed(() => Boolean(profileForm.avatarUrl || currentAvatar.value))
const currentUsername = computed(() => auth.user?.username || displayName.value)
const currentRoleLabel = computed(() => roleName(profileMeta.userRole || auth.user?.userRole || props.role))
const profileDialogTitle = computed(() => props.role === 'ENTERPRISE' ? '企业账号信息' : props.role === 'ADMIN' ? '管理员信息' : '个人信息')
const displayNameLabel = computed(() => props.role === 'ENTERPRISE' ? '企业名称' : '姓名/昵称')
let notificationsTimer: number | undefined
let profileNoticeTimer: number | undefined
let stopRealtime: (() => void) | undefined

function syncProfileForm() {
  profileForm.username = auth.user?.username || ''
  profileForm.displayName = auth.user?.displayName || auth.user?.username || ''
  profileForm.avatarUrl = auth.user?.avatarUrl || ''
  profileMeta.userId = String(auth.user?.userId || '')
  profileMeta.phone = auth.user?.phone || ''
  profileMeta.email = auth.user?.email || ''
  profileMeta.userRole = auth.user?.userRole || props.role || ''
}

async function loadNotifications() {
  notificationsLoading.value = true
  try {
    if (props.role === 'ADMIN') {
      const notificationPage = await notificationApi.list()
      notifications.value = notificationPage.records.map((item) => ({ ...item, source: 'notification' as const }))
      return
    }
    notifications.value = await loadConversationNotifications()
  } catch {
    notifications.value = []
  } finally {
    notificationsLoading.value = false
  }
}

async function loadConversationNotifications(): Promise<HeaderNotification[]> {
  if (props.role === 'ADMIN' || !auth.token) return []
  try {
    const page = await conversationApi.list({ pageNum: 1, pageSize: 50 })
    return (page.records || [])
      .filter((item) => Number(item.unreadCount || 0) > 0)
      .map(conversationToNotification)
  } catch {
    return []
  }
}

function conversationToNotification(conversation: ConversationItem): HeaderNotification {
  const conversationId = conversationKey(conversation)
  const name = conversation.enterpriseName || conversation.participantName || conversation.candidateName || conversation.title || '会话对象'
  const job = conversation.jobName || conversation.participantRole || '消息中心'
  const count = Math.max(1, Number(conversation.unreadCount || 1))
  return {
    id: `conversation-${conversationId}`,
    title: `${name} 发来 ${count} 条新消息`,
    content: conversation.lastMessage || job,
    read: false,
    createdAt: formatNotificationTime(conversation.lastMessageAt || conversation.time),
    type: 'conversation',
    source: 'conversation',
    conversationId,
    unreadCount: count
  }
}

function conversationKey(conversation: ConversationItem) {
  return String(conversation.conversationId || conversation.id || '')
}

function formatNotificationTime(value?: string) {
  if (!value) return ''
  const date = new Date(String(value).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

function handleConversationUnreadUpdated() {
  if (auth.token) void loadNotifications()
}

function handleRealtimeEvent(event: ConversationRealtimeEvent) {
  if (props.role === 'ADMIN') return
  if (event.type === 'message.created' || event.type === 'conversation.read') {
    void loadNotifications()
  }
}

function toggleNotifications() {
  notificationsOpen.value = !notificationsOpen.value
  if (notificationsOpen.value) loadNotifications()
}

function closeNotificationsOnOutsideClick(event: MouseEvent) {
  if (!notificationsOpen.value) return
  const target = event.target
  if (target instanceof Node && notificationsPopover.value?.contains(target)) return
  notificationsOpen.value = false
}

function markNotificationRead(item: NotificationItem) {
  if (item.read) return
  item.read = true
  if ((item as HeaderNotification).source === 'conversation' && (item as HeaderNotification).conversationId) {
    void markConversationNotificationRead((item as HeaderNotification).conversationId as string)
    return
  }
  notificationApi.markRead(String(item.id)).catch(() => undefined)
}

async function markConversationNotificationRead(conversationId: string) {
  removeConversationNotification(conversationId)
  try {
    await conversationApi.markRead(conversationId)
  } catch {
    try {
      await conversationApi.messages(conversationId, { pageNum: 1, pageSize: 1, markRead: true })
    } catch {
      return
    }
  }
  window.dispatchEvent(new CustomEvent('tg-conversation-unread-updated'))
}

function removeConversationNotification(conversationId: string) {
  notifications.value = notifications.value.filter((item) => item.source !== 'conversation' || item.conversationId !== conversationId)
}

async function markAllNotificationsRead() {
  const unreadItems = notifications.value.filter((item) => !item.read)
  if (!unreadItems.length) return
  const conversationIds = new Set(unreadItems
    .filter((item) => item.source === 'conversation' && item.conversationId)
    .map((item) => String(item.conversationId)))
  notifications.value = notifications.value
    .filter((item) => item.source !== 'conversation' || !conversationIds.has(String(item.conversationId)))
    .map((item) => ({ ...item, read: true }))
  await Promise.allSettled(unreadItems.map((item) => {
    if (item.source === 'conversation' && item.conversationId) {
      return markConversationNotificationRead(item.conversationId)
    }
    return notificationApi.markRead(String(item.id))
  }))
  window.dispatchEvent(new CustomEvent('tg-conversation-unread-updated'))
}

function openNotification(item: HeaderNotification) {
  markNotificationRead(item)
  if (item.source === 'conversation') {
    notificationsOpen.value = false
    router.push({
      path: props.role === 'ENTERPRISE' ? '/enterprise/messages' : '/personal/messages',
      query: item.conversationId ? { conversationId: item.conversationId } : undefined
    })
  }
}

function openNotificationCenter() {
  notificationsOpen.value = false
  if (props.role === 'ADMIN') {
    router.push('/admin/notifications')
    return
  }
  router.push(props.role === 'ENTERPRISE' ? '/enterprise/messages' : '/personal/messages')
}

function openSettings() {
  notificationsOpen.value = false
  router.push('/admin/settings')
}

function openProfile() {
  notificationsOpen.value = false
  syncProfileForm()
  clearNotice()
  profileOpen.value = true
  refreshProfileForModal()
}

function clearNotice() {
  profileNotice.value = ''
  if (profileNoticeTimer) {
    window.clearTimeout(profileNoticeTimer)
    profileNoticeTimer = undefined
  }
}

function notice(message: string, tone: 'success' | 'warning' | 'error' = 'success') {
  if (profileNoticeTimer) window.clearTimeout(profileNoticeTimer)
  profileNotice.value = message
  profileNoticeTone.value = tone
  profileNoticeTimer = window.setTimeout(() => {
    profileNotice.value = ''
    profileNoticeTimer = undefined
  }, tone === 'error' ? 3000 : 2200)
}

function profileSaveErrorMessage(error: unknown) {
  const message = error instanceof Error ? error.message : ''
  if (message.includes('用户名已存在')) return '用户名已存在，请换一个用户名'
  if (message.includes('用户名不能为空')) return '用户名不能为空'
  if (message.includes('姓名格式不正确')) return '姓名只能填写 2-30 位中文、英文、数字或间隔符'
  if (message.includes('邮箱格式不正确')) return '邮箱格式不正确，请填写完整邮箱'
  if (message.includes('手机号格式不正确')) return '手机号格式不正确'
  return '请求失败'
}

async function refreshProfileForModal() {
  if (!auth.token) return
  profileLoading.value = true
  try {
    if (props.role === 'PERSONAL') {
      const profile = await profileApi.getPersonalProfile()
      applyModalProfile(profile)
    } else if (props.role === 'ENTERPRISE') {
      const user = await profileApi.getCurrentUser()
      applyModalUser(user)
      const enterprise = await enterpriseApi.getProfile() as Record<string, any>
      applyEnterpriseModalProfile(enterprise)
    } else {
      const user = await profileApi.getCurrentUser()
      applyModalUser(user)
    }
  } catch {
    if (!auth.user?.userId && !profileMeta.userId) notice('请求失败', 'error')
  } finally {
    profileLoading.value = false
  }
}

function applyModalProfile(profile: PersonalProfile) {
  applyModalUser({
    userId: profile.userId ?? profile.id ?? '',
    username: profile.username,
    displayName: profile.displayName || profile.name || profile.username,
    phone: profile.phone,
    email: profile.email,
    userRole: profile.userRole,
    avatarUrl: profile.avatarUrl,
    status: profile.status,
    createdAt: profile.createdAt
  })
}

function applyModalUser(user: UserInfo, persistLocal = false) {
  const merged = {
    ...(auth.user || {}),
    ...user,
    avatarUrl: Object.prototype.hasOwnProperty.call(user, 'avatarUrl') ? user.avatarUrl : auth.user?.avatarUrl,
    phone: user.phone ?? auth.user?.phone,
    email: user.email ?? auth.user?.email,
    userRole: user.userRole ?? auth.user?.userRole ?? props.role
  } as UserInfo
  auth.updateUserProfile(merged, persistLocal)
  profileForm.username = merged.username || ''
  profileForm.displayName = merged.displayName || merged.username || ''
  profileForm.avatarUrl = merged.avatarUrl || ''
  profileMeta.userId = String(merged.userId || '')
  profileMeta.phone = merged.phone || ''
  profileMeta.email = merged.email || ''
  profileMeta.userRole = merged.userRole || props.role || ''
  window.dispatchEvent(new CustomEvent('tg-profile-updated', { detail: merged }))
}

function applyEnterpriseModalProfile(enterprise: Record<string, any>) {
  profileForm.avatarUrl = enterprise.logoUrl || profileForm.avatarUrl
  profileMeta.phone = enterprise.contactPhone || profileMeta.phone
  profileMeta.email = enterprise.contactEmail || profileMeta.email
  const enterpriseName = String(enterprise.enterpriseName || '').trim()
  const contactName = String(enterprise.contactName || '').trim()
  profileForm.displayName = enterpriseName || profileForm.displayName || contactName
}

function roleName(role?: string) {
  if (role === 'PERSONAL') return '个人用户'
  if (role === 'ENTERPRISE') return '企业用户'
  if (role === 'ADMIN') return '管理员'
  return '访客'
}

function notifyEnterpriseProfileChanged(detail: Record<string, unknown>) {
  window.dispatchEvent(new CustomEvent('tg-enterprise-profile-updated', { detail }))
}

async function syncEnterpriseAvatarUrl(avatarUrl: string) {
  if (props.role !== 'ENTERPRISE') return true
  try {
    await enterpriseApi.updateProfile({ logoUrl: avatarUrl })
    notifyEnterpriseProfileChanged({ logoUrl: avatarUrl })
    return true
  } catch {
    return false
  }
}

async function syncEnterpriseModalProfile(avatarUrl: string, enterpriseName: string) {
  if (props.role !== 'ENTERPRISE') return true
  try {
    const payload = { logoUrl: avatarUrl, enterpriseName }
    await enterpriseApi.updateProfile(payload)
    notifyEnterpriseProfileChanged(payload)
    return true
  } catch {
    return false
  }
}

async function handleAvatarChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (!file.type.startsWith('image/') || !/\.(jpe?g|png|webp)$/i.test(file.name)) {
    notice('仅支持 JPG、PNG、WEBP 头像', 'error')
    return
  }
  if (file.size > 2 * 1024 * 1024) {
    notice('头像不能超过 2MB', 'error')
    return
  }
  avatarUploading.value = true
  clearNotice()
  try {
    const saved = await profileApi.uploadAvatar(file)
    applyModalUser(saved, true)
    const synced = await syncEnterpriseAvatarUrl(saved.avatarUrl || '')
    notice(synced ? '头像已上传' : '头像已上传，企业资料回显同步失败', synced ? 'success' : 'warning')
  } catch {
    notice('请求失败', 'error')
  } finally {
    avatarUploading.value = false
  }
}

async function removeAvatar() {
  if (avatarUploading.value || avatarRemoving.value) return
  if (!hasAvatarToRemove.value) {
    notice('当前已是默认头像', 'warning')
    return
  }
  avatarRemoving.value = true
  clearNotice()
  try {
    const saved = await profileApi.removeAvatar()
    const updatedUser = {
      ...saved,
      avatarUrl: ''
    }
    auth.updateUserProfile(updatedUser, true)
    profileForm.avatarUrl = ''
    window.dispatchEvent(new CustomEvent('tg-profile-updated', { detail: updatedUser }))
    const synced = await syncEnterpriseAvatarUrl('')
    notice(synced ? '已恢复默认头像' : '已恢复默认头像，企业资料回显同步失败', synced ? 'success' : 'warning')
  } catch {
    notice('请求失败', 'error')
  } finally {
    avatarRemoving.value = false
  }
}

async function saveProfile() {
  const username = profileForm.username.trim()
  const displayNameValue = profileForm.displayName.trim()
  if (!username || !displayNameValue) {
    notice(props.role === 'ENTERPRISE' ? '用户名和企业名称不能为空' : '用户名和姓名/昵称不能为空', 'error')
    return
  }

  const patch: Partial<UserInfo> = {
    username,
    displayName: displayNameValue,
    avatarUrl: profileForm.avatarUrl
  }

  profileSaving.value = true
  try {
    const saved = await profileApi.updateCurrentUser(patch)
    const avatarUrl = saved.avatarUrl ?? patch.avatarUrl ?? ''
    const updatedUser = {
      userId: auth.user?.userId ?? saved.userId,
      userRole: auth.user?.userRole ?? saved.userRole,
      status: saved.status ?? auth.user?.status,
      createdAt: saved.createdAt ?? auth.user?.createdAt,
      phone: saved.phone ?? auth.user?.phone,
      email: saved.email ?? auth.user?.email,
      username: saved.username || patch.username,
      displayName: saved.displayName || patch.displayName,
      avatarUrl
    }
    auth.updateUserProfile(updatedUser, true)
    window.dispatchEvent(new CustomEvent('tg-profile-updated', { detail: updatedUser }))
    const synced = await syncEnterpriseModalProfile(avatarUrl, displayNameValue)
    notice(synced ? '资料已保存' : '资料已保存，企业资料同步失败', synced ? 'success' : 'warning')
    profileOpen.value = false
  } catch (error) {
    notice(profileSaveErrorMessage(error), 'error')
  } finally {
    profileSaving.value = false
  }
}

watch(() => auth.user, syncProfileForm, { immediate: true })
onMounted(() => {
  window.addEventListener('tg-conversation-unread-updated', handleConversationUnreadUpdated)
  document.addEventListener('click', closeNotificationsOnOutsideClick)
  if (auth.token) {
    if (props.role === 'PERSONAL') jobRecommendations.resumeRunningTasks()
    void auth.fetchMe().then(() => syncProfileForm()).catch(() => undefined)
    if (props.role !== 'ADMIN') stopRealtime = onConversationRealtimeEvent(handleRealtimeEvent)
    loadNotifications()
    notificationsTimer = window.setInterval(() => {
      if (!notificationsOpen.value) loadNotifications()
    }, 10000)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('tg-conversation-unread-updated', handleConversationUnreadUpdated)
  document.removeEventListener('click', closeNotificationsOnOutsideClick)
  stopRealtime?.()
  if (notificationsTimer) window.clearInterval(notificationsTimer)
  if (profileNoticeTimer) window.clearTimeout(profileNoticeTimer)
})
</script>

<template>
  <header
    class="sticky top-0 z-20 border-b border-[#c4c5d7] bg-white"
    :class="role === 'ADMIN' ? 'ml-[210px]' : 'ml-60'"
  >
    <div v-if="role === 'ADMIN'" class="flex h-14 items-center justify-between px-8">
      <p class="text-[13px] font-bold text-primary">{{ adminTitle }}</p>
      <div class="flex items-center gap-4">
        <div ref="notificationsPopover" class="relative">
          <button aria-label="消息提醒" title="消息提醒" class="relative rounded-lg p-2 text-slate-700 transition hover:bg-gray-50 hover:text-primary" @click="toggleNotifications">
            <Bell class="h-5 w-5" />
            <span v-if="unreadCount" class="absolute right-1.5 top-1.5 h-2 w-2 rounded-full bg-red-500 ring-2 ring-white" />
          </button>
          <div v-if="notificationsOpen" class="absolute right-0 top-10 z-40 w-80 overflow-hidden rounded-lg border border-gray-100 bg-white shadow-2xl">
            <div class="flex items-center justify-between border-b border-gray-100 px-4 py-3">
              <span class="text-sm font-bold text-slate-950">消息提醒</span>
              <div class="flex items-center gap-2">
                <button class="text-xs font-bold text-primary transition hover:text-primary-container disabled:cursor-not-allowed disabled:text-slate-300" type="button" :disabled="!unreadCount" @click.stop="markAllNotificationsRead">全部已读</button>
                <button aria-label="刷新消息提醒" title="刷新" class="rounded p-1 text-slate-400 transition hover:bg-gray-50 hover:text-primary" @click="loadNotifications"><RefreshCw class="h-4 w-4" /></button>
              </div>
            </div>
            <div class="max-h-80 overflow-y-auto">
              <div v-if="notificationsLoading" class="flex items-center justify-center gap-2 px-4 py-8 text-sm text-slate-400">
                <Loader2 class="h-4 w-4 animate-spin" />加载中
              </div>
              <template v-else>
                <button
                  v-for="item in notifications"
                  :key="item.id"
                  class="block w-full border-b border-gray-50 px-4 py-3 text-left transition hover:bg-gray-50"
                  @click="openNotification(item)"
                >
                  <div class="flex items-start gap-3">
                    <span class="mt-1 h-2 w-2 rounded-full" :class="item.read ? 'bg-gray-200' : 'bg-red-500'" />
                    <div class="min-w-0 flex-1">
                      <p class="truncate text-sm font-semibold text-slate-900">{{ item.title }}</p>
                      <p v-if="item.content" class="mt-1 line-clamp-2 text-xs leading-5 text-slate-500">{{ item.content }}</p>
                      <p v-if="item.createdAt" class="mt-1 text-[10px] text-slate-400">{{ item.createdAt }}</p>
                    </div>
                  </div>
                </button>
              </template>
              <div v-if="!notificationsLoading && !notifications.length" class="px-4 py-10 text-center text-sm font-medium text-slate-400">暂无消息提醒</div>
            </div>
            <button class="w-full bg-gray-50 px-4 py-3 text-center text-xs font-bold text-primary transition hover:bg-gray-100" @click="openNotificationCenter">查看全部</button>
          </div>
        </div>
        <button aria-label="系统设置" title="系统设置" class="rounded-lg p-2 text-slate-700 transition hover:bg-gray-50 hover:text-primary" @click="openSettings">
          <Settings class="h-5 w-5" />
        </button>
        <div class="h-7 w-px bg-gray-100" />
        <button class="flex items-center gap-3 rounded-lg px-2 py-1 text-left transition hover:bg-gray-50" @click="openProfile">
          <div class="text-right">
            <p class="text-sm font-bold leading-4 text-slate-950">{{ displayName }}</p>
            <p class="mt-1 text-[10px] text-slate-500">{{ roleLabel }}</p>
          </div>
          <div class="grid h-8 w-8 place-items-center overflow-hidden rounded-full bg-slate-200 text-xs font-bold text-slate-600">
            <img v-if="currentAvatar" :src="currentAvatar" alt="" class="h-full w-full object-cover" />
            <span v-else>{{ avatarText }}</span>
          </div>
        </button>
      </div>
    </div>

    <div v-else class="flex h-16 items-center justify-between gap-4 px-6">
      <h1 v-if="!isPersonalResumePage" class="font-headline text-[24px] font-semibold leading-8 tracking-tight text-[#121c2a]">{{ nonAdminHeaderTitle }}</h1>
      <div class="ml-auto flex items-center gap-4">
        <button
          v-if="personalRecommendationRunning"
          class="flex h-9 items-center gap-2 rounded-lg border border-[#bfdbfe] bg-[#eff6ff] px-3 text-[12px] font-semibold text-[#1d4ed8] transition hover:border-[#93c5fd] hover:bg-[#dbeafe]"
          type="button"
          title="查看正在运行的岗位推荐任务"
          @click="router.push('/personal/recommendations')"
        >
          <Loader2 class="h-4 w-4 animate-spin" />
          <span>岗位匹配中 {{ jobRecommendations.progress }}%</span>
        </button>
        <div ref="notificationsPopover" class="relative">
          <button aria-label="消息提醒" title="消息提醒" class="relative rounded-lg p-2 text-[#434655] transition-colors hover:text-[#0037b0]" @click="toggleNotifications">
            <Bell class="h-5 w-5" />
            <span v-if="unreadCount" class="absolute right-1.5 top-1.5 h-2 w-2 rounded-full bg-[#ba1a1a]" />
          </button>
          <button v-if="isPersonalResumePage" aria-label="系统设置" title="系统设置" class="ml-2 rounded-lg p-2 text-[#434655] transition-colors hover:text-[#0037b0]" @click="openProfile">
            <Settings class="h-5 w-5" />
          </button>
          <div v-if="notificationsOpen" class="absolute right-0 top-10 z-40 w-80 overflow-hidden rounded-lg border border-outline-variant bg-white shadow-2xl">
            <div class="flex items-center justify-between border-b border-outline-variant px-4 py-3">
              <span class="text-sm font-bold text-on-surface">消息提醒</span>
              <button class="text-xs font-bold text-[#0037b0] transition hover:text-[#1d4ed8] disabled:cursor-not-allowed disabled:text-[#c4c5d7]" type="button" :disabled="!unreadCount" @click.stop="markAllNotificationsRead">全部已读</button>
            </div>
            <div v-if="notificationsLoading" class="px-4 py-8 text-center text-sm text-on-surface-variant">加载中</div>
            <template v-else>
              <button v-for="item in notifications" :key="item.id" class="block w-full border-b border-outline-variant/60 px-4 py-3 text-left hover:bg-surface" @click="openNotification(item)">
                <p class="truncate text-sm font-semibold text-on-surface">{{ item.title }}</p>
                <p v-if="item.content" class="mt-1 line-clamp-2 text-xs text-on-surface-variant">{{ item.content }}</p>
              </button>
            </template>
            <div v-if="!notificationsLoading && !notifications.length" class="px-4 py-10 text-center text-sm font-medium text-on-surface-variant">暂无消息提醒</div>
            <button class="w-full bg-surface px-4 py-3 text-center text-xs font-bold text-primary" @click="openNotificationCenter">查看全部</button>
          </div>
        </div>
        <button class="flex items-center gap-2 rounded-lg px-2 py-1 text-left transition hover:bg-[#eff4ff]" @click="openProfile">
          <div class="grid h-9 w-9 place-items-center overflow-hidden rounded-full bg-[#1d4ed8] text-sm font-bold text-[#cad3ff] transition-colors hover:bg-[#0037b0] hover:text-white">
            <img v-if="currentAvatar" :src="currentAvatar" alt="" class="h-full w-full object-cover" />
            <span v-else>{{ avatarText }}</span>
          </div>
          <span class="min-w-0 max-w-[128px]">
            <span class="block truncate text-sm font-semibold leading-5 text-[#121c2a]">{{ currentUsername }}</span>
            <span class="block text-[11px] font-medium leading-4 text-[#434655]">{{ roleLabel }}</span>
          </span>
        </button>
      </div>
    </div>

    <Teleport to="body">
      <div v-if="profileOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-black/35 p-4" @click.self="profileOpen = false">
        <div class="w-full max-w-lg rounded-lg border border-gray-100 bg-white shadow-2xl">
          <div class="flex items-center justify-between border-b border-gray-100 px-6 py-4">
            <h2 class="text-base font-bold text-slate-950">{{ profileDialogTitle }}</h2>
            <button aria-label="关闭个人信息" class="rounded p-1 text-slate-400 transition hover:bg-gray-50 hover:text-slate-700" @click="profileOpen = false"><X class="h-5 w-5" /></button>
          </div>
          <div class="space-y-5 p-6">
            <div class="flex items-center gap-5">
              <div class="grid h-20 w-20 place-items-center overflow-hidden rounded-full bg-slate-100 text-2xl font-bold text-slate-500">
                <img v-if="profileForm.avatarUrl" :src="profileForm.avatarUrl" alt="" class="h-full w-full object-cover" />
                <UserRound v-else class="h-8 w-8" />
              </div>
              <div class="flex flex-wrap gap-3">
                <input ref="avatarInput" class="hidden" type="file" accept="image/*" @change="handleAvatarChange" />
                <button class="inline-flex items-center rounded-lg border border-gray-200 px-4 py-2 text-sm font-semibold text-slate-600 transition hover:bg-gray-50 disabled:cursor-wait disabled:opacity-60" :disabled="avatarUploading || avatarRemoving" @click="avatarInput?.click()">
                  <Loader2 v-if="avatarUploading" class="mr-2 h-4 w-4 animate-spin" />
                  <Camera v-else class="mr-2 h-4 w-4" />{{ avatarUploading ? '上传中' : '更换头像' }}
                </button>
                <button class="inline-flex items-center rounded-lg border border-gray-200 px-4 py-2 text-sm font-semibold text-slate-500 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-60" :disabled="avatarUploading || avatarRemoving || !hasAvatarToRemove" @click="removeAvatar">
                  <Loader2 v-if="avatarRemoving" class="mr-2 h-4 w-4 animate-spin" />
                  {{ avatarRemoving ? '移除中' : '移除' }}
                </button>
              </div>
            </div>

            <div class="grid gap-4 sm:grid-cols-2">
              <label class="space-y-2">
                <span class="text-xs font-bold text-slate-500">用户名</span>
                <input v-model.trim="profileForm.username" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
              </label>
              <label class="space-y-2">
                <span class="text-xs font-bold text-slate-500">{{ displayNameLabel }}</span>
                <input v-model.trim="profileForm.displayName" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
              </label>
            </div>

            <div class="grid gap-3 rounded-lg bg-gray-50 p-4 text-sm sm:grid-cols-2">
              <div>
                <p class="text-[11px] font-bold text-slate-400">角色</p>
                <p class="mt-1 font-semibold text-slate-700">{{ profileLoading ? '加载中' : currentRoleLabel }}</p>
              </div>
              <div>
                <p class="text-[11px] font-bold text-slate-400">用户 ID</p>
                <p class="mt-1 font-semibold text-slate-700">{{ profileLoading && !profileMeta.userId ? '加载中' : profileMeta.userId || '-' }}</p>
              </div>
              <div>
                <p class="text-[11px] font-bold text-slate-400">手机号</p>
                <p class="mt-1 font-semibold text-slate-700">{{ profileLoading && !profileMeta.phone ? '加载中' : profileMeta.phone || '-' }}</p>
              </div>
              <div>
                <p class="text-[11px] font-bold text-slate-400">邮箱</p>
                <p class="mt-1 font-semibold text-slate-700">{{ profileLoading && !profileMeta.email ? '加载中' : profileMeta.email || '-' }}</p>
              </div>
            </div>

            <div class="flex justify-end gap-3">
              <button class="rounded-lg border border-gray-200 px-4 py-2 text-sm font-semibold text-slate-600 transition hover:bg-gray-50" @click="profileOpen = false">取消</button>
              <button class="inline-flex items-center rounded-lg bg-primary px-4 py-2 text-sm font-bold text-white transition hover:bg-primary-container disabled:opacity-60" :disabled="profileSaving || avatarUploading || avatarRemoving" @click="saveProfile">
                <Loader2 v-if="profileSaving" class="mr-2 h-4 w-4 animate-spin" />
                <Save v-else class="mr-2 h-4 w-4" />
                保存
              </button>
            </div>
          </div>
        </div>
      </div>
      <div
        v-if="profileNotice"
        class="fixed left-1/2 top-1/2 z-[60] min-w-[140px] -translate-x-1/2 -translate-y-1/2 rounded-lg border px-5 py-3 text-center text-sm font-semibold shadow-2xl"
        :class="profileNoticeTone === 'success' ? 'border-emerald-100 bg-white text-emerald-700' : profileNoticeTone === 'warning' ? 'border-amber-100 bg-white text-amber-700' : 'border-red-100 bg-white text-red-600'"
      >
        {{ profileNotice }}
      </div>
    </Teleport>
  </header>
</template>

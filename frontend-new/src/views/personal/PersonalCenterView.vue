<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  AlertCircle,
  BellRing,
  BriefcaseBusiness,
  GraduationCap,
  LoaderCircle,
  Mail,
  MapPin,
  RefreshCw,
  Save,
  Shield,
  Smartphone,
  UserRound,
  Verified
} from 'lucide-vue-next'
import { useRouter } from 'vue-router'
import { conversationApi, type ConversationItem } from '@/services/api/conversationApi'
import { onConversationRealtimeEvent, type ConversationRealtimeEvent } from '@/services/conversationRealtime'
import { profileApi, type PersonalProfile, type ProfileSettings } from '@/services/api/profileApi'
import { useAuthStore } from '@/stores/auth'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'
import type { UserInfo } from '@/types/auth'

type SettingKey = 'parseEnabled' | 'recommendEnabled'
type PanelKey = 'account' | 'ai' | 'notice'
type NoticeItem = {
  id: string
  title: string
  content: string
  createdAt: string
  conversationId: string
  unreadCount: number
  read: boolean
}
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const PHONE_PATTERN = /^1[3-9]\d{9}$/
const TEXT_PATTERN = /^[\u4e00-\u9fa5A-Za-z0-9·\-\s]+$/
const ROLE_PATTERN = /^[\u4e00-\u9fa5A-Za-z0-9·+#/\-\s]+$/
const CITY_PATTERN = /^[\u4e00-\u9fa5A-Za-z·\-\s]+$/
const educationOptions = ['大专', '本科', '硕士', '博士']
const workYearOptions = Array.from({ length: 51 }, (_, index) => index)
const workMonthOptions = Array.from({ length: 12 }, (_, index) => index)

const auth = useAuthStore()
const router = useRouter()
const profile = ref<PersonalProfile | null>(null)
const activePanel = ref<PanelKey>('account')
const loading = ref(false)
const error = ref('')
const savingProfile = ref(false)
const savingSettings = ref(false)
const profileNotice = ref('')
const profileError = ref('')
const settingsNotice = ref('')
const settingsError = ref('')
const notices = ref<NoticeItem[]>([])
const noticesLoading = ref(false)
const noticesError = ref('')
let stopRealtime: (() => void) | undefined

const form = reactive({
  username: '',
  name: '',
  phone: '',
  email: '',
  currentCity: '',
  targetRole: '',
  targetCity: '',
  experienceYears: '' as number | '',
  experienceMonths: 0 as number | '',
  educationLevel: '',
  major: ''
})

const settings = ref<Array<{ key: string; apiKey: SettingKey; title: string; description: string; enabled: boolean }>>([
  { key: 'parse', apiKey: 'parseEnabled', title: '简历结构化解析授权', description: '开启后可在简历中心使用 AI 解析简历；关闭后只能上传文件，不能启动解析。', enabled: true },
  { key: 'recommend', apiKey: 'recommendEnabled', title: '高优岗位双向推荐授权', description: '开启后可使用 AI 岗位推荐，并允许系统将我的能力画像用于双向匹配；关闭后推荐列表不可用。', enabled: true }
])

const displayName = computed(() => profile.value?.name || profile.value?.displayName || '未填写')
const usernameText = computed(() => profile.value?.username || '未填写')
const phoneText = computed(() => profile.value?.phone || '未填写')
const emailText = computed(() => profile.value?.email || '未填写')
const roleText = computed(() => roleName(profile.value?.userRole || auth.user?.userRole))
const avatarInitial = computed(() => displayName.value.slice(0, 1))
const completion = computed(() => clampScore(profile.value?.profileCompletion ?? 0))
const skillEvidenceCount = computed(() => profile.value?.skillEvidenceCount
  ?? profile.value?.competencies?.reduce((sum, item) => sum + Number(item.evidenceCount ?? (item.evidence ? 1 : 0)), 0)
  ?? 0)
const unreadNoticeCount = computed(() => notices.value.filter((item) => !item.read).length)

async function loadProfile() {
  loading.value = true
  error.value = ''
  profileError.value = ''
  settingsError.value = ''
  try {
    const data = await profileApi.getPersonalProfile()
    applyProfile(data)
  } catch {
    profile.value = null
    error.value = '请求失败'
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
  profileNotice.value = ''
  profileError.value = ''
  if (!validateProfileForm()) return

  const nextUsername = form.username.trim()
  const nextName = form.name.trim()
  savingProfile.value = true
  try {
    const account = await profileApi.updateCurrentUser({
      username: nextUsername,
      displayName: nextName,
      phone: form.phone,
      email: form.email,
      avatarUrl: profile.value?.avatarUrl
    })
    const data = await profileApi.updatePersonalProfile({
      name: nextName,
      displayName: nextName,
      phone: form.phone,
      email: form.email,
      currentCity: form.currentCity,
      targetRole: form.targetRole,
      targetCity: form.targetCity,
      experienceYears: optionalNumber(form.experienceYears),
      experienceMonths: optionalNumber(form.experienceMonths),
      educationLevel: form.educationLevel,
      major: form.major
    })
    applyProfile({
      ...data,
      username: account.username || nextUsername,
      displayName: account.displayName || data.displayName || nextName,
      phone: account.phone ?? data.phone,
      email: account.email ?? data.email,
      userRole: account.userRole || data.userRole,
      avatarUrl: account.avatarUrl ?? data.avatarUrl
    })
    profileNotice.value = '资料已保存'
  } catch (error) {
    profileError.value = profileErrorMessage(error)
  } finally {
    savingProfile.value = false
  }
}

function validateProfileForm() {
  const username = form.username.trim()
  if (!username) {
    profileError.value = '用户名不能为空'
    return false
  }
  if (!form.name.trim()) {
    profileError.value = '姓名不能为空'
    return false
  }
  if (!isValidText(form.name, 2, 30)) {
    profileError.value = '姓名只能填写 2-30 位中文、英文、数字或间隔符'
    return false
  }
  if (form.phone.trim() && !PHONE_PATTERN.test(form.phone.trim())) {
    profileError.value = '手机号格式不正确，请填写 11 位中国大陆手机号'
    return false
  }
  const email = form.email.trim()
  if (email && !EMAIL_PATTERN.test(email)) {
    profileError.value = '邮箱格式不正确，请填写完整邮箱，例如 name@example.com'
    return false
  }
  if (form.currentCity.trim() && !isValidCity(form.currentCity)) {
    profileError.value = '当前城市格式不正确，请填写城市名称，例如 广州'
    return false
  }
  if (form.targetCity.trim() && !isValidCity(form.targetCity)) {
    profileError.value = '意向城市格式不正确，请填写城市名称，例如 深圳'
    return false
  }
  if (form.targetRole.trim() && !isValidRole(form.targetRole)) {
    profileError.value = '意向岗位格式不正确，请填写 2-50 位岗位名称'
    return false
  }
  if (form.educationLevel && !educationOptions.includes(form.educationLevel)) {
    profileError.value = '请选择有效学历'
    return false
  }
  const years = optionalNumber(form.experienceYears)
  const months = optionalNumber(form.experienceMonths) ?? 0
  if (years != null && (years < 0 || years > 50)) {
    profileError.value = '工作年限年份需在 0-50 年之间'
    return false
  }
  if (months < 0 || months > 11) {
    profileError.value = '工作年限月份需在 0-11 个月之间'
    return false
  }
  return true
}

async function saveSettings() {
  savingSettings.value = true
  settingsNotice.value = ''
  settingsError.value = ''
  try {
    const payload = settings.value.reduce((result, item) => {
      result[item.apiKey] = item.enabled
      return result
    }, {} as Pick<ProfileSettings, SettingKey>)
    const data = await profileApi.updateProfileSettings(payload)
    applyProfile(data)
    settingsNotice.value = '授权设置已保存'
  } catch {
    settingsError.value = '请求失败'
  } finally {
    savingSettings.value = false
  }
}

async function loadNotices() {
  if (!auth.token) {
    notices.value = []
    return
  }
  noticesLoading.value = true
  noticesError.value = ''
  try {
    const page = await conversationApi.list({ pageNum: 1, pageSize: 50 })
    notices.value = (page.records || [])
      .filter((item) => Number(item.unreadCount || 0) > 0)
      .map(conversationToNotice)
  } catch {
    notices.value = []
    noticesError.value = '请求失败'
  } finally {
    noticesLoading.value = false
  }
}

function conversationToNotice(conversation: ConversationItem): NoticeItem {
  const conversationId = conversationKey(conversation)
  const name = conversation.enterpriseName || conversation.participantName || conversation.candidateName || conversation.title || '会话对象'
  const job = conversation.jobName || conversation.participantRole || '消息中心'
  const count = Math.max(1, Number(conversation.unreadCount || 1))
  return {
    id: `conversation-${conversationId}`,
    title: `${name} 发来 ${count} 条新消息`,
    content: conversation.lastMessage || job,
    createdAt: formatNoticeTime(conversation.lastMessageAt || conversation.time),
    conversationId,
    unreadCount: count,
    read: false
  }
}

function conversationKey(conversation: ConversationItem) {
  return String(conversation.conversationId || conversation.id || '')
}

function formatNoticeTime(value?: string) {
  if (!value) return ''
  const date = new Date(String(value).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

async function markNoticeRead(item: NoticeItem) {
  if (item.read) return
  notices.value = notices.value.filter((notice) => notice.id !== item.id)
  try {
    await conversationApi.markRead(item.conversationId)
  } catch {
    try {
      await conversationApi.messages(item.conversationId, { pageNum: 1, pageSize: 1, markRead: true })
    } catch {
      return
    }
  }
  window.dispatchEvent(new CustomEvent('tg-conversation-unread-updated'))
}

async function markAllNoticesRead() {
  const unreadItems = notices.value.filter((item) => !item.read)
  if (!unreadItems.length) return
  notices.value = []
  await Promise.allSettled(unreadItems.map((item) => markNoticeRead(item)))
  window.dispatchEvent(new CustomEvent('tg-conversation-unread-updated'))
}

function openNotice(item: NoticeItem) {
  void markNoticeRead(item)
  router.push({ path: '/personal/messages', query: item.conversationId ? { conversationId: item.conversationId } : undefined })
}

function handleConversationUnreadUpdated() {
  if (activePanel.value === 'notice') void loadNotices()
}

function handleRealtimeEvent(event: ConversationRealtimeEvent) {
  if (event.type === 'message.created' || event.type === 'conversation.read') {
    void loadNotices()
  }
}

function applyProfile(data: PersonalProfile) {
  const mergedProfile = {
    ...data,
    avatarUrl: data.avatarUrl ?? auth.user?.avatarUrl
  }
  profile.value = mergedProfile
  form.username = data.username || ''
  form.name = data.name || data.displayName || ''
  form.phone = data.phone || ''
  form.email = data.email || ''
  form.currentCity = data.currentCity || ''
  form.targetRole = data.targetRole || data.expectedPosition || ''
  form.targetCity = data.targetCity || data.expectedCity || ''
  form.experienceYears = data.experienceYears ?? data.workYears ?? ''
  form.experienceMonths = data.experienceMonths ?? data.workMonths ?? 0
  form.educationLevel = data.educationLevel || ''
  form.major = data.major || ''
  syncSettings(data.settings)
  auth.updateUserProfile({
    userId: data.userId,
    username: data.username,
    displayName: data.displayName || data.name || data.username,
    phone: data.phone,
    email: data.email,
    userRole: data.userRole,
    avatarUrl: mergedProfile.avatarUrl,
    status: data.status,
    createdAt: data.createdAt
  }, false)
}

function syncProfileUser(user?: Partial<UserInfo>) {
  if (!profile.value || !user) return
  const displayNameValue = user.displayName ?? profile.value.displayName
  profile.value = {
    ...profile.value,
    username: user.username ?? profile.value.username,
    displayName: displayNameValue,
    name: user.displayName ?? profile.value.name,
    phone: user.phone ?? profile.value.phone,
    email: user.email ?? profile.value.email,
    userRole: user.userRole ?? profile.value.userRole,
    avatarUrl: user.avatarUrl ?? profile.value.avatarUrl
  }
  if (user.username !== undefined) form.username = user.username || ''
  if (user.displayName !== undefined) form.name = user.displayName || ''
  if (user.phone !== undefined) form.phone = user.phone || ''
  if (user.email !== undefined) form.email = user.email || ''
}

function handleProfileUpdated(event: Event) {
  syncProfileUser((event as CustomEvent<Partial<UserInfo>>).detail)
}

function profileErrorMessage(error: unknown) {
  const message = error instanceof Error ? error.message : ''
  if (message.includes('用户名已存在')) return '用户名已存在，请换一个用户名'
  if (message.includes('用户名不能为空')) return '用户名不能为空'
  if (message.includes('姓名格式不正确')) return '姓名只能填写 2-30 位中文、英文、数字或间隔符'
  if (message.includes('邮箱格式不正确')) return '邮箱格式不正确，请填写完整邮箱，例如 name@example.com'
  if (message.includes('手机号格式不正确')) return '手机号格式不正确，请填写 11 位中国大陆手机号'
  if (message.includes('当前城市格式不正确')) return '当前城市格式不正确，请填写城市名称，例如 广州'
  if (message.includes('意向城市格式不正确')) return '意向城市格式不正确，请填写城市名称，例如 深圳'
  if (message.includes('意向岗位格式不正确')) return '意向岗位格式不正确，请填写 2-50 位岗位名称'
  if (message.includes('学历不支持')) return '请选择有效学历'
  if (message.includes('工作年限年份不正确')) return '工作年限年份需在 0-50 年之间'
  if (message.includes('工作年限月份不正确')) return '工作年限月份需在 0-11 个月之间'
  return '请求失败'
}

function optionalNumber(value: number | '') {
  if (value === '' || value == null) return null
  const numericValue = Number(value)
  return Number.isFinite(numericValue) ? numericValue : null
}

function isValidText(value: string, min: number, max: number) {
  const text = value.trim()
  return text.length >= min && text.length <= max && TEXT_PATTERN.test(text)
}

function isValidRole(value: string) {
  const text = value.trim()
  return text.length >= 2 && text.length <= 50 && ROLE_PATTERN.test(text)
}

function isValidCity(value: string) {
  const city = value.trim()
  return city.length >= 2 && city.length <= 30 && CITY_PATTERN.test(city) && !/^\d+$/.test(city)
}

function roleName(role?: string) {
  if (role === 'PERSONAL') return '求职者'
  if (role === 'ENTERPRISE') return '企业用户'
  if (role === 'ADMIN') return '管理员'
  return '求职者'
}

function syncSettings(source?: ProfileSettings) {
  if (!source) return
  settings.value = settings.value.map((item) => ({
    ...item,
    enabled: Boolean(source[item.apiKey])
  }))
}

function clampScore(value: unknown) {
  const score = Number(value || 0)
  if (Number.isNaN(score)) return 0
  return Math.max(0, Math.min(100, Math.round(score)))
}

function navClass(panel: PanelKey) {
  return [
    'flex w-full items-center gap-3 rounded-xl border px-4 py-3.5 text-left transition hover:bg-white hover:shadow-sm',
    activePanel.value === panel
      ? 'border-[#1d4ed8]/20 bg-white text-[#0037b0] shadow-sm'
      : 'border-transparent text-[#434655]'
  ]
}

watch(() => auth.user, (user) => syncProfileUser(user || undefined), { deep: true })
watch(activePanel, (panel) => {
  if (panel === 'notice') void loadNotices()
})

onMounted(() => {
  window.addEventListener('tg-profile-updated', handleProfileUpdated)
  window.addEventListener('tg-conversation-unread-updated', handleConversationUnreadUpdated)
  if (auth.token) stopRealtime = onConversationRealtimeEvent(handleRealtimeEvent)
  loadProfile()
  loadNotices()
})

onBeforeUnmount(() => {
  window.removeEventListener('tg-profile-updated', handleProfileUpdated)
  window.removeEventListener('tg-conversation-unread-updated', handleConversationUnreadUpdated)
  stopRealtime?.()
})
</script>

<template>
  <div class="min-h-[calc(100vh-64px-48px)] bg-[#f8f9ff] text-[#121c2a]">
    <div v-if="loading" class="grid min-h-[calc(100vh-64px-48px)] place-items-center text-[#0037b0]">
      <div class="flex items-center gap-3 text-[14px] font-semibold">
        <LoaderCircle class="h-5 w-5 animate-spin" />
        加载中
      </div>
    </div>

    <div v-else-if="error" class="grid min-h-[calc(100vh-64px-48px)] place-items-center">
      <section class="rounded-xl border border-[#ffdad6] bg-white px-10 py-8 text-center shadow-sm">
        <AlertCircle class="mx-auto mb-3 h-8 w-8 text-[#ba1a1a]" />
        <p class="text-[16px] font-bold text-[#ba1a1a]">请求失败</p>
      </section>
    </div>

    <div v-else class="mx-auto w-full max-w-6xl space-y-8">
      <section class="flex flex-col justify-between gap-6 rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.05)] md:flex-row md:items-center md:p-8">
        <div class="flex items-center gap-6 md:gap-8">
          <div class="grid h-24 w-24 shrink-0 place-items-center overflow-hidden rounded-full border-4 border-[#e6eeff] bg-[#dce1ff] text-[#0037b0] shadow-inner">
            <img v-if="profile?.avatarUrl" :src="profile.avatarUrl" alt="" class="h-full w-full object-cover" />
            <span v-else-if="avatarInitial" class="text-[30px] font-bold">{{ avatarInitial }}</span>
            <UserRound v-else class="h-12 w-12" />
          </div>
          <div>
            <h2 class="mb-2 text-[30px] font-semibold leading-10 text-[#121c2a]">{{ displayName }}</h2>
            <div class="space-y-1 text-[#434655]">
              <div class="flex items-center gap-2"><UserRound class="h-[18px] w-[18px]" /><span class="text-[14px] font-medium leading-[22px]">{{ usernameText }}（{{ roleText }}）</span></div>
              <div class="flex items-center gap-2"><Smartphone class="h-[18px] w-[18px]" /><span class="font-mono text-[14px] font-medium leading-5">{{ phoneText }}</span></div>
              <div class="flex items-center gap-2"><Mail class="h-[18px] w-[18px]" /><span class="text-[14px] leading-[22px]">{{ emailText }}</span></div>
            </div>
          </div>
        </div>
        <div class="w-full max-w-xs md:text-right">
          <div class="rounded-xl border border-[#0037b0]/10 bg-[#0037b0]/5 p-4 text-left">
            <div class="flex items-center justify-between gap-3 text-[12px] leading-[18px]">
              <span class="font-semibold text-[#434655]">技能证据</span>
              <span class="font-mono font-bold text-[#15803d]">{{ skillEvidenceCount }} 条</span>
            </div>
            <p class="mt-1 text-[11px] leading-4 text-[#747686]">来自简历中可定位的项目、职责或成果描述</p>
            <div class="mt-3 flex items-center justify-between gap-3 text-[12px] leading-[18px]">
              <span class="font-semibold text-[#434655]">完善度</span>
              <span class="font-mono font-bold text-[#0037b0]">{{ completion }}%</span>
            </div>
            <div class="mt-1.5 h-1.5 w-full rounded-full bg-[#c4c5d7]"><div class="h-1.5 rounded-full bg-[#0037b0]" :style="{ width: `${completion}%` }" /></div>
          </div>
        </div>
      </section>

      <section class="flex flex-col items-start gap-8 lg:flex-row">
        <aside class="w-full shrink-0 space-y-2 lg:w-64">
          <button :class="navClass('account')" type="button" @click="activePanel = 'account'"><Shield class="h-5 w-5" /><span class="text-[14px] leading-[22px]" :class="activePanel === 'account' ? 'font-bold' : 'font-medium'">账号与安全</span></button>
          <button :class="navClass('ai')" type="button" @click="activePanel = 'ai'"><Verified class="h-5 w-5" /><span class="text-[14px] leading-[22px]" :class="activePanel === 'ai' ? 'font-bold' : 'font-medium'">AI 数据授权</span></button>
          <button :class="navClass('notice')" type="button" @click="activePanel = 'notice'">
            <BellRing class="h-5 w-5" />
            <span class="text-[14px] leading-[22px]" :class="activePanel === 'notice' ? 'font-bold' : 'font-medium'">消息通知设置</span>
            <span v-if="unreadNoticeCount" class="ml-auto grid min-h-5 min-w-5 place-items-center rounded-full bg-[#ba1a1a] px-1.5 text-[10px] font-bold leading-none text-white">{{ unreadNoticeCount }}</span>
          </button>
        </aside>

        <div class="flex min-h-[500px] flex-1 flex-col gap-8 rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.05)] md:p-8">
          <section v-if="activePanel === 'account'">
            <div class="mb-6 flex items-center justify-between gap-4">
              <div>
                <h3 class="mb-2 text-[20px] font-semibold leading-7 text-[#121c2a]">基础资料</h3>
                <p class="text-[14px] leading-[22px] text-[#434655]">保存后会同步到个人中心、工作台和推荐计算使用的当前资料。</p>
              </div>
              <button class="inline-flex shrink-0 items-center gap-2 rounded-lg border border-[#c4c5d7] px-4 py-2 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff] disabled:cursor-wait disabled:opacity-60" :disabled="loading" @click="loadProfile">
                <RefreshCw class="h-4 w-4" :class="{ 'animate-spin': loading }" />
                刷新
              </button>
            </div>

            <form class="grid gap-4 md:grid-cols-2" @submit.prevent="saveProfile">
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">用户名<input v-model.trim="form.username" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15" /></label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">姓名<input v-model.trim="form.name" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15" /></label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">手机号<input v-model.trim="form.phone" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15" inputmode="numeric" maxlength="11" /></label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">邮箱<input v-model.trim="form.email" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15" inputmode="email" /></label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">当前城市<input v-model.trim="form.currentCity" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15" /></label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">意向岗位<input v-model.trim="form.targetRole" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15" /></label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">意向城市<input v-model.trim="form.targetCity" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15" /></label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">
                工作年限
                <span class="grid grid-cols-2 gap-3">
                  <span class="relative">
                    <select v-model.number="form.experienceYears" class="w-full appearance-none rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 pr-9 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15">
                      <option value="">未填写</option>
                      <option v-for="year in workYearOptions" :key="year" :value="year">{{ year }} 年</option>
                    </select>
                  </span>
                  <span class="relative">
                    <select v-model.number="form.experienceMonths" class="w-full appearance-none rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 pr-9 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15">
                      <option v-for="month in workMonthOptions" :key="month" :value="month">{{ month }} 月</option>
                    </select>
                  </span>
                </span>
              </label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655]">
                学历
                <select v-model="form.educationLevel" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15">
                  <option value="">请选择学历</option>
                  <option v-for="option in educationOptions" :key="option" :value="option">{{ option }}</option>
                </select>
              </label>
              <label class="space-y-1.5 text-[13px] font-bold leading-[18px] text-[#434655] md:col-span-2">专业<input v-model.trim="form.major" class="w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2.5 text-[14px] font-medium text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15" /></label>

              <p v-if="profileError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-semibold leading-[22px] text-[#ba1a1a] md:col-span-2">{{ profileError }}</p>
              <p v-else-if="profileNotice" class="rounded-lg bg-[#DCFCE7] px-4 py-3 text-[14px] font-medium leading-[22px] text-[#16A34A] md:col-span-2">{{ profileNotice }}</p>

              <div class="flex justify-end md:col-span-2">
                <button class="flex items-center gap-2 rounded-lg bg-[#1d4ed8] px-8 py-3 font-bold text-white shadow-lg shadow-[#0037b0]/20 transition hover:bg-[#0037b0] hover:shadow-xl disabled:cursor-wait disabled:bg-[#8aa3d8]" :disabled="savingProfile" type="submit">
                  <LoaderCircle v-if="savingProfile" class="h-[18px] w-[18px] animate-spin" />
                  <Save v-else class="h-[18px] w-[18px]" />
                  <span>保存基础资料</span>
                </button>
              </div>
            </form>
          </section>

          <section v-else-if="activePanel === 'ai'">
            <div class="mb-6">
              <h3 class="mb-2 text-[20px] font-semibold leading-7 text-[#121c2a]">AI 数据授权设置</h3>
              <p class="text-[14px] leading-[22px] text-[#434655]">管理您的个人隐私与 AI 模型交互权限，确保数据在安全合规的前提下为您提供精准服务。</p>
            </div>

            <div class="space-y-4">
              <label v-for="item in settings" :key="item.key" class="flex items-start justify-between rounded-xl border border-[#c4c5d7]/50 bg-white p-4 transition-colors hover:border-[#0037b0]/30">
                <span class="pr-8">
                  <span class="mb-1 block text-[16px] font-bold leading-6 text-[#121c2a]">{{ item.title }}</span>
                  <span class="text-[14px] leading-[22px] text-[#434655]">{{ item.description }}</span>
                </span>
                <span class="relative mt-1 inline-flex h-6 w-12 shrink-0 cursor-pointer items-center rounded-full transition-colors" :class="item.enabled ? 'bg-[#1d4ed8]' : 'bg-[#c4c5d7]'">
                  <input v-model="item.enabled" class="peer sr-only" type="checkbox" />
                  <span class="absolute h-6 w-6 rounded-full border-4 border-white bg-white transition-transform" :class="item.enabled ? 'translate-x-6' : 'translate-x-0'" />
                </span>
              </label>
            </div>

            <p v-if="settingsError" class="mt-6 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-semibold leading-[22px] text-[#ba1a1a]">请求失败</p>
            <p v-else-if="settingsNotice" class="mt-6 rounded-lg bg-[#DCFCE7] px-4 py-3 text-[14px] font-medium leading-[22px] text-[#16A34A]">{{ settingsNotice }}</p>

            <div class="mt-8 flex justify-end">
              <button class="flex items-center gap-2 rounded-lg bg-[#1d4ed8] px-8 py-3 font-bold text-white shadow-lg shadow-[#0037b0]/20 transition hover:bg-[#0037b0] hover:shadow-xl disabled:cursor-wait disabled:bg-[#8aa3d8]" :disabled="savingSettings" @click="saveSettings">
                <LoaderCircle v-if="savingSettings" class="h-[18px] w-[18px] animate-spin" />
                <Save v-else class="h-[18px] w-[18px]" />
                <span>保存授权设置</span>
              </button>
            </div>
          </section>

          <section v-else>
            <div class="mb-6 flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
              <div>
                <h3 class="mb-2 text-[20px] font-semibold leading-7 text-[#121c2a]">消息通知设置</h3>
                <p class="text-[14px] leading-[22px] text-[#434655]">与右上角消息提醒同步，展示企业会话里的未读消息。</p>
              </div>
              <div class="flex gap-3">
                <button class="inline-flex items-center gap-2 rounded-lg border border-[#c4c5d7] px-4 py-2 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff] disabled:cursor-wait disabled:opacity-60" :disabled="noticesLoading" type="button" @click="loadNotices">
                  <RefreshCw class="h-4 w-4" :class="{ 'animate-spin': noticesLoading }" />
                  刷新
                </button>
                <button class="inline-flex items-center gap-2 rounded-lg bg-[#1d4ed8] px-4 py-2 text-[14px] font-semibold text-white transition hover:bg-[#0037b0] disabled:cursor-not-allowed disabled:bg-[#8aa3d8]" :disabled="noticesLoading || !unreadNoticeCount" type="button" @click="markAllNoticesRead">
                  全部已读
                </button>
              </div>
            </div>

            <div v-if="noticesLoading" class="grid min-h-[280px] place-items-center rounded-xl border border-[#c4c5d7]/50 bg-[#f8f9ff] text-[#0037b0]">
              <div class="flex items-center gap-3 text-[14px] font-semibold">
                <LoaderCircle class="h-5 w-5 animate-spin" />
                加载中
              </div>
            </div>

            <p v-else-if="noticesError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-semibold leading-[22px] text-[#ba1a1a]">请求失败</p>

            <div v-else-if="notices.length" class="space-y-3">
              <button
                v-for="item in notices"
                :key="item.id"
                class="block w-full rounded-xl border border-[#c4c5d7]/60 bg-white p-4 text-left transition hover:border-[#0037b0]/30 hover:bg-[#f8f9ff]"
                type="button"
                @click="openNotice(item)"
              >
                <div class="flex items-start gap-3">
                  <span class="mt-2 h-2.5 w-2.5 shrink-0 rounded-full bg-[#ba1a1a]" />
                  <span class="min-w-0 flex-1">
                    <span class="block truncate text-[15px] font-bold leading-6 text-[#121c2a]">{{ item.title }}</span>
                    <span v-if="item.content" class="mt-1 block line-clamp-2 text-[13px] leading-5 text-[#434655]">{{ item.content }}</span>
                    <span v-if="item.createdAt" class="mt-2 block text-[12px] leading-[18px] text-[#747686]">{{ item.createdAt }}</span>
                  </span>
                </div>
              </button>
            </div>

            <div v-else class="grid min-h-[280px] place-items-center rounded-xl border border-dashed border-[#c4c5d7] bg-[#f8f9ff] px-8 text-center">
              <div>
                <BellRing class="mx-auto mb-4 h-10 w-10 text-[#0037b0]" />
                <h3 class="mb-2 text-[20px] font-semibold leading-7 text-[#121c2a]">暂无消息提醒</h3>
                <p class="text-[14px] font-medium leading-[22px] text-[#434655]">没有未读消息时，这里和右上角都不会显示红点。</p>
              </div>
            </div>
          </section>

          <section v-if="activePanel === 'account' && (profile?.skillsText || profile?.targetRole || profile?.targetCity)" class="grid gap-4 border-t border-[#c4c5d7] pt-8 md:grid-cols-3">
            <div class="rounded-lg bg-[#f8f9ff] p-4">
              <BriefcaseBusiness class="mb-3 h-5 w-5 text-[#0037b0]" />
              <p class="text-[12px] font-bold leading-[18px] text-[#434655]">目标岗位</p>
              <p class="mt-1 text-[14px] font-semibold leading-[22px] text-[#121c2a]">{{ profile.targetRole || '未填写' }}</p>
            </div>
            <div class="rounded-lg bg-[#f8f9ff] p-4">
              <MapPin class="mb-3 h-5 w-5 text-[#0037b0]" />
              <p class="text-[12px] font-bold leading-[18px] text-[#434655]">目标城市</p>
              <p class="mt-1 text-[14px] font-semibold leading-[22px] text-[#121c2a]">{{ profile.targetCity || '未填写' }}</p>
            </div>
            <div class="rounded-lg bg-[#f8f9ff] p-4">
              <GraduationCap class="mb-3 h-5 w-5 text-[#0037b0]" />
              <p class="text-[12px] font-bold leading-[18px] text-[#434655]">学历专业</p>
              <p class="mt-1 text-[14px] font-semibold leading-[22px] text-[#121c2a]">{{ profile.education || '未填写' }}</p>
            </div>
          </section>
        </div>
      </section>
    </div>

    <FooterInfoLinks />
  </div>
</template>

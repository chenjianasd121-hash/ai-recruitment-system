<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElDialog, ElMessage } from 'element-plus'
import 'element-plus/es/components/dialog/style/css'
import 'element-plus/es/components/message/style/css'
import {
  AlertCircle,
  Ban,
  BriefcaseBusiness,
  CalendarClock,
  CheckCircle2,
  FileText,
  LoaderCircle,
  Mail,
  MapPin,
  RefreshCw,
  Search,
  Sparkles,
  UserCheck,
  UserRound,
  ZoomIn
} from 'lucide-vue-next'
import { applicationApi } from '@/services/api/applicationApi'
import { applicationStatus } from '@/services/adapters/status.adapter'
import { onConversationRealtimeEvent, type ConversationRealtimeEvent } from '@/services/conversationRealtime'
import type { ApplicationItem } from '@/types/application'

interface DeliveryRecord extends ApplicationItem {
  jobTitle: string
  candidate: string
  candidateTitle: string
  candidateCity: string
  time: string
  score: number
  statusLabel: string
  statusClass: string
}

const records = ref<ApplicationItem[]>([])
const selectedId = ref<number | string | null>(null)
const keyword = ref('')
const selectedStatus = ref('ALL')
const loading = ref(false)
const error = ref('')
const actionLoading = ref(false)
const actionError = ref('')
const inviteVisible = ref(false)
const inviteForm = reactive({
  interviewTime: '',
  method: 'ONLINE',
  address: '',
  meetingLink: '',
  contactName: '',
  note: ''
})
let stopRealtime: (() => void) | undefined

const statusOptions = computed(() => [
  { label: '全部', value: 'ALL' },
  { label: applicationStatus('SUBMITTED').label, value: 'SUBMITTED' },
  { label: applicationStatus('VIEWED').label, value: 'VIEWED' },
  { label: applicationStatus('INTERESTED').label, value: 'INTERESTED' },
  { label: applicationStatus('INTERVIEW').label, value: 'INTERVIEW' },
  { label: applicationStatus('INVITED').label, value: 'INVITED' },
  { label: applicationStatus('REJECTED').label, value: 'REJECTED' },
  { label: applicationStatus('HIRED').label, value: 'HIRED' },
  { label: applicationStatus('WITHDRAWN').label, value: 'WITHDRAWN' }
])

const normalizedRecords = computed(() => records.value.map(normalizeRecord))

const visibleRecords = computed(() => {
  const value = keyword.value.trim().toLowerCase()
  return normalizedRecords.value.filter((record) => {
    const matchKeyword = !value || [
      record.jobTitle,
      record.candidate,
      record.candidateTitle,
      record.candidateCity
    ].some((item) => item.toLowerCase().includes(value))
    const matchStatus = selectedStatus.value === 'ALL' || String(record.status).toUpperCase() === selectedStatus.value
    return matchKeyword && matchStatus
  })
})

const selectedApplication = computed(() => {
  if (!visibleRecords.value.length) return null
  const id = selectedId.value == null ? '' : String(selectedId.value)
  return visibleRecords.value.find((record) => String(record.applicationId) === id) || visibleRecords.value[0]
})

const summary = computed(() => {
  const source = normalizedRecords.value
  return {
    total: source.length,
    pending: source.filter((item) => ['SUBMITTED', 'VIEWED', 'INTERESTED'].includes(String(item.status).toUpperCase())).length,
    interviews: source.filter((item) => ['INTERVIEW', 'INVITED'].includes(String(item.status).toUpperCase())).length,
    rejected: source.filter((item) => String(item.status).toUpperCase() === 'REJECTED').length
  }
})

const selectedSkills = computed(() => parseSkills(selectedApplication.value?.skillsJson).slice(0, 10))
const selectedExperiences = computed(() => parseExperiences(selectedApplication.value?.experiencesJson).slice(0, 3))
const selectedStatusValue = computed(() => String(selectedApplication.value?.status || '').toUpperCase())
const selectedWithdrawn = computed(() => selectedStatusValue.value === 'WITHDRAWN')
const selectedClosed = computed(() => ['WITHDRAWN'].includes(selectedStatusValue.value))

onMounted(() => {
  stopRealtime = onConversationRealtimeEvent(handleRealtimeEvent)
  void loadApplications()
})

onBeforeUnmount(() => {
  stopRealtime?.()
})

async function loadApplications(silent = false) {
  if (!silent) {
    loading.value = true
    error.value = ''
  }
  actionError.value = ''
  try {
    const page = await applicationApi.companyApplications({ pageNum: 1, pageSize: 100 })
    records.value = page.records
    if (!page.records.some((record) => String(record.applicationId) === String(selectedId.value))) {
      selectedId.value = page.records[0]?.applicationId ?? null
    }
  } catch {
    if (!silent) {
      records.value = []
      selectedId.value = null
      error.value = '请求失败'
    }
  } finally {
    if (!silent) loading.value = false
  }
}

function handleRealtimeEvent(event: ConversationRealtimeEvent) {
  if (event.type === 'message.created') {
    void loadApplications(true)
  }
}

function normalizeRecord(record: ApplicationItem): DeliveryRecord {
  const status = applicationStatus(record.status)
  const score = normalizedScore(record.matchScore)
  return {
    ...record,
    jobTitle: record.jobName || record.expectedPosition || '未命名职位',
    candidate: record.candidateName || '未命名候选人',
    candidateTitle: record.expectedPosition || record.jobName || '候选人',
    candidateCity: record.currentCity || record.expectedCity || record.jobCity || '-',
    time: formatDate(record.createdAt),
    score,
    statusLabel: record.statusText || record.statusLabel || status.label,
    statusClass: statusClass(status.variant)
  }
}

function normalizedScore(value?: number) {
  const numberValue = Number(value)
  if (!Number.isFinite(numberValue)) return 0
  return Math.max(0, Math.min(100, Math.round(numberValue)))
}

function statusClass(variant: string) {
  if (variant === 'success') return 'bg-[#dcfce7] text-[#15803d] border-[#15803d]/20'
  if (variant === 'warning') return 'bg-[#fef3c7] text-[#b45309] border-[#b45309]/20'
  if (variant === 'error') return 'bg-[#ffdad6] text-[#ba1a1a] border-[#ba1a1a]/20'
  if (variant === 'info') return 'bg-[#dce1ff] text-[#0037b0] border-[#0037b0]/20'
  return 'bg-[#747686]/10 text-[#747686] border-[#747686]/20'
}

function scoreClass(score: number) {
  if (score >= 85) return 'text-[#15803d]'
  if (score >= 70) return 'text-[#0037b0]'
  return 'text-[#747686]'
}

function formatDate(value?: string) {
  return value ? value.replace('T', ' ').slice(0, 16) : '-'
}

function selectRecord(record: DeliveryRecord) {
  selectedId.value = record.applicationId
  actionError.value = ''
}

async function updateStatus(status: string) {
  const record = selectedApplication.value
  if (!record || actionLoading.value || selectedClosed.value) return
  actionLoading.value = true
  actionError.value = ''
  try {
    await applicationApi.updateStatus(record.applicationId, status)
    await loadApplications()
    selectedId.value = record.applicationId
    ElMessage.success('状态已更新')
  } catch {
    actionError.value = '请求失败'
    ElMessage.error('请求失败')
  } finally {
    actionLoading.value = false
  }
}

function openInviteDialog() {
  if (!selectedApplication.value || actionLoading.value || selectedClosed.value) return
  actionError.value = ''
  inviteForm.interviewTime = ''
  inviteForm.method = 'ONLINE'
  inviteForm.address = ''
  inviteForm.meetingLink = ''
  inviteForm.contactName = ''
  inviteForm.note = ''
  inviteVisible.value = true
}

async function submitInvite() {
  const record = selectedApplication.value
  if (!record || actionLoading.value || selectedClosed.value) return
  actionLoading.value = true
  actionError.value = ''
  try {
    await applicationApi.createInterview(record.applicationId, {
      interviewTime: inviteForm.interviewTime,
      method: inviteForm.method,
      address: inviteForm.address,
      meetingLink: inviteForm.meetingLink,
      contactName: inviteForm.contactName,
      note: inviteForm.note
    })
    inviteVisible.value = false
    await loadApplications()
    selectedId.value = record.applicationId
    ElMessage.success('面试邀约已创建')
  } catch {
    actionError.value = '请求失败'
    ElMessage.error('请求失败')
  } finally {
    actionLoading.value = false
  }
}

function parseSkills(value?: unknown) {
  if (!value) return []
  const source = typeof value === 'string' ? safeJson(value) : value
  const items = Array.isArray(source) ? source : String(value).split(/[,，、\n]/)
  return items
    .map((item) => {
      if (typeof item === 'string') return item
      if (item && typeof item === 'object') {
        const record = item as Record<string, unknown>
        return String(record.skillName || record.name || record.title || '')
      }
      return ''
    })
    .map((item) => item.trim())
    .filter(Boolean)
}

function parseExperiences(value?: unknown) {
  if (!value) return []
  const source = typeof value === 'string' ? safeJson(value) : value
  if (!Array.isArray(source)) return []
  return source
    .map((item) => {
      if (!item || typeof item !== 'object') return null
      const record = item as Record<string, unknown>
      return {
        company: String(record.company || record.companyName || '经历'),
        role: String(record.role || record.title || record.position || ''),
        time: String(record.time || record.period || record.startEnd || ''),
        description: String(record.description || record.detail || record.content || '')
      }
    })
    .filter((item): item is { company: string; role: string; time: string; description: string } => Boolean(item))
}

function safeJson(value: string) {
  try {
    return JSON.parse(value)
  } catch {
    return value
  }
}
</script>

<template>
  <div class="h-[calc(100vh-64px-48px)] overflow-hidden bg-[#f8f9ff] text-[#121c2a]">
    <header class="mb-4 flex flex-wrap items-start justify-between gap-4">
      <div>
        <div class="flex items-center gap-2 text-[14px] text-[#434655]">
          <span>企业工作台</span>
          <span>›</span>
          <span class="font-medium text-[#121c2a]">投递处理</span>
        </div>
        <h2 class="mt-2 text-[28px] font-semibold leading-9">企业投递处理</h2>
      </div>
      <button class="inline-flex items-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] font-semibold text-[#121c2a] transition hover:bg-[#eff4ff] disabled:cursor-wait disabled:opacity-60" :disabled="loading" @click="loadApplications()">
        <RefreshCw class="h-4 w-4" />刷新
      </button>
    </header>

    <main class="grid h-[calc(100%-72px)] grid-cols-[380px_1fr] gap-6 overflow-hidden">
      <aside class="flex min-h-0 flex-col overflow-hidden rounded-xl border border-[#c4c5d7] bg-white shadow-sm">
        <div class="border-b border-[#c4c5d7] bg-[#eff4ff] p-4">
          <div class="mb-4 grid grid-cols-4 gap-2">
            <div class="rounded-lg bg-white p-3 text-center">
              <p class="text-[11px] text-[#434655]">总数</p>
              <p class="font-mono text-[20px] font-bold text-[#0037b0]">{{ loading ? '...' : error ? '请求失败' : summary.total }}</p>
            </div>
            <div class="rounded-lg bg-white p-3 text-center">
              <p class="text-[11px] text-[#434655]">待处理</p>
              <p class="font-mono text-[20px] font-bold text-[#b45309]">{{ loading ? '...' : error ? '-' : summary.pending }}</p>
            </div>
            <div class="rounded-lg bg-white p-3 text-center">
              <p class="text-[11px] text-[#434655]">面试</p>
              <p class="font-mono text-[20px] font-bold text-[#15803d]">{{ loading ? '...' : error ? '-' : summary.interviews }}</p>
            </div>
            <div class="rounded-lg bg-white p-3 text-center">
              <p class="text-[11px] text-[#434655]">淘汰</p>
              <p class="font-mono text-[20px] font-bold text-[#ba1a1a]">{{ loading ? '...' : error ? '-' : summary.rejected }}</p>
            </div>
          </div>

          <label class="relative block">
            <Search class="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[#747686]" />
            <input v-model="keyword" class="w-full rounded-lg border border-[#c4c5d7] bg-white py-2 pl-10 pr-3 text-[14px] outline-none transition focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="搜索候选人、职位或城市" />
          </label>

          <select v-model="selectedStatus" class="mt-3 w-full rounded-lg border border-[#c4c5d7] bg-white px-3 py-2 text-[14px] outline-none transition focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]">
            <option v-for="option in statusOptions" :key="option.value" :value="option.value">{{ option.label }}</option>
          </select>
        </div>

        <div class="custom-scrollbar flex-1 space-y-2 overflow-y-auto p-2">
          <div v-if="loading" class="flex h-40 items-center justify-center gap-2 text-[14px] font-semibold text-[#0037b0]">
            <LoaderCircle class="h-5 w-5 animate-spin" />加载中
          </div>
          <div v-else-if="error" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-8 text-center text-[14px] font-bold text-[#ba1a1a]">请求失败</div>
          <div v-else-if="!visibleRecords.length" class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] px-4 py-8 text-center text-[14px] font-medium text-[#434655]">暂无投递</div>
          <template v-else>
            <button v-for="record in visibleRecords" :key="record.applicationId" class="w-full rounded-lg border p-4 text-left transition" :class="String(selectedApplication?.applicationId) === String(record.applicationId) ? 'border-2 border-[#0037b0] bg-white shadow-sm' : 'border-[#c4c5d7] bg-white hover:border-[#b7c4ff] hover:bg-[#eff4ff]'" @click="selectRecord(record)">
              <div class="mb-3 flex items-start justify-between gap-3">
                <div class="min-w-0">
                  <h3 class="truncate text-[16px] font-semibold leading-6">{{ record.candidate }}</h3>
                  <p class="truncate text-[12px] leading-5 text-[#434655]">{{ record.jobTitle }}</p>
                </div>
                <span :class="['shrink-0 rounded-full border px-2 py-0.5 text-[11px] font-semibold', record.statusClass]">{{ record.statusLabel }}</span>
              </div>
              <div class="flex items-center justify-between text-[12px] text-[#747686]">
                <span class="inline-flex items-center gap-1"><MapPin class="h-3.5 w-3.5" />{{ record.candidateCity }}</span>
                <span>{{ record.time }}</span>
              </div>
              <div class="mt-3 flex items-center justify-between">
                <span class="text-[12px] text-[#434655]">AI 匹配度</span>
                <span :class="['font-mono text-[18px] font-bold', scoreClass(record.score)]">{{ record.score }}%</span>
              </div>
            </button>
          </template>
        </div>
      </aside>

      <section v-if="selectedApplication" class="custom-scrollbar min-h-0 overflow-y-auto pr-2">
        <section class="mb-6 rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
          <div class="flex flex-wrap items-start justify-between gap-5">
            <div class="flex min-w-0 items-start gap-4">
              <div class="grid h-14 w-14 shrink-0 place-items-center rounded-full bg-[#0037b0] text-[22px] font-bold text-white">{{ selectedApplication.candidate.slice(0, 1) }}</div>
              <div class="min-w-0">
                <div class="flex flex-wrap items-center gap-3">
                  <h1 class="text-[30px] font-semibold leading-10">{{ selectedApplication.candidate }}</h1>
                  <span :class="['rounded-full border px-3 py-1 text-[12px] font-semibold', selectedApplication.statusClass]">{{ selectedApplication.statusLabel }}</span>
                </div>
                <p class="mt-1 text-[14px] leading-6 text-[#434655]">{{ selectedApplication.candidateTitle }} · {{ selectedApplication.workYears || 0 }}年经验 · {{ selectedApplication.educationLevel || '学历未填写' }}</p>
                <div class="mt-2 flex flex-wrap gap-5 text-[14px] text-[#434655]">
                  <span class="flex items-center gap-1"><Mail class="h-4 w-4" />{{ selectedApplication.candidateEmail || '-' }}</span>
                  <span class="flex items-center gap-1"><MapPin class="h-4 w-4" />{{ selectedApplication.candidateCity }}</span>
                  <span class="flex items-center gap-1"><BriefcaseBusiness class="h-4 w-4" />{{ selectedApplication.jobTitle }}</span>
                </div>
              </div>
            </div>
            <div class="rounded-lg border border-[#c4c5d7] bg-[#eff4ff] px-8 py-4 text-center">
              <p class="text-[12px] font-medium text-[#0037b0]">AI 综合匹配度</p>
              <p class="mt-1 font-mono text-[40px] font-bold leading-10 text-[#0037b0]">{{ selectedApplication.score }}%</p>
            </div>
          </div>

          <div class="mt-6 flex flex-wrap gap-3">
            <button class="inline-flex items-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] font-semibold text-[#121c2a] transition hover:bg-[#eff4ff] disabled:cursor-not-allowed disabled:opacity-50" :disabled="actionLoading || selectedClosed" @click="updateStatus('VIEWED')"><ZoomIn class="h-4 w-4" />标记已查看</button>
            <button class="inline-flex items-center gap-2 rounded-lg border border-[#fbbf24] bg-[#fffbeb] px-4 py-2 text-[14px] font-semibold text-[#b45309] transition hover:bg-[#fef3c7] disabled:cursor-not-allowed disabled:opacity-50" :disabled="actionLoading || selectedClosed" @click="updateStatus('INTERESTED')"><Sparkles class="h-4 w-4" />进入筛选</button>
            <button class="inline-flex items-center gap-2 rounded-lg bg-[#0037b0] px-4 py-2 text-[14px] font-semibold text-white shadow-sm transition hover:bg-[#0039b5] disabled:cursor-not-allowed disabled:opacity-50" :disabled="actionLoading || selectedClosed" @click="openInviteDialog"><CalendarClock class="h-4 w-4" />邀请面试</button>
            <button class="inline-flex items-center gap-2 rounded-lg border border-[#15803d] bg-[#f0fdf4] px-4 py-2 text-[14px] font-semibold text-[#15803d] transition hover:bg-[#dcfce7] disabled:cursor-not-allowed disabled:opacity-50" :disabled="actionLoading || selectedClosed" @click="updateStatus('HIRED')"><UserCheck class="h-4 w-4" />录用</button>
            <button class="inline-flex items-center gap-2 rounded-lg border border-[#ffdad6] bg-white px-4 py-2 text-[14px] font-semibold text-[#ba1a1a] transition hover:bg-[#fff8f7] disabled:cursor-not-allowed disabled:opacity-50" :disabled="actionLoading || selectedClosed" @click="updateStatus('REJECTED')"><Ban class="h-4 w-4" />淘汰</button>
          </div>

          <p v-if="selectedWithdrawn" class="mt-4 rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] px-4 py-3 text-[14px] font-semibold text-[#434655]">候选人已撤销该投递，企业端不能继续筛选、面试、录用或淘汰。</p>

          <p v-if="actionError" class="mt-4 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-bold text-[#ba1a1a]">请求失败</p>
        </section>

        <section class="mb-6 grid gap-6 lg:grid-cols-[1.2fr_0.8fr]">
          <article class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
            <h3 class="mb-5 flex items-center gap-2 text-[20px] font-semibold"><FileText class="h-5 w-5 text-[#0037b0]" />简历结构化信息</h3>
            <div class="grid gap-4 sm:grid-cols-2">
              <div class="rounded-lg bg-[#f8f9ff] p-4">
                <p class="text-[12px] text-[#434655]">期望岗位</p>
                <p class="mt-2 text-[16px] font-bold">{{ selectedApplication.expectedPosition || selectedApplication.jobTitle }}</p>
              </div>
              <div class="rounded-lg bg-[#f8f9ff] p-4">
                <p class="text-[12px] text-[#434655]">期望城市</p>
                <p class="mt-2 text-[16px] font-bold">{{ selectedApplication.expectedCity || selectedApplication.candidateCity }}</p>
              </div>
              <div class="rounded-lg bg-[#f8f9ff] p-4">
                <p class="text-[12px] text-[#434655]">专业</p>
                <p class="mt-2 text-[16px] font-bold">{{ selectedApplication.major || '-' }}</p>
              </div>
              <div class="rounded-lg bg-[#f8f9ff] p-4">
                <p class="text-[12px] text-[#434655]">投递来源</p>
                <p class="mt-2 text-[16px] font-bold">{{ selectedApplication.sourceLabel || selectedApplication.source || '-' }}</p>
              </div>
            </div>
            <div class="mt-5">
              <p class="mb-3 text-[13px] font-semibold text-[#434655]">技能标签</p>
              <div v-if="selectedSkills.length" class="flex flex-wrap gap-2">
                <span v-for="skill in selectedSkills" :key="skill" class="rounded-lg border border-[#c4c5d7] bg-[#eff4ff] px-3 py-1 text-[13px] font-semibold text-[#0037b0]">{{ skill }}</span>
              </div>
              <p v-else class="rounded-lg bg-[#f8f9ff] px-4 py-3 text-[14px] text-[#434655]">暂无技能标签</p>
            </div>
          </article>

          <article class="rounded-xl border border-[#d9e3f6] bg-[#eff4ff] p-6 shadow-sm">
            <h3 class="mb-4 flex items-center gap-2 text-[20px] font-semibold"><Sparkles class="h-5 w-5 text-[#0037b0]" />岗位匹配摘要</h3>
            <div class="space-y-4 text-[14px] leading-6 text-[#434655]">
              <p class="rounded-lg bg-white p-4"><strong class="text-[#121c2a]">投递职位：</strong>{{ selectedApplication.jobTitle }}</p>
              <p class="rounded-lg bg-white p-4"><strong class="text-[#121c2a]">职位城市：</strong>{{ selectedApplication.jobCity || '-' }}</p>
              <p class="whitespace-pre-line rounded-lg bg-white p-4"><strong class="text-[#121c2a]">备注：</strong>{{ selectedApplication.remark || '暂无备注' }}</p>
            </div>
          </article>
        </section>

        <section class="grid gap-6 lg:grid-cols-2">
          <article class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
            <h3 class="mb-5 text-[20px] font-semibold">相关职位要求</h3>
            <div class="space-y-4 text-[14px] leading-6 text-[#434655]">
              <p class="whitespace-pre-line rounded-lg bg-[#f8f9ff] p-4">{{ selectedApplication.jobDescription || '暂无职位描述' }}</p>
              <p class="whitespace-pre-line rounded-lg bg-[#f8f9ff] p-4">{{ selectedApplication.requirements || '暂无任职要求' }}</p>
            </div>
          </article>

          <article class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
            <h3 class="mb-5 text-[20px] font-semibold">经历摘要</h3>
            <div v-if="selectedExperiences.length" class="relative space-y-5 border-l border-[#d9e3f6] pl-6">
              <div v-for="item in selectedExperiences" :key="`${item.company}-${item.time}`" class="relative">
                <span class="absolute -left-[31px] top-1 h-3 w-3 rounded-full bg-[#0037b0] ring-4 ring-white" />
                <div class="flex flex-wrap justify-between gap-2">
                  <h4 class="text-[16px] font-semibold">{{ item.role || item.company }}</h4>
                  <span class="font-mono text-[12px] text-[#747686]">{{ item.time }}</span>
                </div>
                <p class="mt-1 text-[13px] font-semibold text-[#0037b0]">{{ item.company }}</p>
                <p class="mt-2 whitespace-pre-line rounded-lg bg-[#f8f9ff] p-3 text-[13px] leading-6 text-[#434655]">{{ item.description || '暂无描述' }}</p>
              </div>
            </div>
            <p v-else class="rounded-lg bg-[#f8f9ff] px-4 py-8 text-center text-[14px] font-semibold text-[#434655]">暂无经历摘要</p>
          </article>
        </section>
      </section>

      <section v-else class="grid min-h-0 place-items-center rounded-xl border border-[#c4c5d7] bg-white shadow-sm">
        <div class="text-center">
          <AlertCircle class="mx-auto mb-3 h-8 w-8 text-[#0037b0]" />
          <p class="text-[16px] font-bold text-[#121c2a]">{{ error ? '请求失败' : loading ? '加载中' : '暂无投递' }}</p>
        </div>
      </section>
    </main>

    <ElDialog v-model="inviteVisible" title="创建面试邀约" width="560px" destroy-on-close>
      <div class="space-y-4">
        <label class="block space-y-1">
          <span class="text-[13px] font-semibold text-[#434655]">面试时间</span>
          <input v-model="inviteForm.interviewTime" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] px-3 py-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="2026-06-30 14:00" />
        </label>
        <label class="block space-y-1">
          <span class="text-[13px] font-semibold text-[#434655]">面试方式</span>
          <select v-model="inviteForm.method" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] px-3 py-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]">
            <option value="ONLINE">线上</option>
            <option value="OFFLINE">线下</option>
            <option value="PHONE">电话</option>
          </select>
        </label>
        <label class="block space-y-1">
          <span class="text-[13px] font-semibold text-[#434655]">地点或会议链接</span>
          <input v-model="inviteForm.address" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] px-3 py-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="会议室地址" />
          <input v-model="inviteForm.meetingLink" class="mt-2 w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] px-3 py-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="线上会议链接" />
        </label>
        <label class="block space-y-1">
          <span class="text-[13px] font-semibold text-[#434655]">联系人</span>
          <input v-model="inviteForm.contactName" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] px-3 py-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="HR 联系人" />
        </label>
        <label class="block space-y-1">
          <span class="text-[13px] font-semibold text-[#434655]">备注</span>
          <textarea v-model="inviteForm.note" class="min-h-[96px] w-full resize-none rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] px-3 py-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="面试说明" />
        </label>
        <p v-if="actionError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-bold text-[#ba1a1a]">请求失败</p>
      </div>
      <template #footer>
        <div class="flex justify-end gap-3">
          <button class="rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] font-semibold text-[#121c2a] transition hover:bg-[#eff4ff]" @click="inviteVisible = false">取消</button>
          <button class="inline-flex items-center gap-2 rounded-lg bg-[#0037b0] px-4 py-2 text-[14px] font-semibold text-white transition hover:bg-[#0039b5] disabled:cursor-wait disabled:opacity-60" :disabled="actionLoading" @click="submitInvite">
            <LoaderCircle v-if="actionLoading" class="h-4 w-4 animate-spin" />
            <CheckCircle2 v-else class="h-4 w-4" />提交邀约
          </button>
        </div>
      </template>
    </ElDialog>
  </div>
</template>

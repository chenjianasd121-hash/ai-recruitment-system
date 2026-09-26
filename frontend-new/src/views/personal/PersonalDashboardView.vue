<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { AlertCircle, CheckCircle2, FileText, LoaderCircle, RefreshCw, Send, Star, TrendingUp } from 'lucide-vue-next'
import { applicationStatus } from '@/services/adapters/status.adapter'
import { personalDashboardApi, type DashboardStat, type PersonalDashboardData } from '@/services/api/personalDashboardApi'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'
import type { ApplicationItem } from '@/types/application'
import { readViewCache, writeViewCache } from '@/services/cache/viewCache'
import {
  PERSONAL_DASHBOARD_CACHE_KEY,
  RESUME_UPDATED_EVENT,
  type ResumeLifecycleStatus
} from '@/services/resumeEvents'

const dashboard = ref<PersonalDashboardData | null>(null)
const loading = ref(false)
const refreshing = ref(false)
const error = ref('')
let silentRefreshInFlight = false
let queuedSilentRefresh = false
let dashboardMounted = false
let resumeStatusPollTimer: number | null = null
const RESUME_STATUS_POLL_INTERVAL_MS = 2000

const stats = computed(() => (dashboard.value?.stats || []).map(statView))
const competencies = computed(() => dashboard.value?.competencies || [])
const submissions = computed(() => (dashboard.value?.applications?.recent || []).map(applicationView))
const documentedCompetencyCount = computed(() => competencies.value.filter((item) => Number(item.evidenceCount || 0) > 0).length)

async function loadDashboard(forceRefresh = false, silent = false) {
  if (forceRefresh && (loading.value || refreshing.value || silentRefreshInFlight)) {
    if (silent) queuedSilentRefresh = true
    return
  }
  if (!forceRefresh) {
    const cached = readViewCache<PersonalDashboardData>(PERSONAL_DASHBOARD_CACHE_KEY)
    if (cached && !dashboard.value) dashboard.value = cached
  }
  loading.value = !forceRefresh && !dashboard.value
  refreshing.value = forceRefresh && !silent
  silentRefreshInFlight = forceRefresh && silent
  error.value = ''
  try {
    dashboard.value = await personalDashboardApi.getDashboard()
    writeViewCache(PERSONAL_DASHBOARD_CACHE_KEY, dashboard.value)
  } catch {
    if (!dashboard.value) error.value = '请求失败'
  } finally {
    loading.value = false
    refreshing.value = false
    silentRefreshInFlight = false
    if (queuedSilentRefresh && dashboardMounted) {
      queuedSilentRefresh = false
      void refreshDashboardAfterResumeChange()
    }
  }
}

function handleResumeUpdated(event: Event) {
  const status = (event as CustomEvent<{ status?: ResumeLifecycleStatus }>).detail?.status
  if (!status) return
  applyOptimisticResumeStatus(status)
  void refreshDashboardAfterResumeChange()
}

async function refreshDashboardAfterResumeChange() {
  await loadDashboard(true, true)
  scheduleResumeStatusPoll()
}

function applyOptimisticResumeStatus(status: ResumeLifecycleStatus) {
  if (!dashboard.value) return
  const view = resumeLifecycleView(status)
  dashboard.value = {
    ...dashboard.value,
    resume: {
      ...(dashboard.value.resume || {}),
      status,
      statusText: view.value
    },
    stats: dashboard.value.stats.map((stat) => stat.key === 'resumeStatus'
      ? { ...stat, value: view.value, note: view.note, tone: view.tone }
      : stat)
  }
  scheduleResumeStatusPoll()
}

function resumeLifecycleView(status: ResumeLifecycleStatus) {
  if (status === 'UPLOADED') return { value: '已上传', note: '简历已上传，等待 AI 解析', tone: 'warning' }
  if (status === 'PARSING') return { value: '解析中', note: 'AI 正在提取简历信息与技能标签', tone: 'warning' }
  if (status === 'FAILED') return { value: '解析失败', note: '请前往简历中心重新尝试', tone: 'danger' }
  return { value: '已完成', note: '简历解析已完成，能力数据正在同步', tone: 'success' }
}

function scheduleResumeStatusPoll() {
  stopResumeStatusPoll()
  if (!dashboardMounted) return
  const status = String(dashboard.value?.resume?.status || '').toUpperCase()
  if (status !== 'UPLOADED' && status !== 'PARSING') return
  resumeStatusPollTimer = window.setTimeout(async () => {
    resumeStatusPollTimer = null
    await loadDashboard(true, true)
    scheduleResumeStatusPoll()
  }, RESUME_STATUS_POLL_INTERVAL_MS)
}

function stopResumeStatusPoll() {
  if (resumeStatusPollTimer === null) return
  window.clearTimeout(resumeStatusPollTimer)
  resumeStatusPollTimer = null
}

function statView(stat: DashboardStat) {
  return {
    ...stat,
    icon: statIcon(stat.key),
    iconClass: iconClass(stat.key, stat.tone),
    valueClass: stat.tone === 'danger' ? 'text-[#ba1a1a]' : 'text-[#121c2a]'
  }
}

function applicationView(item: ApplicationItem) {
  const status = applicationStatus(item.status)
  return {
    ...item,
    jobName: item.jobName || item.expectedPosition || '未命名职位',
    enterpriseName: item.enterpriseName || item.city || '-',
    statusText: item.statusText || status.label,
    statusClass: statusClass(status.variant),
    createdAt: formatDate(item.createdAt)
  }
}

function statIcon(key: string) {
  if (key === 'resumeStatus') return CheckCircle2
  if (key === 'recommendedJobs') return TrendingUp
  if (key === 'applications') return Send
  if (key === 'highMatches') return Star
  return FileText
}

function iconClass(key: string, tone?: string) {
  if (tone === 'danger') return 'bg-[#ffdad6] text-[#ba1a1a]'
  if (tone === 'warning') return 'bg-[#FEF08A] text-[#CA8A04]'
  if (key === 'applications') return 'bg-[#FEF08A] text-[#CA8A04]'
  if (key === 'recommendedJobs') return 'bg-[#DCFCE7] text-[#16A34A]'
  return 'bg-[#dce1ff] text-[#0037b0]'
}

function statusClass(variant: string) {
  if (variant === 'success') return 'bg-[#DCFCE7] text-[#16A34A]'
  if (variant === 'warning') return 'bg-[#FEF08A] text-[#CA8A04]'
  if (variant === 'error') return 'bg-[#ffdad6] text-[#ba1a1a]'
  if (variant === 'info') return 'bg-[#dce1ff] text-[#0037b0]'
  return 'bg-[#d9e3f6] text-[#434655]'
}

function formatDate(value?: string) {
  return value ? value.replace('T', ' ').slice(0, 16) : '-'
}

onMounted(() => {
  dashboardMounted = true
  window.addEventListener(RESUME_UPDATED_EVENT, handleResumeUpdated)
  void loadDashboard().then(scheduleResumeStatusPoll)
})

onBeforeUnmount(() => {
  dashboardMounted = false
  queuedSilentRefresh = false
  window.removeEventListener(RESUME_UPDATED_EVENT, handleResumeUpdated)
  stopResumeStatusPoll()
})
</script>

<template>
  <div class="min-h-[calc(100vh-64px)] bg-[#f8f9ff] text-[#121c2a]">
    <div v-if="loading" class="grid min-h-[calc(100vh-64px)] place-items-center text-[#0037b0]">
      <div class="flex items-center gap-3 text-[14px] font-semibold">
        <LoaderCircle class="h-5 w-5 animate-spin" />
        加载中
      </div>
    </div>

    <div v-else-if="error" class="grid min-h-[calc(100vh-64px)] place-items-center">
      <section class="rounded-xl border border-[#ffdad6] bg-white px-10 py-8 text-center shadow-sm">
        <AlertCircle class="mx-auto mb-3 h-8 w-8 text-[#ba1a1a]" />
        <p class="text-[16px] font-bold text-[#ba1a1a]">请求失败</p>
      </section>
    </div>

    <template v-else>
    <div class="mb-4 flex justify-end">
      <button class="flex items-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] font-semibold text-[#0037b0] shadow-sm transition hover:border-[#0037b0] hover:bg-[#eff4ff] disabled:cursor-not-allowed disabled:opacity-60" type="button" :disabled="loading || refreshing" @click="loadDashboard(true)">
        <RefreshCw :class="['h-4 w-4', refreshing && 'animate-spin']" />
        {{ refreshing ? '刷新中' : '刷新数据' }}
      </button>
    </div>

    <div class="grid grid-cols-1 gap-6 md:grid-cols-2 lg:grid-cols-4">
      <section v-for="stat in stats" :key="stat.key" class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm transition-shadow duration-300 hover:shadow-md">
        <div class="mb-2 flex items-start justify-between">
          <h3 class="text-[14px] leading-[22px] text-[#434655]">{{ stat.title }}</h3>
          <span :class="['grid h-9 w-9 place-items-center rounded-lg', stat.iconClass]"><component :is="stat.icon" class="h-5 w-5" /></span>
        </div>
        <div :class="['mb-2 font-[Inter] text-[36px] font-bold leading-[44px]', stat.valueClass]">{{ stat.value }}</div>
        <div class="text-[12px] leading-[18px]" :class="stat.tone === 'success' ? 'text-[#16A34A]' : 'text-[#434655]'">{{ stat.note }}</div>
      </section>
    </div>

    <div class="mt-8 grid grid-cols-1 gap-6 lg:grid-cols-2">
      <section class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
        <div class="mb-6 flex items-start justify-between gap-4">
          <div>
            <h2 class="text-[20px] font-semibold leading-[28px] text-[#121c2a]">技能证据概览</h2>
            <p class="mt-1 text-[12px] leading-[18px] text-[#747686]">技能名称、原文依据与来源状态</p>
          </div>
          <span v-if="competencies.length" class="shrink-0 rounded bg-[#dcfce7] px-2.5 py-1 text-[12px] font-semibold text-[#15803d]">{{ documentedCompetencyCount }}/{{ competencies.length }} 项有依据</span>
        </div>
        <div v-if="!competencies.length" class="grid h-64 place-items-center rounded-lg border border-[#c4c5d7]/40 bg-[#f8f9ff] text-[14px] font-semibold text-[#434655]">
          暂无技能证据
        </div>
        <div v-else class="max-h-64 space-y-3 overflow-y-auto pr-1">
          <article v-for="item in competencies" :key="item.name" class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3">
            <div class="flex items-center justify-between gap-3">
              <span class="min-w-0 truncate text-[14px] font-semibold text-[#121c2a]">{{ item.name }}</span>
              <span class="shrink-0 rounded px-2 py-0.5 text-[11px] font-semibold" :class="Number(item.evidenceCount || 0) > 0 ? 'bg-[#dcfce7] text-[#15803d]' : 'bg-[#fef3c7] text-[#a16207]'">
                {{ Number(item.evidenceCount || 0) > 0 ? `${item.evidenceCount} 条依据` : '待补充依据' }}
              </span>
            </div>
            <p class="mt-2 line-clamp-2 text-[12px] leading-[18px] text-[#434655]">{{ item.evidence || '当前仅识别到技能名称，尚未关联具体项目、职责或成果。' }}</p>
          </article>
        </div>
      </section>

      <section class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
        <h2 class="mb-6 text-[20px] font-semibold leading-[28px] text-[#121c2a]">最近投递记录</h2>
        <div v-if="!submissions.length" class="grid min-h-[224px] place-items-center rounded-lg border border-[#c4c5d7]/40 bg-[#f8f9ff] text-[14px] font-semibold text-[#434655]">
          暂无投递记录
        </div>
        <div v-else class="space-y-4">
          <article v-for="item in submissions" :key="item.jobName" class="flex items-center justify-between rounded-lg border border-[#c4c5d7] p-4 transition-colors hover:bg-[#eff4ff]">
            <div class="min-w-0 flex flex-col pr-4"><span class="truncate font-bold text-[#121c2a]">{{ item.jobName }}</span><span class="truncate text-sm text-[#434655]">{{ item.enterpriseName }}</span></div>
            <div class="flex shrink-0 flex-col items-end"><span :class="['rounded-full px-2 py-1 text-[12px]', item.statusClass]">{{ item.statusText }}</span><span class="mt-1 text-[12px] text-[#434655]">{{ item.createdAt }}</span></div>
          </article>
        </div>
      </section>
    </div>

    <FooterInfoLinks />
    </template>
  </div>
</template>

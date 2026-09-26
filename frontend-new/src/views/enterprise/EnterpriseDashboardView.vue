<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElDialog } from 'element-plus'
import 'element-plus/es/components/dialog/style/css'
import { BriefcaseBusiness, CalendarCheck, Send, Sparkles, TrendingDown, TrendingUp, Users } from 'lucide-vue-next'
import { applicationApi } from '@/services/api/applicationApi'
import { enterpriseDashboardApi, type EnterpriseDashboardCandidate, type EnterpriseDashboardData, type EnterpriseDashboardReport } from '@/services/api/enterpriseDashboardApi'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'

const icons = [BriefcaseBusiness, Send, Sparkles, CalendarCheck]
const failureLabels = ['在招职位数', '今日收到简历', 'AI初筛通过率', '面试安排数']
const toneClass: Record<string, string> = {
  primary: 'bg-[#e6eeff] text-[#0037b0]',
  success: 'bg-[#dcfce7] text-[#15803d]',
  warning: 'bg-[#ffeded] text-[#ba1a1a]'
}

const dashboard = ref<EnterpriseDashboardData | null>(null)
const loading = ref(false)
const failed = ref(false)
const actionLoading = ref<Record<string, boolean>>({})
const actionFailed = ref<Record<string, boolean>>({})
const reportVisible = ref(false)
const reportLoading = ref(false)
const reportFailed = ref(false)
const report = ref<EnterpriseDashboardReport | null>(null)

const stats = computed(() => dashboard.value?.stats || [])
const hotJobs = computed(() => dashboard.value?.hotJobs || [])
const candidates = computed(() => dashboard.value?.candidates || [])
const activityRows = computed(() => dashboard.value?.activityTrend || [])
const maxTrendCount = computed(() => Math.max(1, ...activityRows.value.map((point) => Number(point.count) || 0)))
const activityPoints = computed(() => {
  const rows = activityRows.value
  const chartLeft = 80
  const chartRight = 560
  const chartTop = 50
  const chartBottom = 250
  return rows.map((point, index) => {
    const x = rows.length <= 1 ? (chartLeft + chartRight) / 2 : chartLeft + ((chartRight - chartLeft) * index) / (rows.length - 1)
    const y = chartBottom - ((Number(point.count) || 0) / maxTrendCount.value) * (chartBottom - chartTop)
    return { ...point, x, y }
  })
})
const trendPath = computed(() => activityPoints.value.map((point) => `${point.x} ${point.y}`).join(' L '))
const trendAreaPath = computed(() => {
  const points = activityPoints.value
  if (!points.length) return ''
  return `M ${trendPath.value} L ${points[points.length - 1].x} 250 L ${points[0].x} 250 Z`
})
const trendTicks = computed(() => [0, 1, 2, 3, 4].map((index) => ({
  key: index,
  value: Math.round((maxTrendCount.value * index) / 4),
  y: 250 - index * 50
})))

async function loadDashboard() {
  loading.value = true
  failed.value = false
  try {
    dashboard.value = await enterpriseDashboardApi.getDashboard()
  } catch {
    dashboard.value = null
    failed.value = true
  } finally {
    loading.value = false
  }
}

function actionKey(candidate: EnterpriseDashboardCandidate) {
  return String(candidate.applicationId)
}

function setActionState(target: typeof actionLoading, key: string, value: boolean) {
  target.value = { ...target.value, [key]: value }
}

function isInvited(candidate: EnterpriseDashboardCandidate) {
  return candidate.status === 'INTERVIEW' || candidate.status === 'INVITED'
}

async function inviteCandidate(candidate: EnterpriseDashboardCandidate) {
  const key = actionKey(candidate)
  setActionState(actionLoading, key, true)
  setActionState(actionFailed, key, false)
  try {
    await applicationApi.updateStatus(candidate.applicationId, 'INTERVIEW')
    await loadDashboard()
  } catch {
    setActionState(actionFailed, key, true)
  } finally {
    setActionState(actionLoading, key, false)
  }
}

async function openReportDialog() {
  reportVisible.value = true
  reportLoading.value = true
  reportFailed.value = false
  report.value = null
  try {
    report.value = await enterpriseDashboardApi.getReport()
  } catch {
    reportFailed.value = true
  } finally {
    reportLoading.value = false
  }
}

function formatReportTime(value?: string) {
  if (!value) return '-'
  return value.replace('T', ' ').slice(0, 19)
}

onMounted(loadDashboard)
</script>

<template>
  <div class="min-h-[calc(100vh-64px-48px)] bg-[#f8f9ff] text-[#121c2a]">
    <header class="mb-8">
      <h2 class="text-[30px] font-semibold leading-10">企业工作台</h2>
      <p class="mt-1 text-[14px] leading-[22px] text-[#434655]">{{ failed ? '请求失败' : loading ? '正在加载企业工作台数据...' : dashboard?.welcomeText || '暂无工作台数据' }}</p>
    </header>

    <section class="grid gap-6 md:grid-cols-2 xl:grid-cols-4">
      <template v-if="failed">
        <article v-for="(label, index) in failureLabels" :key="label" class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
          <div class="mb-4 flex items-start justify-between">
            <p class="text-[14px] font-medium leading-[22px] text-[#434655]">{{ label }}</p>
            <span class="grid h-8 w-8 place-items-center rounded-full bg-[#ffeded] text-[#ba1a1a]"><component :is="icons[index]" class="h-4 w-4" /></span>
          </div>
          <p class="text-[20px] font-semibold leading-7 text-[#ba1a1a]">请求失败</p>
        </article>
      </template>
      <template v-else-if="loading">
        <article v-for="(label, index) in failureLabels" :key="label" class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
          <div class="mb-4 flex items-start justify-between">
            <p class="text-[14px] font-medium leading-[22px] text-[#434655]">{{ label }}</p>
            <span class="grid h-8 w-8 place-items-center rounded-full bg-[#e6eeff] text-[#0037b0]"><component :is="icons[index]" class="h-4 w-4" /></span>
          </div>
          <p class="text-[20px] font-semibold leading-7 text-[#434655]">加载中</p>
        </article>
      </template>
      <template v-else>
        <article v-for="(stat, index) in stats" :key="stat.label" class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm transition hover:-translate-y-0.5 hover:shadow-md">
          <div class="mb-4 flex items-start justify-between">
            <p class="text-[14px] font-medium leading-[22px] text-[#434655]">{{ stat.label }}</p>
            <span :class="['grid h-8 w-8 place-items-center rounded-full', toneClass[stat.tone] || toneClass.primary]"><component :is="icons[index]" class="h-4 w-4" /></span>
          </div>
          <p class="font-[Inter] text-[36px] font-bold leading-[44px]">{{ stat.value }}</p>
          <p class="mt-2 flex items-center gap-1 text-[12px] leading-[18px]" :class="stat.tone === 'warning' ? 'text-[#ba1a1a]' : 'text-[#15803d]'">
            <component :is="stat.tone === 'warning' ? TrendingDown : TrendingUp" class="h-4 w-4" />
            <span class="font-semibold">{{ stat.change }}</span>
            <span class="ml-1 text-[#434655]">{{ stat.compare }}</span>
          </p>
        </article>
      </template>
    </section>

    <section class="mt-8 grid gap-6 xl:grid-cols-[1.5fr_1fr]">
      <article class="h-[360px] rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
        <div class="mb-6 flex items-center justify-between">
          <h3 class="text-[20px] font-semibold leading-7">近 30 日人才库活跃趋势</h3>
          <button class="text-[14px] font-medium text-[#0037b0] hover:underline" @click="openReportDialog">查看报告</button>
        </div>
        <div v-if="failed" class="grid h-[270px] place-items-center rounded-lg bg-[#fff8f7] text-[16px] font-semibold text-[#ba1a1a]">请求失败</div>
        <div v-else-if="loading" class="grid h-[270px] place-items-center rounded-lg bg-[#f8f9ff] text-[16px] font-semibold text-[#434655]">加载中</div>
        <div v-else-if="!activityPoints.length" class="grid h-[270px] place-items-center rounded-lg bg-[#f8f9ff] text-[16px] font-semibold text-[#434655]">暂无数据</div>
        <div v-else class="h-[270px] rounded-lg bg-white">
          <svg class="h-full w-full" preserveAspectRatio="none" viewBox="0 0 600 300">
            <line v-for="line in [250, 200, 150, 100, 50]" :key="line" stroke="#e0e3e6" :stroke-dasharray="line === 250 ? '0' : '4'" stroke-width="1" x1="50" x2="580" :y1="line" :y2="line" />
            <text v-for="tick in trendTicks" :key="tick.key" fill="#747686" font-size="12" text-anchor="end" x="40" :y="tick.y + 4">{{ tick.value }}</text>
            <text v-for="point in activityPoints" :key="point.date" fill="#747686" font-size="12" text-anchor="middle" :x="point.x" y="270">{{ point.date }}</text>
            <path :d="trendAreaPath" fill="url(#dashboard-gradient)" opacity="0.2" />
            <path :d="`M ${trendPath}`" fill="none" stroke="#1d4ed8" stroke-linecap="round" stroke-linejoin="round" stroke-width="4" />
            <circle v-for="point in activityPoints" :key="`${point.date}-dot`" :cx="point.x" :cy="point.y" fill="#1d4ed8" r="5" />
            <defs>
              <linearGradient id="dashboard-gradient" x1="0" x2="0" y1="0" y2="1">
                <stop offset="0%" stop-color="#1d4ed8" stop-opacity="1" />
                <stop offset="100%" stop-color="#1d4ed8" stop-opacity="0" />
              </linearGradient>
            </defs>
          </svg>
        </div>
      </article>

      <article class="h-[360px] rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
        <h3 class="mb-16 text-[20px] font-semibold leading-7">热门急招岗位投递量 Top 3</h3>
        <div v-if="failed" class="grid h-[210px] place-items-center rounded-lg bg-[#fff8f7] text-[16px] font-semibold text-[#ba1a1a]">请求失败</div>
        <div v-else-if="loading" class="grid h-[210px] place-items-center rounded-lg bg-[#f8f9ff] text-[16px] font-semibold text-[#434655]">加载中</div>
        <div v-else-if="!hotJobs.length" class="grid h-[210px] place-items-center rounded-lg bg-[#f8f9ff] text-[16px] font-semibold text-[#434655]">暂无数据</div>
        <div v-else class="space-y-6">
          <div v-for="(job, index) in hotJobs" :key="job.name">
            <div class="mb-2 flex items-center justify-between text-[14px] leading-[22px]">
              <span>{{ job.name }}</span>
              <span class="font-mono font-medium">{{ job.count }}</span>
            </div>
            <div class="h-3 overflow-hidden rounded-full bg-[#d9e3f6]"><div class="h-full rounded-full bg-[#1d4ed8]" :style="{ width: `${job.percent}%`, opacity: 1 - index * 0.16 }" /></div>
          </div>
        </div>
      </article>
    </section>

    <section class="mt-8">
      <div class="mb-6 flex items-center justify-between">
        <h3 class="text-[24px] font-semibold leading-8">AI 高优推荐候选人（实时更新）</h3>
        <RouterLink class="flex items-center gap-1 text-[14px] font-medium text-[#0037b0] hover:underline" to="/enterprise/recommendations">查看全部 <span aria-hidden="true">→</span></RouterLink>
      </div>
      <div v-if="failed" class="grid min-h-[220px] place-items-center rounded-xl border border-[#c4c5d7] bg-[#fff8f7] text-[16px] font-semibold text-[#ba1a1a]">请求失败</div>
      <div v-else-if="loading" class="grid min-h-[220px] place-items-center rounded-xl border border-[#c4c5d7] bg-white text-[16px] font-semibold text-[#434655]">加载中</div>
      <div v-else-if="!candidates.length" class="grid min-h-[220px] place-items-center rounded-xl border border-[#c4c5d7] bg-white text-[16px] font-semibold text-[#434655]">暂无数据</div>
      <div v-else class="grid gap-6 lg:grid-cols-3">
        <article v-for="candidate in candidates" :key="candidate.applicationId" class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm transition hover:-translate-y-0.5 hover:shadow-md">
          <div class="mb-4 flex items-start gap-4">
            <div class="grid h-14 w-14 shrink-0 place-items-center rounded-full border border-[#c4c5d7] bg-[#e6eeff] text-[18px] font-bold text-[#0037b0]">{{ candidate.name.slice(0, 1) }}</div>
            <div class="flex-1">
              <div class="flex items-start justify-between gap-3">
                <div>
                  <h4 class="text-[20px] font-semibold leading-7">{{ candidate.name }}</h4>
                  <p class="text-[14px] leading-[22px] text-[#434655]">{{ candidate.role }}</p>
                </div>
                <div class="text-right">
                  <p class="font-mono text-[14px] font-bold leading-5 text-[#15803d]">{{ candidate.match }}%</p>
                  <p class="text-[12px] leading-[18px] text-[#434655]">匹配度</p>
                </div>
              </div>
            </div>
          </div>
          <div class="mb-6 flex flex-wrap gap-2"><span v-for="tag in candidate.tags" :key="tag" class="rounded border border-[#c4c5d7]/30 bg-[#f8f9ff] px-2 py-1 text-[12px] leading-[18px] text-[#0037b0]">{{ tag }}</span></div>
          <div class="flex items-center justify-between border-t border-[#c4c5d7] pt-4">
            <span class="text-[12px] leading-[18px] text-[#434655]">{{ candidate.deliveredAt }}投递</span>
            <div class="text-right">
              <button class="rounded-lg bg-[#1d4ed8] px-4 py-2 text-[14px] leading-[22px] text-white transition hover:bg-[#0037b0] disabled:cursor-not-allowed disabled:bg-[#8aa4dc]" :disabled="isInvited(candidate) || actionLoading[actionKey(candidate)]" @click="inviteCandidate(candidate)"><Users class="mr-1 inline h-4 w-4" />{{ actionLoading[actionKey(candidate)] ? '提交中' : isInvited(candidate) ? '已邀面试' : '邀请面试' }}</button>
              <p v-if="actionFailed[actionKey(candidate)]" class="mt-2 text-[12px] font-semibold text-[#ba1a1a]">请求失败</p>
            </div>
          </div>
        </article>
      </div>
    </section>

    <ElDialog v-model="reportVisible" width="860px" align-center destroy-on-close>
      <template #header>
        <div>
          <p class="text-[13px] font-semibold text-[#0037b0]">招聘数据报告</p>
          <h3 class="mt-1 text-[22px] font-semibold leading-8 text-[#121c2a]">{{ report?.title || '企业人才库活跃趋势报告' }}</h3>
        </div>
      </template>

      <div v-if="reportLoading" class="grid min-h-[360px] place-items-center rounded-xl bg-[#f8f9ff] text-[16px] font-semibold text-[#434655]">报告生成中...</div>
      <div v-else-if="reportFailed" class="grid min-h-[300px] place-items-center rounded-xl bg-[#fff8f7] text-[16px] font-semibold text-[#ba1a1a]">请求失败</div>
      <div v-else-if="report" class="max-h-[70vh] overflow-y-auto pr-2 text-[#121c2a]">
        <section class="rounded-xl border border-[#d9e3f6] bg-[#f8f9ff] p-5">
          <div class="flex flex-wrap items-center justify-between gap-3">
            <div>
              <p class="text-[13px] font-semibold text-[#434655]">{{ report.enterpriseName }} · {{ report.period }}</p>
              <p class="mt-2 text-[15px] leading-7 text-[#121c2a]">{{ report.overview }}</p>
            </div>
            <div class="rounded-lg border border-[#c4c5d7] bg-white px-4 py-3 text-right text-[12px] leading-5 text-[#434655]">
              <p>生成时间：{{ formatReportTime(report.generatedAt) }}</p>
              <p>数据来源：{{ report.source }}</p>
            </div>
          </div>
        </section>

        <section class="mt-5 grid gap-4 md:grid-cols-4">
          <article v-for="metric in report.metrics" :key="metric.label" class="rounded-xl border border-[#d9e3f6] bg-white p-4">
            <p class="text-[13px] text-[#434655]">{{ metric.label }}</p>
            <p class="mt-2 font-[Inter] text-[26px] font-bold leading-8 text-[#0037b0]">{{ metric.value }}</p>
            <p class="mt-2 text-[12px] leading-5 text-[#747686]">{{ metric.note }}</p>
          </article>
        </section>

        <section class="mt-5 grid gap-5 lg:grid-cols-2">
          <article class="rounded-xl border border-[#d9e3f6] bg-white p-5">
            <h4 class="text-[17px] font-semibold leading-6">关键洞察</h4>
            <ul class="mt-4 space-y-3 text-[14px] leading-6 text-[#434655]">
              <li v-for="item in report.insights" :key="item" class="flex gap-2"><span class="mt-2 h-1.5 w-1.5 shrink-0 rounded-full bg-[#1d4ed8]" />{{ item }}</li>
            </ul>
          </article>
          <article class="rounded-xl border border-[#d9e3f6] bg-white p-5">
            <h4 class="text-[17px] font-semibold leading-6">风险提醒</h4>
            <ul class="mt-4 space-y-3 text-[14px] leading-6 text-[#434655]">
              <li v-for="item in report.risks" :key="item" class="flex gap-2"><span class="mt-2 h-1.5 w-1.5 shrink-0 rounded-full bg-[#ba1a1a]" />{{ item }}</li>
            </ul>
          </article>
        </section>

        <section class="mt-5 rounded-xl border border-[#d9e3f6] bg-white p-5">
          <h4 class="text-[17px] font-semibold leading-6">下一步动作建议</h4>
          <ol class="mt-4 grid gap-3 md:grid-cols-2">
            <li v-for="(item, index) in report.actions" :key="item" class="flex gap-3 rounded-lg bg-[#f8f9ff] p-3 text-[14px] leading-6 text-[#434655]">
              <span class="grid h-6 w-6 shrink-0 place-items-center rounded-full bg-[#1d4ed8] text-[12px] font-bold text-white">{{ index + 1 }}</span>
              <span>{{ item }}</span>
            </li>
          </ol>
        </section>

        <section class="mt-5 grid gap-5 lg:grid-cols-2">
          <article class="rounded-xl border border-[#d9e3f6] bg-white p-5">
            <h4 class="mb-4 text-[17px] font-semibold leading-6">热门岗位</h4>
            <div v-if="!report.hotJobs.length" class="rounded-lg bg-[#f8f9ff] p-6 text-center text-[14px] font-semibold text-[#747686]">暂无数据</div>
            <div v-else class="space-y-4">
              <div v-for="job in report.hotJobs" :key="job.name">
                <div class="mb-2 flex items-center justify-between text-[14px] leading-5">
                  <span class="font-semibold">{{ job.name }}</span>
                  <span class="font-mono text-[#0037b0]">{{ job.count }}</span>
                </div>
                <div class="h-2 overflow-hidden rounded-full bg-[#d9e3f6]"><div class="h-full rounded-full bg-[#1d4ed8]" :style="{ width: `${job.percent}%` }" /></div>
              </div>
            </div>
          </article>

          <article class="rounded-xl border border-[#d9e3f6] bg-white p-5">
            <h4 class="mb-4 text-[17px] font-semibold leading-6">重点候选人</h4>
            <div v-if="!report.candidates.length" class="rounded-lg bg-[#f8f9ff] p-6 text-center text-[14px] font-semibold text-[#747686]">暂无数据</div>
            <div v-else class="space-y-3">
              <div v-for="candidate in report.candidates" :key="candidate.applicationId" class="rounded-lg border border-[#d9e3f6] p-3">
                <div class="flex items-start justify-between gap-3">
                  <div>
                    <p class="font-semibold">{{ candidate.name }}</p>
                    <p class="mt-1 text-[12px] text-[#434655]">{{ candidate.role }} · {{ candidate.deliveredAt }}投递</p>
                  </div>
                  <span class="font-mono text-[16px] font-bold text-[#15803d]">{{ candidate.match }}%</span>
                </div>
                <div class="mt-3 flex flex-wrap gap-2"><span v-for="tag in candidate.tags" :key="tag" class="rounded border border-[#c4c5d7]/30 bg-[#f8f9ff] px-2 py-1 text-[11px] leading-4 text-[#0037b0]">{{ tag }}</span></div>
              </div>
            </div>
          </article>
        </section>
      </div>
    </ElDialog>

    <FooterInfoLinks />
  </div>
</template>

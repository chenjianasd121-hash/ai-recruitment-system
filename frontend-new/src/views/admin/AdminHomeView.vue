<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElDialog } from 'element-plus'
import 'element-plus/es/components/dialog/style/css'
import { BarChart3, Building2, FileText, Network, RefreshCw, TrendingUp, UserRound } from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'

type AdminReportType = 'operation' | 'graph'

type AdminReport = {
  title?: string
  summary?: string
  highlights?: unknown
  content?: string
  recommendations?: unknown
  model?: string
  source?: string
  generatedAt?: string
}

const overview = ref<Record<string, any>>({})
const supplements = ref<Record<string, any>>({})
const overviewLoading = ref(false)
const supplementsLoading = ref(false)
const overviewError = ref('')
const supplementsError = ref('')
const activityLimit = ref(5)
const reportDialogVisible = ref(false)
const reportLoading = ref(false)
const reportError = ref('')
const reportTitle = ref('平台运营报告')
const reportData = ref<AdminReport | null>(null)
const currentReportType = ref<AdminReportType>('operation')

const metricsByKey = computed<Record<string, Record<string, any>>>(() => {
  const rows = Array.isArray(supplements.value.metrics) ? supplements.value.metrics : []
  return rows.reduce((map: Record<string, Record<string, any>>, metric: Record<string, any>) => {
    if (metric.key) map[metric.key] = metric
    return map
  }, {})
})

const trendBars = computed(() => {
  const series = Array.isArray(supplements.value.trendSeries) ? supplements.value.trendSeries : []
  if (series.length) {
    const rows = series.map((item: Record<string, any>) => ({
      active: Number(item.newUsers ?? item.activeUsers ?? item.userCount ?? 0) || 0,
      deliveries: Number(item.matchCalls ?? item.applications ?? item.resumeDeliveries ?? 0) || 0
    }))
    const max = Math.max(...rows.flatMap((item) => [item.active, item.deliveries]), 0)
    if (max <= 0) return []
    return rows.map((item) => ({
      active: item.active > 0 ? Math.max(12, Math.round((item.active * 100) / max)) : 0,
      deliveries: item.deliveries > 0 ? Math.max(12, Math.round((item.deliveries * 100) / max)) : 0
    }))
  }

  const values = Array.isArray(supplements.value.trendValues) ? supplements.value.trendValues : []
  return values.map((value: unknown) => ({
    active: Number(value) || 0,
    deliveries: 0
  }))
})

const trendAxisLabels = computed(() => {
  const series = Array.isArray(supplements.value.trendSeries) ? supplements.value.trendSeries : []
  if (series.length) {
    return series.map((item: Record<string, any>, index: number) => trendAxisLabel(item.date, index, series.length))
  }

  const values = Array.isArray(supplements.value.trendValues) ? supplements.value.trendValues : []
  return values.map((_: unknown, index: number) => {
    const date = new Date()
    date.setDate(date.getDate() - (values.length - 1 - index))
    return trendAxisLabel(`${date.getFullYear()}-${date.getMonth() + 1}-${date.getDate()}`, index, values.length)
  })
})

const healthRows = computed<Record<string, any>[]>(() => {
  const rows = supplements.value.health || supplements.value.serviceHealth
  return Array.isArray(rows) ? rows : []
})

const aiHealth = computed(() => healthRows.value.find((item) => String(item.name || '').includes('AI')) || healthRows.value[0] || {})
const apiHealth = computed(() => healthRows.value.find((item) => String(item.name || '').includes('API')) || healthRows.value[0] || {})

const allActivities = computed<Record<string, any>[]>(() => {
  const rows = Array.isArray(supplements.value.activities) ? supplements.value.activities : []
  return rows.map((item: Record<string, any>, index: number) => ({
    ...item,
    time: item.time || '',
    type: item.type || 'EVENT',
    typeClass: item.typeClass || typeClass(item.type),
    detail: item.detail || item.title || '',
    tx: item.tx || `ACT-${index + 1}`,
    status: item.status || 'Success',
    statusClass: item.statusClass || statusClass(item.status, item.tone),
    dotClass: item.dotClass || dotClass(item.status, item.tone)
  }))
})

const activities = computed(() => allActivities.value.slice(0, activityLimit.value))
const canLoadMoreActivities = computed(() => activityLimit.value < allActivities.value.length)

const skillRows = computed(() => {
  const rows = Array.isArray(overview.value.hotSkills) ? overview.value.hotSkills : []
  return rows.slice(0, 5)
})

const safeStringList = (value: unknown) => {
  const rows = Array.isArray(value) ? value : []
  return rows.map((item) => String(item || '').trim()).filter(Boolean)
}
const formatReportTime = (value: unknown) => {
  if (!value) return ''
  const date = new Date(String(value))
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString('zh-CN', { hour12: false })
}
const reportHighlights = computed(() => safeStringList(reportData.value?.highlights))
const reportRecommendations = computed(() => safeStringList(reportData.value?.recommendations))
const reportParagraphs = computed(() => {
  const content = String(reportData.value?.content || '').trim()
  return content ? content.split(/\n+/).map((item) => item.trim()).filter(Boolean) : []
})
const reportMetaLabel = computed(() => {
  const source = reportData.value?.source === 'qwen' ? '阿里千问' : reportData.value?.source
  return [source || 'AI 生成', reportData.value?.model].filter(Boolean).join(' · ')
})
const reportGeneratedAt = computed(() => formatReportTime(reportData.value?.generatedAt))

const metricValue = (key: string, fallback: unknown) => metricsByKey.value[key]?.value ?? fallback
const metricTrend = (key: string, fallback: string) => metricsByKey.value[key]?.trend || fallback
const metricCaption = (key: string, fallback: string) => metricsByKey.value[key]?.caption || fallback
const formatNumber = (value: unknown) => Number(value || 0).toLocaleString()
const formatMonthDay = (value: unknown) => {
  const parts = String(value || '').split('-')
  if (parts.length >= 3) return `${Number(parts[1])}/${Number(parts[2])}`
  return String(value || '')
}
const trendAxisLabel = (date: unknown, index: number, total: number) => {
  if (!total) return ''
  return index === 0 || index === total - 1 || index % 5 === 0 ? formatMonthDay(date) : ''
}
const skillName = (index: number, fallback: string) => {
  const value = String(skillRows.value[index]?.name || fallback)
  return value.length > 8 ? `${value.slice(0, 8)}...` : value
}

const typeClass = (type: unknown) => {
  const value = String(type || '').toUpperCase()
  if (value.includes('ERROR') || value.includes('FAIL')) return 'bg-red-50 text-red-600'
  if (value.includes('AUDIT')) return 'bg-indigo-50 text-indigo-600'
  if (value.includes('MATCH')) return 'bg-emerald-50 text-emerald-600'
  if (value.includes('AI')) return 'bg-orange-50 text-orange-700'
  return 'bg-blue-50 text-blue-600'
}

const statusClass = (status: unknown, tone?: unknown) => {
  const value = String(status || tone || '').toLowerCase()
  if (value.includes('warn') || value.includes('warning')) return 'text-amber-500'
  if (value.includes('fail') || value.includes('error') || value.includes('danger')) return 'text-red-600'
  return 'text-emerald-600'
}

const dotClass = (status: unknown, tone?: unknown) => {
  const value = String(status || tone || '').toLowerCase()
  if (value.includes('warn') || value.includes('warning')) return 'bg-amber-500'
  if (value.includes('fail') || value.includes('error') || value.includes('danger')) return 'bg-red-500'
  return 'bg-emerald-500'
}

async function loadOverview() {
  overviewLoading.value = true
  overviewError.value = ''
  try {
    overview.value = await adminApi.overview() as Record<string, any>
  } catch (error) {
    overview.value = {}
    overviewError.value = '请求失败'
  } finally {
    overviewLoading.value = false
  }
}

async function loadSupplements() {
  supplementsLoading.value = true
  supplementsError.value = ''
  try {
    supplements.value = await adminApi.overviewSupplements() as Record<string, any>
    activityLimit.value = 5
  } catch (error) {
    supplements.value = {}
    supplementsError.value = '请求失败'
  } finally {
    supplementsLoading.value = false
  }
}

function loadMoreActivities() {
  activityLimit.value = Math.min(activityLimit.value + 5, allActivities.value.length)
}

async function openReportDialog(type: AdminReportType) {
  currentReportType.value = type
  reportTitle.value = type === 'graph' ? '能力图谱实体报告' : '平台运营报告'
  reportDialogVisible.value = true
  reportLoading.value = true
  reportError.value = ''
  reportData.value = null
  try {
    const data = type === 'graph' ? await adminApi.graphReport() : await adminApi.operationReport()
    reportData.value = data as AdminReport
    reportTitle.value = String(reportData.value.title || reportTitle.value)
  } catch (error) {
    reportError.value = '请求失败'
  } finally {
    reportLoading.value = false
  }
}

function regenerateReport() {
  openReportDialog(currentReportType.value)
}

onMounted(async () => {
  await Promise.allSettled([loadOverview(), loadSupplements()])
})
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto flex w-full max-w-[1440px] flex-1 flex-col space-y-8 p-8">
      <div class="flex items-center justify-between">
        <div>
          <h2 class="font-headline text-3xl font-extrabold leading-tight tracking-tight text-slate-950">平台全景工作台</h2>
          <p class="mt-1.5 text-[13px] font-medium text-slate-600">实时监控系统运行效率与核心业务指标</p>
        </div>
        <button class="flex items-center gap-2.5 rounded-lg bg-primary px-5 py-2.5 text-sm font-bold text-white shadow-md shadow-blue-900/10 transition hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-60" :disabled="reportLoading" @click="openReportDialog('operation')">
          <BarChart3 class="h-[18px] w-[18px]" />
          生成平台运营报告
        </button>
      </div>

      <div class="grid grid-cols-1 gap-5 md:grid-cols-2 lg:grid-cols-4">
        <div class="group flex min-h-[140px] flex-col justify-between rounded-xl border border-gray-100 bg-white p-6 shadow-sm">
          <div class="flex items-start justify-between">
            <div><p class="mb-1 text-[11px] font-bold uppercase tracking-wider text-slate-600">累计注册用户</p><h3 class="font-headline text-2xl font-extrabold" :class="overviewError ? 'text-red-600 text-base' : 'text-slate-950'">{{ overviewLoading ? '加载中' : overviewError ? '请求失败' : formatNumber(metricValue('registeredUsers', overview.userCount)) }}</h3></div>
            <div class="flex h-10 w-10 items-center justify-center rounded-lg bg-primary/5 text-primary"><UserRound class="h-5 w-5" /></div>
          </div>
          <div class="flex items-center justify-between pt-4"><span class="flex items-center rounded-full bg-emerald-50 px-2 py-0.5 text-[11px] font-bold text-emerald-600"><TrendingUp class="mr-1 h-3 w-3" />{{ overviewError ? '-' : metricTrend('registeredUsers', '+0') }}</span><p class="text-[10px] text-slate-500">{{ overviewError || metricCaption('registeredUsers', '近 7 天新增') }}</p></div>
        </div>
        <div class="group flex min-h-[140px] flex-col justify-between rounded-xl border border-gray-100 bg-white p-6 shadow-sm">
          <div class="flex items-start justify-between"><div><p class="mb-1 text-[11px] font-bold uppercase tracking-wider text-slate-600">入驻企业总数</p><h3 class="font-headline text-2xl font-extrabold" :class="overviewError ? 'text-red-600 text-base' : 'text-slate-950'">{{ overviewLoading ? '加载中' : overviewError ? '请求失败' : formatNumber(overview.enterpriseUserCount || overview.enterpriseCount) }}</h3></div><div class="flex h-10 w-10 items-center justify-center rounded-lg bg-slate-100 text-slate-600"><Building2 class="h-5 w-5" /></div></div>
          <div class="flex items-center justify-between pt-4"><span class="rounded-full bg-indigo-50 px-2 py-0.5 text-[11px] font-bold text-indigo-600">{{ overviewError ? '-' : formatNumber(overview.enterpriseCount || overview.enterpriseUserCount) }}</span><p class="text-[10px] text-slate-500">{{ overviewError || '企业账号' }}</p></div>
        </div>
        <div class="group flex min-h-[140px] flex-col justify-between rounded-xl border border-gray-100 bg-white p-6 shadow-sm">
          <div class="flex items-start justify-between"><div><p class="mb-1 text-[11px] font-bold uppercase tracking-wider text-slate-600">文档 AI 解析量</p><h3 class="font-headline text-2xl font-extrabold" :class="overviewError || supplementsError ? 'text-red-600 text-base' : 'text-slate-950'">{{ overviewLoading || supplementsLoading ? '加载中' : (overviewError || supplementsError) ? '请求失败' : formatNumber(metricValue('parsedDocuments', overview.parseTaskCount || overview.documentCount)) }}</h3></div><div class="flex h-10 w-10 items-center justify-center rounded-lg bg-orange-50 text-orange-700"><FileText class="h-5 w-5" /></div></div>
          <div class="flex items-center justify-between pt-4"><span class="rounded-full bg-blue-50 px-2 py-0.5 text-[11px] font-bold text-blue-600">{{ supplementsError ? '请求失败' : `成功率 ${supplements.aiSuccessRate ?? 0}%` }}</span><p class="text-[10px] text-slate-500">{{ supplementsError || aiHealth.name || 'AI 解析服务' }}</p></div>
        </div>
        <div class="group flex min-h-[140px] flex-col justify-between rounded-xl border border-gray-100 bg-white p-6 shadow-sm">
          <div class="flex items-start justify-between"><div><p class="mb-1 text-[11px] font-bold uppercase tracking-wider text-slate-600">双向匹配调用次数</p><h3 class="font-headline text-2xl font-extrabold" :class="overviewError || supplementsError ? 'text-red-600 text-base' : 'text-slate-950'">{{ overviewLoading || supplementsLoading ? '加载中' : (overviewError || supplementsError) ? '请求失败' : formatNumber(metricValue('matchCalls', overview.matchCount || overview.applicationCount)) }}</h3></div><div class="flex h-10 w-10 items-center justify-center rounded-lg bg-emerald-50 text-emerald-600"><Network class="h-5 w-5" /></div></div>
          <div><div class="mt-4 h-1.5 w-full overflow-hidden rounded-full bg-gray-100"><div class="h-full bg-emerald-500" :class="supplementsError ? 'w-0' : 'w-[99%]'" /></div><span class="mt-1 block text-[10px] font-bold" :class="supplementsError ? 'text-red-600' : 'text-emerald-600'">{{ supplementsError || `${apiHealth.name || '核心业务 API'}：${apiHealth.status || '可用'}` }}</span></div>
        </div>
      </div>

      <div class="grid grid-cols-1 gap-8 lg:grid-cols-3">
        <div class="flex flex-col rounded-xl border border-gray-100 bg-white p-8 shadow-sm lg:col-span-2">
          <div class="mb-8 flex items-center justify-between"><h4 class="font-headline text-lg font-extrabold text-slate-950">近 30 天活跃与投递趋势</h4><div class="flex gap-5"><span class="flex items-center gap-2 text-[12px] font-semibold text-slate-600"><span class="h-2.5 w-2.5 rounded-full bg-primary" />活跃用户</span><span class="flex items-center gap-2 text-[12px] font-semibold text-slate-600"><span class="h-2.5 w-2.5 rounded-full bg-indigo-500" />简历投递</span></div></div>
          <div class="relative min-h-[300px] flex-1 overflow-hidden rounded-xl border border-dashed border-gray-200 bg-slate-50/50 p-6">
            <div v-if="trendBars.length && !supplementsError" class="absolute bottom-12 left-10 right-10 h-px bg-slate-200/80" />
            <div v-if="trendBars.length && !supplementsError" class="absolute bottom-14 left-10 right-10 flex h-[72%] items-end gap-1">
              <div v-for="(bar, index) in trendBars" :key="index" class="flex h-full min-w-[6px] flex-1 items-end justify-center gap-0.5">
                <div class="h-full flex-1 rounded-t-md bg-primary/45 transition hover:bg-primary/70" :style="{ height: `${bar.active}%` }" />
                <div class="h-full flex-1 rounded-t-md bg-indigo-500/45 transition hover:bg-indigo-500/70" :style="{ height: `${bar.deliveries}%` }" />
              </div>
            </div>
            <div v-if="trendAxisLabels.length && !supplementsError" class="absolute bottom-4 left-10 right-10 flex gap-1 text-[10px] font-semibold text-slate-400">
              <span v-for="(label, index) in trendAxisLabels" :key="index" class="min-w-[6px] flex-1 text-center leading-none">{{ label }}</span>
            </div>
            <div v-if="supplementsLoading" class="absolute inset-0 flex items-center justify-center"><div class="flex items-center rounded-full border border-gray-100 bg-white/80 px-5 py-2.5 text-xs font-bold text-primary shadow-lg backdrop-blur-sm"><RefreshCw class="mr-2 h-3.5 w-3.5 animate-spin" />加载趋势数据...</div></div>
            <div v-else-if="supplementsError" class="absolute inset-0 flex items-center justify-center text-sm font-bold text-red-600">请求失败</div>
            <div v-else-if="!trendBars.length" class="absolute inset-0 flex items-center justify-center text-sm font-bold text-slate-500">暂无趋势数据</div>
          </div>
        </div>

        <div class="flex flex-col rounded-xl border border-gray-100 bg-white p-8 shadow-sm">
          <h4 class="mb-6 font-headline text-lg font-extrabold text-slate-950">热门技能与服务健康</h4>
          <div class="relative mb-6 flex min-h-[320px] flex-1 items-center justify-center overflow-hidden rounded-xl border border-gray-50 bg-slate-50/50">
            <div v-if="overviewLoading" class="text-sm font-bold text-primary">加载技能数据...</div>
            <div v-else-if="overviewError" class="text-sm font-bold text-red-600">请求失败</div>
            <div v-else-if="!skillRows.length" class="text-sm font-bold text-slate-500">暂无技能数据</div>
            <template v-else>
              <svg class="pointer-events-none absolute inset-0 z-10 h-full w-full" viewBox="0 0 100 100" preserveAspectRatio="none">
                <line x1="50" y1="45" x2="76" y2="20" stroke="#e2e8f0" stroke-width="1.2" stroke-linecap="round" />
                <line x1="50" y1="45" x2="82" y2="58" stroke="#e2e8f0" stroke-width="1.2" stroke-linecap="round" />
                <line x1="50" y1="45" x2="50" y2="72" stroke="#e2e8f0" stroke-width="1.2" stroke-linecap="round" />
                <line x1="50" y1="45" x2="24" y2="60" stroke="#e2e8f0" stroke-width="1.2" stroke-linecap="round" />
                <line x1="50" y1="45" x2="24" y2="22" stroke="#e2e8f0" stroke-width="1.2" stroke-linecap="round" />
              </svg>
              <div class="absolute left-1/2 top-[45%] z-20 flex h-16 w-16 -translate-x-1/2 -translate-y-1/2 items-center justify-center rounded-full bg-primary px-2 text-center text-xs font-bold text-white shadow-lg shadow-blue-900/30">{{ skillName(0, '技能热点') }}</div>
              <div class="absolute left-[76%] top-[20%] z-20 flex h-12 w-12 -translate-x-1/2 -translate-y-1/2 items-center justify-center rounded-full bg-emerald-500 px-1 text-center text-[10px] font-bold text-white shadow-md">{{ skillName(1, 'Java') }}</div>
              <div class="absolute left-[82%] top-[58%] z-20 flex h-14 w-14 -translate-x-1/2 -translate-y-1/2 items-center justify-center rounded-full bg-emerald-500 px-1 text-center text-[10px] font-bold text-white shadow-md">{{ skillName(2, 'Spring') }}</div>
              <div class="absolute left-1/2 top-[72%] z-20 flex h-11 w-11 -translate-x-1/2 -translate-y-1/2 items-center justify-center rounded-full bg-emerald-500 px-1 text-center text-[10px] font-bold text-white shadow-md">{{ skillName(3, 'MySQL') }}</div>
              <div class="absolute left-[24%] top-[60%] z-20 flex h-8 w-16 -translate-x-1/2 -translate-y-1/2 items-center justify-center rounded-full bg-indigo-500 px-2 text-center text-[9px] font-bold text-white shadow-md">{{ skillName(4, '项目') }}</div>
              <div class="absolute left-[24%] top-[22%] z-20 flex h-8 w-14 -translate-x-1/2 -translate-y-1/2 items-center justify-center rounded-full bg-slate-500 px-2 text-center text-[9px] font-bold text-white shadow-md">{{ overview.resumeCount || 0 }} 画像</div>
              <div class="absolute bottom-3 left-0 right-0 z-30 flex justify-center gap-3 text-[9px] text-slate-600"><span class="flex items-center gap-1"><span class="h-1.5 w-1.5 rounded-full bg-primary" />人才</span><span class="flex items-center gap-1"><span class="h-1.5 w-1.5 rounded-full bg-emerald-500" />技能</span><span class="flex items-center gap-1"><span class="h-1.5 w-1.5 rounded-full bg-indigo-500" />项目</span></div>
            </template>
          </div>
          <div v-if="overviewError" class="rounded-lg bg-red-50 px-3 py-2 text-sm font-bold text-red-600">请求失败</div>
          <div v-else-if="!skillRows.length" class="rounded-lg bg-slate-50 px-3 py-2 text-sm font-bold text-slate-500">暂无技能数据</div>
          <div v-else class="space-y-4"><div v-for="skill in skillRows.slice(0, 2)" :key="skill.name" class="flex items-center justify-between px-1 text-[12px] font-bold"><span class="flex items-center text-slate-950"><span class="mr-2 h-1.5 w-1.5 rounded-full bg-emerald-500" />{{ skill.name }}</span><span class="rounded bg-gray-100 px-2 py-0.5 text-slate-600">{{ skill.count || 0 }} 次</span></div></div>
          <div class="mt-6 space-y-3 border-t border-gray-100 pt-5">
            <div v-if="supplementsError" class="rounded-lg bg-red-50 px-3 py-2 text-sm font-bold text-red-600">请求失败</div>
            <div v-else-if="!healthRows.length" class="rounded-lg bg-slate-50 px-3 py-2 text-sm font-bold text-slate-500">暂无服务健康数据</div>
            <template v-else>
              <div v-for="item in healthRows.slice(0, 3)" :key="item.name" class="flex items-center justify-between text-[12px] font-bold">
                <span class="text-slate-700">{{ item.name }}</span>
                <span class="rounded bg-gray-100 px-2 py-0.5 text-slate-600">{{ item.status }} · {{ item.value }}</span>
              </div>
            </template>
          </div>
          <div class="mt-auto border-t border-gray-100 pt-6 text-center"><button class="mx-auto flex items-center justify-center text-[13px] font-bold text-primary hover:underline disabled:cursor-not-allowed disabled:opacity-60" :disabled="reportLoading" @click="openReportDialog('graph')">查看完整能力图谱实体报告 →</button></div>
        </div>
      </div>

      <div class="overflow-hidden rounded-xl border border-gray-100 bg-white shadow-sm">
        <div class="flex items-center justify-between border-b border-gray-50 px-8 py-5"><div class="flex items-center gap-3"><RefreshCw class="h-5 w-5 text-primary" /><h4 class="font-headline text-lg font-extrabold text-slate-950">最新系统实时动态</h4></div><button class="flex items-center gap-2 rounded-lg px-3 py-1.5 text-xs font-bold text-primary hover:bg-primary/5 disabled:cursor-not-allowed disabled:opacity-50" :disabled="supplementsLoading" @click="loadSupplements">刷新列表 <RefreshCw class="h-4 w-4" :class="supplementsLoading ? 'animate-spin' : ''" /></button></div>
        <div class="overflow-x-auto"><table class="w-full border-collapse text-left"><thead><tr class="border-b border-gray-100 bg-slate-50/50 text-slate-600"><th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">时间</th><th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">事件类型</th><th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">详细描述</th><th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">事务 ID</th><th class="px-8 py-3.5 text-right text-[11px] font-bold uppercase tracking-wider">状态</th></tr></thead><tbody class="divide-y divide-gray-50"><tr v-if="supplementsLoading"><td colspan="5" class="px-8 py-10 text-center text-sm font-bold text-primary">加载系统动态...</td></tr><tr v-else-if="supplementsError"><td colspan="5" class="px-8 py-10 text-center text-sm font-bold text-red-600">请求失败</td></tr><tr v-else-if="!activities.length"><td colspan="5" class="px-8 py-10 text-center text-sm font-bold text-slate-500">暂无系统动态</td></tr><template v-else><tr v-for="item in activities" :key="item.tx" class="transition-colors hover:bg-slate-50/80"><td class="px-8 py-4 font-mono text-xs text-slate-600">{{ item.time }}</td><td class="px-8 py-4"><span class="rounded px-2 py-0.5 text-[10px] font-extrabold" :class="item.typeClass">{{ item.type }}</span></td><td class="px-8 py-4 text-[13px] font-medium text-slate-950">{{ item.detail }}</td><td class="px-8 py-4 font-mono text-xs text-slate-400">{{ item.tx }}</td><td class="px-8 py-4 text-right"><span class="inline-flex items-center gap-1.5 text-[13px] font-bold" :class="item.statusClass"><span class="h-1.5 w-1.5 rounded-full" :class="item.dotClass" />{{ item.status }}</span></td></tr></template></tbody></table></div>
        <div class="flex justify-center border-t border-gray-50 p-5">
          <button class="inline-flex items-center justify-center rounded-lg bg-gray-50 px-6 py-2 text-xs font-bold text-slate-600 hover:bg-gray-100 disabled:cursor-not-allowed disabled:opacity-50" :disabled="supplementsLoading || Boolean(supplementsError) || !canLoadMoreActivities" @click="loadMoreActivities">
            <span>{{ canLoadMoreActivities ? '加载更多动态' : '已显示全部动态' }}</span>
          </button>
        </div>
      </div>
    </div>

    <FooterInfoLinks :links="[
      { label: '隐私政策', type: 'privacy' },
      { label: '帮助文档', type: 'help' },
      { label: '服务条款', type: 'terms' }
    ]" />

    <ElDialog
      v-model="reportDialogVisible"
      :title="reportTitle"
      width="min(760px, calc(100vw - 32px))"
      align-center
      :close-on-click-modal="!reportLoading"
      :close-on-press-escape="!reportLoading"
    >
      <div class="max-h-[70vh] overflow-y-auto pr-1">
        <div v-if="reportLoading" class="flex min-h-[300px] flex-col items-center justify-center rounded-xl border border-blue-100 bg-blue-50/60 px-6 py-10 text-center">
          <div class="mb-5 flex h-14 w-14 items-center justify-center rounded-full bg-white text-primary shadow-sm"><RefreshCw class="h-6 w-6 animate-spin" /></div>
          <h3 class="text-base font-extrabold text-slate-950">正在生成报告</h3>
          <p class="mt-2 max-w-md text-sm font-medium leading-6 text-slate-600">已提交实时看板数据，正在调用阿里千问整理分析。</p>
        </div>

        <div v-else-if="reportError" class="rounded-xl border border-red-100 bg-red-50 px-6 py-8 text-center">
          <div class="mx-auto mb-4 flex h-12 w-12 items-center justify-center rounded-full bg-white text-red-600 shadow-sm"><FileText class="h-5 w-5" /></div>
          <h3 class="text-base font-extrabold text-red-700">请求失败</h3>
          <p class="mt-2 text-sm font-medium leading-6 text-red-600">报告服务暂时没有返回结果，请稍后重试。</p>
        </div>

        <div v-else-if="reportData" class="space-y-5">
          <div class="rounded-xl border border-blue-100 bg-gradient-to-r from-blue-50 to-slate-50 p-5">
            <div class="flex items-start gap-4">
              <div class="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-primary text-white shadow-sm">
                <BarChart3 v-if="currentReportType === 'operation'" class="h-5 w-5" />
                <Network v-else class="h-5 w-5" />
              </div>
              <div class="min-w-0 flex-1">
                <p class="text-[11px] font-extrabold uppercase tracking-wider text-primary">{{ reportMetaLabel }}</p>
                <h3 class="mt-1 text-lg font-extrabold leading-7 text-slate-950">{{ reportData.title || reportTitle }}</h3>
                <p v-if="reportGeneratedAt" class="mt-1 text-xs font-semibold text-slate-500">生成时间：{{ reportGeneratedAt }}</p>
                <p class="mt-4 text-sm font-medium leading-7 text-slate-700">{{ reportData.summary || '报告已生成，请查看正文。' }}</p>
              </div>
            </div>
          </div>

          <div v-if="reportHighlights.length" class="grid gap-3 md:grid-cols-3">
            <div v-for="item in reportHighlights" :key="item" class="rounded-lg border border-gray-100 bg-white p-4 shadow-sm">
              <p class="text-[11px] font-extrabold text-primary">关键发现</p>
              <p class="mt-2 text-sm font-bold leading-6 text-slate-800">{{ item }}</p>
            </div>
          </div>

          <div class="rounded-xl border border-gray-100 bg-white p-5 shadow-sm">
            <div class="mb-4 flex items-center gap-2">
              <FileText class="h-4 w-4 text-primary" />
              <h4 class="text-sm font-extrabold text-slate-950">报告正文</h4>
            </div>
            <div v-if="reportParagraphs.length" class="space-y-3 text-sm font-medium leading-7 text-slate-700">
              <p v-for="paragraph in reportParagraphs" :key="paragraph">{{ paragraph }}</p>
            </div>
            <p v-else class="text-sm font-medium text-slate-500">暂无报告正文。</p>
          </div>

          <div v-if="reportRecommendations.length" class="rounded-xl border border-emerald-100 bg-emerald-50/70 p-5">
            <h4 class="text-sm font-extrabold text-emerald-800">后续建议</h4>
            <div class="mt-3 space-y-2">
              <div v-for="item in reportRecommendations" :key="item" class="flex gap-2 text-sm font-medium leading-6 text-emerald-900">
                <span class="mt-2 h-1.5 w-1.5 shrink-0 rounded-full bg-emerald-500" />
                <span>{{ item }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>
      <template #footer>
        <div class="flex justify-end gap-3">
          <button class="rounded-lg bg-gray-100 px-5 py-2 text-sm font-bold text-slate-700 hover:bg-gray-200 disabled:cursor-not-allowed disabled:opacity-60" :disabled="reportLoading" @click="reportDialogVisible = false">关闭</button>
          <button v-if="!reportLoading" class="rounded-lg bg-primary px-5 py-2 text-sm font-bold text-white hover:bg-primary/90" @click="regenerateReport">重新生成</button>
        </div>
      </template>
    </ElDialog>
  </div>
</template>

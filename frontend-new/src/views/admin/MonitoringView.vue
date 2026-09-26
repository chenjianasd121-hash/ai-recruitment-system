<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { Database, Info, MemoryStick, RefreshCw, Server, ShieldAlert, Timer } from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'

const AUTO_REFRESH_MS = 2000

const overview = ref<Record<string, any>>({ indicators: [], alerts: [], trendSeries: [] })
const services = ref<Record<string, any>[]>([])
const loading = ref(false)
const error = ref('')
let refreshTimer: ReturnType<typeof window.setInterval> | undefined

const toneClass = (tone: string) => {
  if (tone === 'red') return 'bg-red-50 text-red-500 border-red-100'
  if (tone === 'amber') return 'bg-amber-50 text-amber-600 border-amber-100'
  if (tone === 'green') return 'bg-green-50 text-emerald-600 border-green-100'
  if (tone === 'blue') return 'bg-blue-50 text-primary border-blue-100'
  return 'bg-gray-50 text-slate-600 border-gray-100'
}

const serviceDotClass = (tone: string) => {
  if (tone === 'red') return 'bg-red-500'
  if (tone === 'amber') return 'bg-amber-500'
  return 'bg-emerald-500'
}

const serviceStatusClass = (tone: string) => {
  if (tone === 'red') return 'text-red-600'
  if (tone === 'amber') return 'text-amber-600'
  return 'text-emerald-600'
}

const indicatorIcon = [Timer, MemoryStick, Database, Server]
const yAxisTicks = [100, 75, 50, 25, 0]

const trendRows = computed(() => {
  const rows = Array.isArray(overview.value.trendSeries) ? overview.value.trendSeries : []
  if (rows.length === 1) return [rows[0], rows[0]]
  return rows
})

const trendLabels = computed(() => {
  if (!trendRows.value.length) return ['当前']
  return trendRows.value.map((item: Record<string, any>) => item.time || '当前')
})

const alertCount = computed(() => Number(overview.value.unreadAlertCount ?? overview.value.alerts?.length ?? 0))

const pathFor = (key: 'cpu' | 'memory') => {
  const rows = trendRows.value
  if (!rows.length) return ''
  const width = 800
  const xStep = rows.length > 1 ? width / (rows.length - 1) : width
  return rows.map((item: Record<string, any>, index: number) => {
    const value = Math.max(0, Math.min(100, Number(item[key] || 0)))
    const x = Math.round(index * xStep)
    const y = Math.round(296 - value * 2.92)
    return `${index === 0 ? 'M' : 'L'}${x},${y}`
  }).join(' ')
}

async function loadMonitoring() {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    const [overviewData, servicePage] = await Promise.all([adminApi.monitoringOverview(), adminApi.monitoringServices()])
    overview.value = overviewData as Record<string, any>
    services.value = servicePage.records as Record<string, any>[]
  } catch {
    error.value = '监控数据请求失败'
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  loadMonitoring()
  refreshTimer = window.setInterval(loadMonitoring, AUTO_REFRESH_MS)
})

onBeforeUnmount(() => {
  if (refreshTimer) {
    window.clearInterval(refreshTimer)
  }
})
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto w-full max-w-[1440px] flex-1 p-8">
      <div v-if="error" class="mb-6 rounded-lg border border-red-100 bg-red-50 px-4 py-3 text-sm font-semibold text-red-600">{{ error }}</div>
      <div v-if="loading && !overview.indicators?.length" class="mb-6 rounded-lg border border-gray-100 bg-white px-4 py-3 text-sm font-semibold text-slate-500 shadow-sm">监控数据加载中...</div>

      <div class="mb-8 grid grid-cols-1 gap-6 md:grid-cols-2 lg:grid-cols-4">
        <div v-for="(item, index) in overview.indicators" :key="item.title" class="flex items-center rounded-xl border border-gray-100 bg-white p-6 shadow-sm">
          <div class="mr-4 grid h-12 w-12 place-items-center rounded-full" :class="toneClass(item.tone)"><component :is="indicatorIcon[index] || Server" class="h-5 w-5" /></div>
          <div><p class="mb-0.5 text-xs font-semibold text-slate-500">{{ item.title }}</p><p class="font-headline text-xl font-extrabold text-slate-950">{{ item.value }} <span v-if="item.status" class="ml-2 text-xs font-normal" :class="item.tone === 'amber' ? 'text-amber-600' : item.tone === 'green' ? 'text-emerald-600' : 'text-slate-500'">{{ item.status }}</span></p></div>
        </div>
      </div>

      <div class="grid grid-cols-12 gap-6">
        <div class="col-span-12 space-y-6 lg:col-span-8">
          <div class="flex h-[400px] flex-col overflow-hidden rounded-xl border border-gray-100 bg-white shadow-sm">
            <div class="flex items-center justify-between border-b border-gray-50 px-6 py-4"><h2 class="font-headline text-base font-extrabold text-slate-950">实时系统性能趋势 (CPU & 内存)</h2><div class="flex gap-2"><span class="flex items-center text-[11px] text-slate-500"><span class="mr-1.5 h-2 w-2 rounded-full bg-primary" />CPU</span><span class="flex items-center text-[11px] text-slate-500"><span class="mr-1.5 h-2 w-2 rounded-full bg-indigo-500" />内存</span></div></div>
            <div class="relative flex flex-1 bg-[linear-gradient(to_right,#f1f5f9_1px,transparent_1px),linear-gradient(to_bottom,#f1f5f9_1px,transparent_1px)] bg-[size:40px_40px]">
              <div class="absolute left-5 top-5 bottom-12 flex w-10 flex-col justify-between text-right font-mono text-[10px] font-semibold text-slate-400">
                <span v-for="tick in yAxisTicks" :key="tick">{{ tick }}%</span>
              </div>
              <span class="absolute left-5 top-1 text-[10px] font-bold text-slate-400">使用率</span>
              <div class="absolute left-[72px] right-6 top-6 bottom-12 border-b border-l border-slate-200/80">
                <svg class="absolute inset-0 h-full w-full" preserveAspectRatio="none" viewBox="0 0 800 300">
                  <path v-if="pathFor('cpu')" :d="pathFor('cpu')" fill="none" stroke="#002f8a" stroke-linecap="round" stroke-linejoin="round" stroke-width="2" />
                  <path v-if="pathFor('memory')" :d="pathFor('memory')" fill="none" stroke="#6366F1" stroke-linecap="round" stroke-linejoin="round" stroke-width="2" opacity="0.7" />
                </svg>
                <div v-if="!trendRows.length" class="absolute inset-0 grid place-items-center text-sm font-semibold text-slate-400">暂无采样数据</div>
              </div>
              <div class="absolute bottom-4 left-[72px] right-6 flex justify-between border-t border-gray-100 pt-2 font-mono text-[10px] text-gray-400">
                <span v-for="(label, index) in trendLabels" :key="`${label}-${index}`">{{ label }}</span>
              </div>
            </div>
          </div>

          <div class="overflow-hidden rounded-xl border border-gray-100 bg-white shadow-sm">
            <div class="flex items-center justify-between border-b border-gray-50 px-6 py-4"><h2 class="font-headline text-base font-extrabold text-slate-950">正在运行的服务清单</h2><button type="button" class="flex items-center text-[11px] font-bold text-primary hover:underline disabled:cursor-not-allowed disabled:opacity-50" :disabled="loading" @click="loadMonitoring"><RefreshCw class="mr-1 h-3 w-3" :class="loading ? 'animate-spin' : ''" />{{ loading ? '刷新中' : '刷新状态' }}</button></div>
            <table class="w-full text-left"><thead class="border-b border-gray-100 bg-gray-50 text-[11px] font-bold text-slate-500"><tr><th class="px-6 py-3">服务名称</th><th class="px-6 py-3">状态</th><th class="px-6 py-3">PID</th><th class="px-6 py-3">资源占用 / 响应</th><th class="px-6 py-3">说明</th></tr></thead><tbody class="divide-y divide-gray-50 text-sm"><tr v-for="service in services" :key="service.name"><td class="flex items-center px-6 py-4"><span class="mr-3 h-2 w-2 rounded-full" :class="serviceDotClass(service.tone)" /><span class="font-semibold">{{ service.name }}</span></td><td class="px-6 py-4 text-xs font-semibold" :class="serviceStatusClass(service.tone)">{{ service.status }}</td><td class="px-6 py-4 font-mono text-xs">{{ service.pid }}</td><td class="px-6 py-4 text-xs">{{ service.resource }}</td><td class="px-6 py-4 text-xs text-slate-500"><span class="inline-flex items-center gap-1"><Info class="h-4 w-4 text-slate-400" />{{ service.detail }}</span></td></tr><tr v-if="!services.length && !loading"><td colspan="5" class="px-6 py-8 text-center text-sm font-semibold text-slate-400">暂无服务状态</td></tr></tbody></table>
          </div>
        </div>

        <div class="col-span-12 flex flex-col lg:col-span-4">
          <div class="flex h-full flex-col overflow-hidden rounded-xl border border-gray-100 bg-white shadow-sm">
            <div class="flex items-center justify-between border-b border-gray-50 px-6 py-4"><h2 class="font-headline text-base font-extrabold text-slate-950">系统健康告警</h2><span class="rounded-full px-2 py-0.5 text-[10px] font-bold" :class="alertCount ? 'bg-red-100 text-red-600' : 'bg-emerald-50 text-emerald-600'">{{ alertCount ? `${alertCount} 条未读` : '暂无告警' }}</span></div>
            <div class="flex-1 space-y-4 overflow-y-auto p-6">
              <div v-for="alert in overview.alerts" :key="alert.title" class="rounded-lg border p-4 transition hover:shadow-md" :class="toneClass(alert.tone)">
                <div class="mb-2 flex items-start justify-between"><span class="text-[10px] font-bold uppercase">{{ alert.level }}</span><span class="text-[10px] opacity-70">{{ alert.time }}</span></div>
                <p class="mb-1 text-sm font-semibold">{{ alert.title }}</p>
                <p class="text-[12px] leading-relaxed opacity-80">{{ alert.detail }}</p>
              </div>
              <div v-if="!overview.alerts?.length" class="flex min-h-[220px] items-center justify-center rounded-lg border border-emerald-100 bg-emerald-50 text-sm font-semibold text-emerald-600">
                当前基础健康检查正常
              </div>
            </div>
            <div class="border-t border-gray-100 bg-gray-50 p-4"><button type="button" class="w-full rounded-lg border border-gray-200 bg-white py-2 text-sm font-semibold text-slate-500 transition hover:bg-gray-100" @click="loadMonitoring">重新检查</button></div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

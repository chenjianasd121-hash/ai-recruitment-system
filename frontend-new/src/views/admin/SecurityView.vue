<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { Laptop, Search, ShieldCheck, TrendingUp, TriangleAlert } from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'

type SecurityRow = Record<string, any>
type SecuritySummary = { metrics?: SecurityRow[] } & Record<string, any>

const summary = ref<SecuritySummary>({ metrics: [] })
const logs = ref<SecurityRow[]>([])
const filters = reactive({
  actionType: '',
  dateRange: '7D',
  keyword: ''
})
const pagination = reactive({
  total: 0,
  pageNum: 1,
  pageSize: 10,
  pages: 1
})
const pageInput = ref('1')
const summaryError = ref(false)
const listError = ref(false)
const listLoading = ref(false)
const pageSizeOptions = [5, 10, 20, 50, 100]

const totalPages = computed(() => Math.max(1, pagination.pages || Math.ceil(pagination.total / pagination.pageSize) || 1))
const startItem = computed(() => (pagination.total === 0 ? 0 : (pagination.pageNum - 1) * pagination.pageSize + 1))
const endItem = computed(() => Math.min(pagination.pageNum * pagination.pageSize, pagination.total))

const metricClass = (tone: string) => {
  if (tone === 'red') return 'text-red-500 bg-red-50'
  if (tone === 'green') return 'text-emerald-600 bg-emerald-50'
  if (tone === 'amber') return 'text-amber-600 bg-amber-50'
  return 'text-primary bg-blue-50'
}

const actionClass = (action: string) => {
  if (action.includes('失败') || action.includes('暴力')) return 'bg-red-50 text-red-600'
  if (action.includes('导出')) return 'bg-amber-50 text-amber-600'
  if (action.includes('权限')) return 'bg-purple-50 text-purple-700'
  if (action.includes('访问') || action.includes('登录')) return 'bg-blue-50 text-blue-700'
  return 'bg-gray-100 text-slate-600'
}

const isBlocked = (log: SecurityRow) => log.level === 'blocked' || log.status === 'FAILED' || log.status === 'BLOCKED'

const statusLabel = (log: SecurityRow) => {
  if (log.statusText) return log.statusText
  return isBlocked(log) ? 'Failed' : 'Success'
}

const loadSummary = async () => {
  summaryError.value = false
  try {
    summary.value = (await adminApi.securitySummary()) as SecuritySummary
  } catch {
    summary.value = { metrics: [] }
    summaryError.value = true
  }
}

const loadLogs = async () => {
  listLoading.value = true
  listError.value = false
  try {
    const page = (await adminApi.securityLogs({
      keyword: filters.keyword.trim(),
      actionType: filters.actionType,
      dateRange: filters.dateRange,
      pageNum: pagination.pageNum,
      pageSize: pagination.pageSize
    })) as Record<string, any>
    logs.value = (page.records || []) as SecurityRow[]
    pagination.total = Number(page.total || 0)
    pagination.pageNum = Number(page.pageNum || pagination.pageNum)
    pagination.pageSize = Number(page.pageSize || pagination.pageSize)
    pagination.pages = Number(page.pages || 1)
    pageInput.value = String(pagination.pageNum)
  } catch {
    logs.value = []
    pagination.total = 0
    pagination.pages = 1
    listError.value = true
  } finally {
    listLoading.value = false
  }
}

const applySearch = () => {
  pagination.pageNum = 1
  pageInput.value = '1'
  loadLogs()
}

const changeFilter = async () => {
  await nextTick()
  applySearch()
}

const resetSearch = () => {
  filters.actionType = ''
  filters.dateRange = '7D'
  filters.keyword = ''
  applySearch()
}

const changePageSize = () => {
  pagination.pageNum = 1
  pageInput.value = '1'
  loadLogs()
}

const jumpToPage = () => {
  const next = Number(pageInput.value)
  if (!Number.isFinite(next) || next < 1) {
    pageInput.value = String(pagination.pageNum)
    return
  }
  pagination.pageNum = Math.min(Math.floor(next), totalPages.value)
  pageInput.value = String(pagination.pageNum)
  loadLogs()
}

const goPrevPage = () => {
  if (pagination.pageNum <= 1) return
  pagination.pageNum -= 1
  pageInput.value = String(pagination.pageNum)
  loadLogs()
}

const goNextPage = () => {
  if (pagination.pageNum >= totalPages.value) return
  pagination.pageNum += 1
  pageInput.value = String(pagination.pageNum)
  loadLogs()
}

onMounted(async () => {
  await Promise.all([loadSummary(), loadLogs()])
})
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto w-full max-w-[1440px] flex-1 p-8">
      <div class="mb-6 grid grid-cols-1 gap-6 md:grid-cols-2 xl:grid-cols-4">
        <div v-if="summaryError" class="col-span-full rounded-lg border border-red-100 bg-white px-6 py-8 text-center text-sm font-semibold text-red-500 shadow-sm">请求失败</div>
        <div v-else-if="!summary.metrics?.length" class="col-span-full rounded-lg border border-gray-100 bg-white px-6 py-8 text-center text-sm font-semibold text-slate-400 shadow-sm">暂无安全指标</div>
        <template v-else>
          <div v-for="metric in summary.metrics" :key="metric.title" class="flex flex-col rounded-lg border border-gray-100 bg-white p-6 shadow-sm">
            <div class="mb-4 flex items-center justify-between">
              <span class="text-xs font-bold text-slate-500">{{ metric.title }}</span>
              <div class="grid h-8 w-8 place-items-center rounded-lg" :class="metricClass(metric.tone)">
                <TriangleAlert v-if="metric.tone === 'red'" class="h-4 w-4" />
                <ShieldCheck v-else class="h-4 w-4" />
              </div>
            </div>
            <div class="flex items-baseline gap-2">
              <span class="font-headline text-2xl font-extrabold text-slate-950" :class="metric.tone === 'green' ? 'text-emerald-600' : ''">{{ metric.value }}</span>
              <span v-if="metric.trend" class="flex items-center text-[10px] font-bold" :class="metric.tone === 'red' ? 'text-red-500' : metric.tone === 'green' ? 'text-emerald-600' : 'text-emerald-600'">
                <TrendingUp v-if="metric.tone !== 'red'" class="mr-0.5 h-3 w-3" />{{ metric.trend }}
              </span>
            </div>
            <div class="mt-2 text-[10px] font-medium text-slate-500">{{ metric.caption }}</div>
          </div>
        </template>
      </div>

      <div class="mb-6 flex flex-wrap items-center gap-4 rounded-lg border border-gray-100 bg-white p-4 shadow-sm">
        <div class="flex min-w-[200px] flex-1 items-center gap-3">
          <label class="whitespace-nowrap text-xs font-bold text-slate-500">日志类型</label>
          <select v-model="filters.actionType" class="w-full rounded-lg border border-gray-200 text-sm focus:border-primary focus:ring-primary/20" @change="changeFilter">
            <option value="">全部类型</option>
            <option value="AUTH">系统登录</option>
            <option value="DATA">数据修改</option>
            <option value="PERMISSION">权限变更</option>
            <option value="FILE">文件下载</option>
            <option value="SENSITIVE">敏感操作</option>
          </select>
        </div>
        <div class="flex min-w-[200px] flex-1 items-center gap-3">
          <label class="whitespace-nowrap text-xs font-bold text-slate-500">日期范围</label>
          <select v-model="filters.dateRange" class="w-full rounded-lg border border-gray-200 text-sm focus:border-primary focus:ring-primary/20" @change="changeFilter">
            <option value="7D">最近7天</option>
            <option value="TODAY">今天</option>
            <option value="30D">最近30天</option>
          </select>
        </div>
        <div class="flex min-w-[280px] flex-[1.5] items-center gap-3">
          <label class="whitespace-nowrap text-xs font-bold text-slate-500">操作员查询</label>
          <div class="relative w-full">
            <Search class="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-gray-400" />
            <input v-model.trim="filters.keyword" class="w-full rounded-lg border border-gray-200 bg-gray-50 py-2 pl-9 pr-4 text-sm placeholder-gray-400 focus:ring-1 focus:ring-primary/20" placeholder="输入操作员姓名、ID、IP 或行为..." @keyup.enter="applySearch" />
          </div>
        </div>
        <button class="flex items-center rounded-lg bg-primary px-6 py-2 text-sm font-semibold text-white transition hover:opacity-90" @click="applySearch"><Search class="mr-2 h-4 w-4" />搜索</button>
        <button class="rounded-lg bg-gray-100 px-6 py-2 text-sm font-semibold text-slate-500 transition hover:bg-gray-200" @click="resetSearch">重置</button>
      </div>

      <div class="flex flex-col overflow-hidden rounded-lg border border-gray-100 bg-white shadow-sm">
        <div class="flex items-center border-b border-gray-100 px-6 py-4">
          <div class="flex items-center gap-2">
            <h2 class="font-headline text-lg font-extrabold text-slate-950">系统审计日志流</h2>
            <span class="rounded-full bg-primary/5 px-2 py-0.5 text-[10px] font-bold uppercase text-primary">Real-time Insight</span>
          </div>
        </div>
        <div class="overflow-x-auto">
          <table class="w-full text-left">
            <thead class="bg-gray-50 text-slate-500">
              <tr>
                <th class="px-6 py-3.5 text-xs font-bold uppercase tracking-wider">时间</th>
                <th class="px-6 py-3.5 text-xs font-bold uppercase tracking-wider">操作员</th>
                <th class="px-6 py-3.5 text-xs font-bold uppercase tracking-wider">行为类型</th>
                <th class="px-6 py-3.5 text-xs font-bold uppercase tracking-wider">IP 地址</th>
                <th class="px-6 py-3.5 text-xs font-bold uppercase tracking-wider">客户端环境</th>
                <th class="px-6 py-3.5 text-center text-xs font-bold uppercase tracking-wider">状态</th>
              </tr>
            </thead>
            <tbody v-if="!listError && logs.length" class="divide-y divide-gray-50">
              <tr v-for="log in logs" :key="log.id" class="transition hover:bg-gray-50">
                <td class="whitespace-nowrap px-6 py-4 text-sm font-medium text-slate-950">{{ log.time }}</td>
                <td class="flex items-center gap-2 whitespace-nowrap px-6 py-4">
                  <div class="grid h-6 w-6 place-items-center rounded-full bg-primary/10 text-[10px] font-bold text-primary">{{ log.initials }}</div>
                  <span class="text-sm">{{ log.actor }}</span>
                </td>
                <td class="whitespace-nowrap px-6 py-4"><span class="rounded px-2.5 py-1 text-[11px] font-bold" :class="actionClass(log.action)">{{ log.action }}</span></td>
                <td class="whitespace-nowrap px-6 py-4 font-mono text-sm" :class="isBlocked(log) ? 'font-bold text-red-500' : 'text-slate-500'">{{ log.ip }}</td>
                <td class="whitespace-nowrap px-6 py-4 text-sm text-slate-500"><span class="inline-flex items-center"><Laptop class="mr-1.5 h-4 w-4" />{{ log.client }}</span></td>
                <td class="whitespace-nowrap px-6 py-4 text-center">
                  <span class="inline-flex items-center justify-center text-xs font-bold" :class="isBlocked(log) ? 'text-red-500' : 'text-emerald-600'">
                    <span class="mr-2 h-1.5 w-1.5 rounded-full" :class="isBlocked(log) ? 'bg-red-500' : 'bg-emerald-500'" />{{ statusLabel(log) }}
                  </span>
                </td>
              </tr>
            </tbody>
            <tbody v-else>
              <tr>
                <td colspan="6" class="px-6 py-12 text-center text-sm font-semibold" :class="listError ? 'text-red-500' : 'text-slate-400'">
                  {{ listError ? '请求失败' : listLoading ? '加载中...' : '暂无安全日志' }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="flex flex-wrap items-center justify-between gap-4 border-t border-gray-100 px-6 py-4 text-sm text-slate-500">
          <span>显示 {{ startItem }} 到 {{ endItem }} 项，共 {{ pagination.total }} 项</span>
          <div class="flex flex-wrap items-center gap-3">
            <label class="text-xs font-bold text-slate-500">每页</label>
            <select v-model.number="pagination.pageSize" class="h-8 rounded-lg border border-gray-200 text-sm focus:border-primary focus:ring-primary/20" @change="changePageSize">
              <option v-for="size in pageSizeOptions" :key="size" :value="size">{{ size }}</option>
            </select>
            <span class="text-xs">条</span>
            <button
              class="h-8 rounded-lg border border-gray-200 px-3 text-xs font-bold text-slate-600 transition hover:border-primary hover:text-primary disabled:cursor-not-allowed disabled:border-gray-100 disabled:text-slate-300"
              :disabled="pagination.pageNum <= 1"
              @click="goPrevPage"
            >上一页</button>
            <label class="text-xs font-bold text-slate-500">页码</label>
            <input v-model="pageInput" type="number" min="1" :max="totalPages" class="h-8 w-20 rounded-lg border border-gray-200 px-2 text-center text-sm focus:border-primary focus:ring-primary/20" @keyup.enter="jumpToPage" />
            <span class="text-xs">/ {{ totalPages }}</span>
            <button class="h-8 rounded-lg bg-primary px-4 text-xs font-bold text-white transition hover:opacity-90" @click="jumpToPage">跳转</button>
            <button
              class="h-8 rounded-lg border border-gray-200 px-3 text-xs font-bold text-slate-600 transition hover:border-primary hover:text-primary disabled:cursor-not-allowed disabled:border-gray-100 disabled:text-slate-300"
              :disabled="pagination.pageNum >= totalPages"
              @click="goNextPage"
            >下一页</button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  CheckCircle2,
  ClipboardList,
  FileText,
  Play,
  RotateCcw,
  Timer,
  TrendingDown,
  TrendingUp
} from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'
import { parseStatus } from '@/services/adapters/status.adapter'

const rows = ref<Record<string, any>[]>([])
const total = ref(0)
const pages = ref(1)
const pageNum = ref(1)
const pageJump = ref(1)
const pageSize = ref(10)
const statusFilter = ref('')
const loading = ref(false)
const tableError = ref('')
const summaryError = ref('')
const actionError = ref('')
const actionMessage = ref('')
const retryingTaskId = ref<string | number>('')
const retryProgress = ref(0)
const summary = ref<Record<string, any>>({ taskMetrics: [], pagination: {} })
const detailOpen = ref(false)
const detailLoading = ref(false)
const detailError = ref('')
const selectedTask = ref<Record<string, any> | null>(null)
let retryProgressTimer: ReturnType<typeof window.setInterval> | null = null
let actionMessageTimer: ReturnType<typeof window.setTimeout> | null = null

const statusTabs = [
  { label: '所有任务', value: '' },
  { label: '已失败', value: 'FAILED' },
  { label: '解析中', value: 'PARSING' }
]

const taskMetrics = computed(() => summary.value.taskMetrics || [])
const displayRows = computed(() => rows.value.map((row) => ({
  ...row,
  taskId: row.taskId || row.taskNo || row.id || row.documentId,
  docName: row.docName || row.fileName || row.name || row.title || '未命名文档',
  docType: row.docTypeText || row.docType || row.documentType || '文档',
  duration: row.duration || row.parseDuration || (row.durationMs ? `${Number(row.durationMs / 1000).toFixed(1)}s` : '-'),
  statusSource: row.statusSource || row.parseStatus || row.status
})))
const startIndex = computed(() => total.value === 0 ? 0 : (pageNum.value - 1) * pageSize.value + 1)
const endIndex = computed(() => Math.min(pageNum.value * pageSize.value, total.value))
const totalPages = computed(() => Math.max(1, pages.value))
const visiblePages = computed(() => {
  const pageCount = totalPages.value
  const start = Math.max(1, Math.min(pageNum.value - 1, Math.max(1, pageCount - 2)))
  return Array.from({ length: Math.min(3, pageCount) }, (_, index) => start + index)
})

const statusMeta = (status: string) => {
  const parsed = parseStatus(status)
  if (parsed.variant === 'success') {
    return { label: '已完成', wrap: 'bg-emerald-50 text-emerald-600', dot: 'bg-emerald-500' }
  }
  if (parsed.variant === 'error') {
    return { label: '失败', wrap: 'bg-red-50 text-red-600', dot: 'bg-red-500' }
  }
  if (parsed.variant === 'warning') {
    return { label: '排队中', wrap: 'bg-amber-50 text-amber-600', dot: 'bg-amber-500 animate-pulse' }
  }
  return { label: parsed.label === '处理中' ? '解析中' : parsed.label, wrap: 'bg-blue-50 text-blue-600', dot: 'bg-blue-500 animate-pulse' }
}

const metricIconMap = [ClipboardList, CheckCircle2, Timer]

function isRetrying(row: Record<string, any>) {
  return retryingTaskId.value === (row.taskId || row.taskNo || row.documentId || row.id)
}

function stopRetryProgress() {
  if (retryProgressTimer) {
    window.clearInterval(retryProgressTimer)
    retryProgressTimer = null
  }
}

function startRetryProgress() {
  stopRetryProgress()
  retryProgress.value = 8
  retryProgressTimer = window.setInterval(() => {
    if (retryProgress.value < 65) {
      retryProgress.value += 6
    } else if (retryProgress.value < 88) {
      retryProgress.value += 3
    } else if (retryProgress.value < 96) {
      retryProgress.value += 1
    }
  }, 700)
}

function clearActionNoticeLater() {
  if (actionMessageTimer) window.clearTimeout(actionMessageTimer)
  actionMessageTimer = window.setTimeout(() => {
    actionMessage.value = ''
    actionError.value = ''
    actionMessageTimer = null
  }, 3000)
}

async function loadTasks() {
  loading.value = true
  tableError.value = ''
  summaryError.value = ''
  const [taskResult, summaryResult] = await Promise.allSettled([
    adminApi.aiTasks({ pageNum: pageNum.value, pageSize: pageSize.value, status: statusFilter.value }),
    adminApi.aiTaskSummary()
  ])

  if (taskResult.status === 'fulfilled') {
    const taskPage = taskResult.value
    rows.value = taskPage.records as Record<string, any>[]
    total.value = Number(taskPage.total || taskPage.records?.length || 0)
    pages.value = Number(taskPage.pages || Math.max(1, Math.ceil(total.value / pageSize.value)))
    pageNum.value = Number(taskPage.pageNum || pageNum.value)
    pageSize.value = Number(taskPage.pageSize || pageSize.value)
    pageJump.value = pageNum.value
  } else {
    rows.value = []
    total.value = 0
    pages.value = 1
    pageJump.value = 1
    tableError.value = '请求失败'
  }

  if (summaryResult.status === 'fulfilled') {
    summary.value = summaryResult.value as Record<string, any>
  } else {
    summary.value = { taskMetrics: [] }
    summaryError.value = '请求失败'
  }

  loading.value = false
}

async function selectStatus(value: string) {
  statusFilter.value = value
  pageNum.value = 1
  pageJump.value = 1
  await loadTasks()
}

async function changePage(target: number) {
  if (target < 1 || target > totalPages.value || target === pageNum.value) return
  pageNum.value = target
  pageJump.value = target
  await loadTasks()
}

async function jumpPage() {
  const target = Math.max(1, Math.min(totalPages.value, Number(pageJump.value) || 1))
  pageJump.value = target
  await changePage(target)
}

async function changePageSize(event: Event) {
  pageSize.value = Number((event.target as HTMLSelectElement).value)
  pageNum.value = 1
  pageJump.value = 1
  await loadTasks()
}

async function retryTask(row: Record<string, any>) {
  const taskId = row.taskId || row.taskNo || row.documentId || row.id
  if (!taskId) return
  retryingTaskId.value = taskId
  startRetryProgress()
  if (actionMessageTimer) {
    window.clearTimeout(actionMessageTimer)
    actionMessageTimer = null
  }
  actionMessage.value = ''
  actionError.value = ''
  try {
    await adminApi.retryAiTask(taskId)
    stopRetryProgress()
    retryProgress.value = 100
    actionMessage.value = `任务 ${taskId} 已重新解析`
    clearActionNoticeLater()
    await new Promise((resolve) => window.setTimeout(resolve, 450))
    await loadTasks()
  } catch (e) {
    stopRetryProgress()
    retryProgress.value = 100
    actionError.value = e instanceof Error ? e.message : '重新解析失败'
    clearActionNoticeLater()
  } finally {
    retryingTaskId.value = ''
    retryProgress.value = 0
  }
}

async function openTaskDetail(row: Record<string, any>) {
  const taskId = row.taskId || row.taskNo || row.documentId || row.id
  if (!taskId) return
  detailOpen.value = true
  detailLoading.value = true
  detailError.value = ''
  selectedTask.value = row
  try {
    selectedTask.value = await adminApi.aiTaskDetail(taskId) as Record<string, any>
  } catch (e) {
    detailError.value = e instanceof Error ? e.message : '任务详情加载失败'
  } finally {
    detailLoading.value = false
  }
}

function closeTaskDetail() {
  detailOpen.value = false
  selectedTask.value = null
  detailError.value = ''
}

onMounted(loadTasks)

onBeforeUnmount(() => {
  stopRetryProgress()
  if (actionMessageTimer) window.clearTimeout(actionMessageTimer)
})
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto flex w-full max-w-[1440px] flex-1 flex-col space-y-8 p-8">
      <div class="flex items-center justify-between">
        <div>
          <h2 class="font-headline text-3xl font-extrabold leading-tight tracking-tight text-slate-950">AI 解析任务大盘</h2>
          <p class="mt-1.5 text-[13px] font-medium text-slate-600">实时监控简历与职位文档的异步解析进度与质量指标。</p>
        </div>
        <button
          class="flex items-center gap-2.5 rounded-lg bg-primary px-5 py-2.5 text-sm font-bold text-white shadow-md shadow-blue-900/10 transition hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-60"
          :disabled="loading"
          @click="loadTasks"
        >
          <Play class="h-[18px] w-[18px] fill-current" />
          {{ loading ? '刷新中...' : '刷新任务' }}
        </button>
      </div>

      <div
        v-if="actionError || actionMessage"
        class="rounded-lg border px-4 py-3 text-sm"
        :class="actionError ? 'border-red-100 bg-red-50 text-red-600' : 'border-emerald-100 bg-emerald-50 text-emerald-700'"
      >
        {{ actionError || actionMessage }}
      </div>

      <div class="grid grid-cols-1 gap-5 md:grid-cols-3">
        <div v-if="summaryError" class="col-span-full rounded-xl border border-red-100 bg-white p-8 text-center text-sm font-bold text-red-600 shadow-md shadow-slate-200/40">
          请求失败
        </div>
        <template v-else>
          <div
            v-for="(metric, index) in taskMetrics"
            :key="metric.title"
            class="group relative flex min-h-[140px] flex-col justify-between overflow-hidden rounded-xl border border-gray-100 bg-white p-6 shadow-md shadow-slate-200/40"
          >
            <div class="z-10 flex items-start justify-between">
              <div>
                <p class="mb-1 text-[11px] font-bold uppercase tracking-wider text-slate-600">{{ metric.title }}</p>
                <h3 class="font-headline text-2xl font-extrabold text-slate-950">{{ metric.value }}</h3>
              </div>
              <div
                class="flex h-10 w-10 items-center justify-center rounded-lg transition-all duration-300 group-hover:text-white"
                :class="index === 1 ? 'bg-emerald-50 text-emerald-600 group-hover:bg-emerald-500' : index === 2 ? 'bg-amber-50 text-amber-500 group-hover:bg-amber-500' : 'bg-primary/5 text-primary group-hover:bg-primary'"
              >
                <component :is="metricIconMap[index] || ClipboardList" class="h-5 w-5" />
              </div>
            </div>

            <div v-if="index === 1" class="z-10 mt-4 h-1.5 w-full overflow-hidden rounded-full bg-gray-100">
              <div class="h-full rounded-full bg-emerald-500" :style="{ width: metric.progress || '98.4%' }" />
            </div>
            <div v-else class="z-10 flex items-center justify-between pt-4">
              <span
                class="flex items-center rounded-full px-2 py-0.5 text-[11px] font-bold"
                :class="index === 2 ? 'bg-amber-50 text-amber-600' : 'bg-emerald-50 text-emerald-600'"
              >
                <TrendingDown v-if="index === 2" class="mr-1 h-3 w-3" />
                <TrendingUp v-else class="mr-1 h-3 w-3" />
                {{ metric.trend }}
              </span>
              <p class="text-[10px] text-slate-500">{{ metric.caption }}</p>
            </div>
          </div>
        </template>
      </div>

      <div class="flex flex-col overflow-hidden rounded-xl border border-gray-100 bg-white shadow-md shadow-slate-200/40">
        <div class="flex items-center justify-between border-b border-gray-50 bg-white px-6 py-4">
          <div class="flex gap-2">
            <button
              v-for="tab in statusTabs"
              :key="tab.value || 'all'"
              class="rounded-lg border px-4 py-1.5 text-xs font-bold tracking-wide transition disabled:cursor-not-allowed disabled:opacity-60"
              :class="statusFilter === tab.value ? 'border-primary bg-primary text-white shadow-sm' : 'border-transparent text-slate-600 hover:bg-gray-50'"
              :disabled="loading"
              @click="selectStatus(tab.value)"
            >
              {{ tab.label }}
            </button>
          </div>
        </div>

        <div class="overflow-x-auto">
          <table class="w-full border-collapse text-left">
            <thead>
              <tr class="border-b border-gray-100 bg-slate-50/50 text-slate-600">
                <th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">任务 ID</th>
                <th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">文档名称</th>
                <th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">类型</th>
                <th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">解析状态</th>
                <th class="px-8 py-3.5 text-[11px] font-bold uppercase tracking-wider">耗时</th>
                <th class="px-8 py-3.5 text-right text-[11px] font-bold uppercase tracking-wider">操作</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-gray-50 text-sm [&>tr:nth-child(even)]:bg-slate-50/30">
              <tr v-if="loading">
                <td colspan="6" class="px-8 py-10 text-center text-sm font-medium text-slate-500">正在加载任务数据...</td>
              </tr>
              <tr v-else-if="tableError">
                <td colspan="6" class="px-8 py-10 text-center text-sm font-bold text-red-600">请求失败</td>
              </tr>
              <tr v-else-if="!displayRows.length">
                <td colspan="6" class="px-8 py-10 text-center text-sm font-medium text-slate-500">暂无解析任务</td>
              </tr>
              <template v-else>
                <tr v-for="row in displayRows" :key="row.taskId || row.docName" class="group transition-colors hover:bg-slate-50/80">
                  <td class="px-8 py-4 font-mono text-xs text-slate-600">{{ row.taskId }}</td>
                  <td class="px-8 py-4">
                    <div class="flex items-center gap-3">
                      <FileText class="h-5 w-5" :class="statusMeta(row.statusSource).label === '失败' ? 'text-red-500' : 'text-slate-400'" />
                      <span class="font-medium text-slate-950">{{ row.docName }}</span>
                    </div>
                  </td>
                  <td class="px-8 py-4 text-slate-600">{{ row.docType }}</td>
                  <td class="px-8 py-4">
                    <div class="inline-flex items-center gap-2 rounded-full px-2.5 py-1" :class="statusMeta(row.statusSource).wrap">
                      <div class="h-2 w-2 rounded-full" :class="statusMeta(row.statusSource).dot" />
                      <span class="text-xs font-bold">{{ statusMeta(row.statusSource).label }}</span>
                    </div>
                  </td>
                  <td class="px-8 py-4 font-mono text-xs text-slate-600">{{ row.duration }}</td>
                  <td class="px-8 py-4 text-right">
                    <div class="flex flex-col items-end gap-2">
                      <div class="flex justify-end gap-3">
                        <button class="text-xs font-bold text-slate-600 transition hover:text-primary disabled:cursor-not-allowed disabled:opacity-60" :disabled="Boolean(retryingTaskId)" @click="openTaskDetail(row)">查看详情</button>
                        <button
                          v-if="statusMeta(row.statusSource).label === '失败'"
                          class="inline-flex items-center gap-1 text-xs font-bold text-primary transition hover:underline disabled:cursor-not-allowed disabled:opacity-60"
                          :disabled="Boolean(retryingTaskId)"
                          @click="retryTask(row)"
                        >
                          <RotateCcw class="h-3.5 w-3.5" :class="{ 'animate-spin': isRetrying(row) }" />
                          {{ isRetrying(row) ? '解析中' : '重新解析' }}
                        </button>
                      </div>
                      <div v-if="isRetrying(row)" class="w-44 text-left">
                        <div class="mb-1 flex items-center justify-between text-[11px] font-semibold text-primary">
                          <span>AI 正在解析</span>
                          <span class="font-mono">{{ retryProgress }}%</span>
                        </div>
                        <div class="h-1.5 overflow-hidden rounded-full bg-blue-100">
                          <div class="relative h-full overflow-hidden rounded-full bg-primary transition-all duration-500" :style="{ width: `${retryProgress}%` }">
                            <div class="absolute inset-0 -translate-x-full animate-[resume-shimmer_2s_infinite] bg-gradient-to-r from-transparent via-white/30 to-transparent" />
                          </div>
                        </div>
                      </div>
                    </div>
                  </td>
                </tr>
              </template>
            </tbody>
          </table>
        </div>

        <div class="flex items-center justify-between border-t border-gray-50 bg-white px-6 py-4">
          <div class="flex items-center gap-2 text-sm text-slate-600">
            <span class="whitespace-nowrap">每页显示:</span>
            <select
              :value="pageSize"
              class="cursor-pointer rounded border border-gray-100 bg-white px-2 py-1 text-xs transition-colors focus:border-primary focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
                :disabled="loading"
                @change="changePageSize"
              >
              <option :value="5">5</option>
              <option :value="10">10</option>
              <option :value="20">20</option>
              <option :value="50">50</option>
              <option :value="100">100</option>
            </select>
          </div>
          <span class="text-sm text-slate-600">显示第 {{ startIndex }} 至 {{ endIndex }} 条，共 {{ total }} 条记录</span>
          <div class="flex flex-wrap items-center justify-end gap-2">
            <button
              class="rounded-lg border border-gray-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-600 transition hover:border-primary hover:text-primary disabled:cursor-not-allowed disabled:opacity-50"
              :disabled="pageNum <= 1 || loading"
              @click="changePage(pageNum - 1)"
            >
              上一页
            </button>
            <button
              v-for="page in visiblePages"
              :key="page"
              class="flex h-8 w-8 items-center justify-center rounded text-xs font-bold transition disabled:cursor-not-allowed disabled:opacity-60"
              :class="pageNum === page ? 'bg-primary text-white' : 'text-slate-600 hover:bg-gray-50'"
              :disabled="loading"
              @click="changePage(page)"
            >
              {{ page }}
            </button>
            <button
              class="rounded-lg border border-gray-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-600 transition hover:border-primary hover:text-primary disabled:cursor-not-allowed disabled:opacity-50"
              :disabled="pageNum >= totalPages || loading"
              @click="changePage(pageNum + 1)"
            >
              下一页
            </button>
            <div class="flex items-center gap-1 text-xs text-slate-500">
              <span>跳至</span>
              <input
                v-model.number="pageJump"
                type="number"
                min="1"
                :max="totalPages"
                class="h-8 w-14 rounded-lg border border-gray-200 bg-white px-2 text-center text-xs text-slate-700 focus:border-primary focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
                :disabled="loading"
                @keydown.enter="jumpPage"
              />
              <span>页</span>
              <button
                class="rounded-lg bg-primary px-3 py-1.5 text-xs font-bold text-white transition hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-60"
                :disabled="loading"
                @click="jumpPage"
              >
                确定
              </button>
            </div>
          </div>
        </div>
      </div>

      <div v-if="detailOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/40 px-4" @click.self="closeTaskDetail">
        <div class="w-full max-w-2xl overflow-hidden rounded-xl bg-white shadow-2xl shadow-slate-900/20">
          <div class="flex items-center justify-between border-b border-gray-100 px-6 py-4">
            <div>
              <p class="font-mono text-xs font-semibold text-slate-500">{{ selectedTask?.taskId || selectedTask?.taskNo }}</p>
              <h3 class="mt-1 text-lg font-extrabold text-slate-950">{{ selectedTask?.docName || selectedTask?.fileName || selectedTask?.title || '任务详情' }}</h3>
            </div>
            <button class="rounded-lg px-3 py-1.5 text-sm font-bold text-slate-600 transition hover:bg-slate-50" @click="closeTaskDetail">关闭</button>
          </div>

          <div class="space-y-5 px-6 py-5">
            <p v-if="detailLoading" class="text-sm font-medium text-slate-500">正在加载详情...</p>
            <p v-else-if="detailError" class="rounded-lg bg-red-50 px-3 py-2 text-sm font-medium text-red-600">{{ detailError }}</p>
            <template v-else-if="selectedTask">
              <div class="grid grid-cols-2 gap-4 text-sm md:grid-cols-4">
                <div>
                  <p class="text-xs font-bold text-slate-500">类型</p>
                  <p class="mt-1 font-semibold text-slate-950">{{ selectedTask.docTypeText || selectedTask.docType || selectedTask.documentType }}</p>
                </div>
                <div>
                  <p class="text-xs font-bold text-slate-500">状态</p>
                  <p class="mt-1 font-semibold text-slate-950">{{ statusMeta(selectedTask.statusSource || selectedTask.parseStatus || selectedTask.status).label }}</p>
                </div>
                <div>
                  <p class="text-xs font-bold text-slate-500">耗时</p>
                  <p class="mt-1 font-semibold text-slate-950">{{ selectedTask.duration || '-' }}</p>
                </div>
                <div>
                  <p class="text-xs font-bold text-slate-500">模型</p>
                  <p class="mt-1 font-semibold text-slate-950">{{ selectedTask.model || 'documents-adapter' }}</p>
                </div>
              </div>

              <div v-if="selectedTask.failureReason || selectedTask.parseError" class="rounded-lg bg-red-50 px-4 py-3 text-sm font-medium text-red-600">
                {{ selectedTask.failureReason || selectedTask.parseError }}
              </div>

              <div>
                <p class="mb-3 text-xs font-bold uppercase tracking-wider text-slate-500">解析步骤</p>
                <div class="space-y-3">
                  <div v-for="step in selectedTask.steps || []" :key="step.name" class="flex gap-3 rounded-lg border border-gray-100 px-4 py-3">
                    <div class="mt-1 h-2.5 w-2.5 rounded-full" :class="step.status === 'failed' ? 'bg-red-500' : step.status === 'running' ? 'bg-amber-500' : 'bg-emerald-500'" />
                    <div>
                      <p class="text-sm font-bold text-slate-950">{{ step.name }}</p>
                      <p class="mt-1 text-xs text-slate-500">{{ step.detail }}</p>
                      <p v-if="step.time" class="mt-1 font-mono text-[11px] text-slate-400">{{ step.time }}</p>
                    </div>
                  </div>
                </div>
              </div>
            </template>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
@keyframes resume-shimmer {
  100% {
    transform: translateX(100%);
  }
}
</style>

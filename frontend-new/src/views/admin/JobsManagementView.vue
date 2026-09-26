<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { MoreHorizontal, Search, TriangleAlert } from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'

type JobForm = {
  jobName: string
  department: string
  city: string
  salaryMin: number | ''
  salaryMax: number | ''
  educationRequirement: string
  workYearsRequirement: number | ''
  status: string
  skillsText: string
  jobDescription: string
  requirements: string
}

const rows = ref<Record<string, any>[]>([])
const summary = ref<Record<string, any>>({ metrics: [], departments: [], cities: [] })
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const pages = ref(1)
const pageJump = ref(1)
const loading = ref(false)
const summaryLoading = ref(false)
const tableError = ref('')
const summaryError = ref('')
const detailLoading = ref(false)
const saving = ref(false)
const actionLoadingId = ref<string | number | null>(null)
const activeActionId = ref<string | number | null>(null)
const modalMode = ref<'view' | 'edit' | ''>('')
const selectedJob = ref<Record<string, any> | null>(null)
const formError = ref('')
const notice = ref('')
const actionError = ref('')
const rowActionErrors = ref<Record<string, string>>({})

const keywordFilter = ref('')
const departmentFilter = ref('')
const cityFilter = ref('')
const statusFilter = ref('')

const pageSizeOptions = [5, 10, 20, 50, 100]
const statusOptions = [
  { label: '招聘中', value: 'OPEN' },
  { label: '待审核', value: 'PENDING' },
  { label: '已关闭', value: 'CLOSED' }
]
const form = ref<JobForm>({
  jobName: '',
  department: '',
  city: '',
  salaryMin: '',
  salaryMax: '',
  educationRequirement: '',
  workYearsRequirement: '',
  status: 'OPEN',
  skillsText: '',
  jobDescription: '',
  requirements: ''
})

const departmentOptions = computed(() => Array.isArray(summary.value.departments) ? summary.value.departments : [])
const cityOptions = computed(() => Array.isArray(summary.value.cities) ? summary.value.cities : [])

const displayRows = computed(() => rows.value.map((row) => {
  const candidateCount = Number(row.candidateCount ?? 0)
  const newCandidateCount = Number(row.newCandidateCount ?? 0)
  const statusLabel = row.statusLabel || statusText(row.status)

  return {
    ...row,
    jobName: row.jobName || row.title || row.name || '-',
    jobCode: row.jobCode || (row.jobId ? `JOB-${row.jobId}` : row.id || '-'),
    department: row.department || row.enterpriseName || '-',
    experienceSalary: row.experienceSalary || salaryText(row),
    candidates: Number.isFinite(candidateCount) ? candidateCount : 0,
    newCandidates: Number.isFinite(newCandidateCount) && newCandidateCount > 0 ? `+${newCandidateCount}` : '0',
    statusLabel,
    publishedAt: row.publishedAt || formatDate(row.createdAt) || '-'
  }
}))

const startIndex = computed(() => total.value === 0 ? 0 : (pageNum.value - 1) * pageSize.value + 1)
const endIndex = computed(() => Math.min(pageNum.value * pageSize.value, total.value))
const totalPages = computed(() => Math.max(1, pages.value))
const pageButtons = computed(() => {
  const count = totalPages.value
  if (count <= 5) return Array.from({ length: count }, (_, index) => index + 1)

  const buttons: Array<number | string> = [1]
  const start = Math.max(2, pageNum.value - 1)
  const end = Math.min(count - 1, pageNum.value + 1)

  if (start > 2) buttons.push('start-ellipsis')
  for (let page = start; page <= end; page += 1) buttons.push(page)
  if (end < count - 1) buttons.push('end-ellipsis')
  buttons.push(count)

  return buttons
})

function jobParams() {
  return {
    pageNum: pageNum.value,
    pageSize: pageSize.value,
    keyword: keywordFilter.value.trim(),
    department: departmentFilter.value,
    city: cityFilter.value,
    status: statusFilter.value
  }
}

async function loadJobs() {
  loading.value = true
  summaryLoading.value = true
  tableError.value = ''
  summaryError.value = ''
  actionError.value = ''
  rowActionErrors.value = {}
  activeActionId.value = null

  const [jobResult, summaryResult] = await Promise.allSettled([
    adminApi.jobs(jobParams()),
    adminApi.jobSummary()
  ])

  if (jobResult.status === 'fulfilled') {
    const jobPage = jobResult.value
    rows.value = jobPage.records as Record<string, any>[]
    total.value = Number(jobPage.total || jobPage.records?.length || 0)
    pages.value = Number(jobPage.pages || Math.max(1, Math.ceil(total.value / pageSize.value)))
    pageNum.value = Number(jobPage.pageNum || pageNum.value)
    pageSize.value = Number(jobPage.pageSize || pageSize.value)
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
    summary.value = { metrics: [], departments: [], cities: [] }
    summaryError.value = '请求失败'
  }

  loading.value = false
  summaryLoading.value = false
}

async function applyFilters() {
  pageNum.value = 1
  pageJump.value = 1
  await loadJobs()
}

async function resetFilters() {
  keywordFilter.value = ''
  departmentFilter.value = ''
  cityFilter.value = ''
  statusFilter.value = ''
  pageNum.value = 1
  pageJump.value = 1
  await loadJobs()
}

async function changePage(target: number) {
  if (target < 1 || target > totalPages.value || target === pageNum.value) return
  pageNum.value = target
  pageJump.value = target
  await loadJobs()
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
  await loadJobs()
}

const jobIdOf = (row: Record<string, any>) => row.jobId || row.id

const notify = (message: string) => {
  notice.value = message
  window.setTimeout(() => {
    if (notice.value === message) notice.value = ''
  }, 2400)
}

function skillsTextOf(row: Record<string, any> | null) {
  if (!row) return ''
  if (typeof row.skillsText === 'string') return row.skillsText
  if (Array.isArray(row.skillNames)) return row.skillNames.filter(Boolean).join('，')
  if (Array.isArray(row.skillsRaw)) {
    return row.skillsRaw
      .map((skill: Record<string, any> | string) => typeof skill === 'string' ? skill : skill.skillName || skill.name)
      .filter(Boolean)
      .join('，')
  }
  if (Array.isArray(row.skills)) {
    return row.skills
      .map((skill: Record<string, any> | string) => typeof skill === 'string' ? skill : skill.skillName || skill.name || skill.title)
      .filter(Boolean)
      .join('，')
  }
  return ''
}

function mergeJobDetail(row: Record<string, any>, detail: Record<string, any>) {
  return {
    ...row,
    ...detail,
    jobCode: detail.jobCode || row.jobCode || (detail.jobId ? `JOB-${detail.jobId}` : ''),
    statusLabel: detail.statusLabel || row.statusLabel || statusText(detail.status || row.status),
    experienceSalary: detail.experienceSalary || row.experienceSalary || salaryText(detail),
    publishedAt: detail.publishedAt || row.publishedAt || formatDate(detail.createdAt || row.createdAt),
    candidateCount: detail.candidateCount ?? row.candidateCount ?? row.candidates ?? 0,
    newCandidateCount: detail.newCandidateCount ?? row.newCandidateCount ?? 0
  }
}

function fillForm(row: Record<string, any>) {
  form.value = {
    jobName: row.jobName || '',
    department: row.department || '',
    city: row.city || '',
    salaryMin: row.salaryMin ?? '',
    salaryMax: row.salaryMax ?? '',
    educationRequirement: row.educationRequirement || '',
    workYearsRequirement: row.workYearsRequirement ?? '',
    status: row.statusCategory || row.status || 'OPEN',
    skillsText: skillsTextOf(row),
    jobDescription: row.jobDescription || '',
    requirements: row.requirements || ''
  }
}

function skillPayload() {
  return form.value.skillsText
    .split(/[,，;；\n\r]+/)
    .map((name) => name.trim())
    .filter(Boolean)
    .map((skillName) => ({ skillName, weight: 60 }))
}

async function openJobDetail(row: Record<string, any>, mode: 'view' | 'edit') {
  const jobId = jobIdOf(row)
  if (!jobId) return
  activeActionId.value = null
  modalMode.value = mode
  selectedJob.value = row
  formError.value = ''
  detailLoading.value = true
  try {
    const detail = await adminApi.jobDetail(jobId) as Record<string, any>
    const merged = mergeJobDetail(row, detail)
    selectedJob.value = merged
    fillForm(merged)
  } catch {
    selectedJob.value = row
    fillForm(row)
    formError.value = ''
  } finally {
    detailLoading.value = false
  }
}

function closeModal() {
  modalMode.value = ''
  selectedJob.value = null
  formError.value = ''
}

async function saveJob() {
  if (!selectedJob.value) return
  const jobId = jobIdOf(selectedJob.value)
  if (!jobId) return
  if (!form.value.jobName.trim()) {
    formError.value = '职位名称不能为空'
    return
  }
  saving.value = true
  formError.value = ''
  try {
    await adminApi.updateJob(jobId, {
      ...form.value,
      salaryMin: form.value.salaryMin === '' ? 0 : Number(form.value.salaryMin),
      salaryMax: form.value.salaryMax === '' ? 0 : Number(form.value.salaryMax),
      workYearsRequirement: form.value.workYearsRequirement === '' ? 0 : Number(form.value.workYearsRequirement),
      skills: skillPayload()
    })
    closeModal()
    notify('职位已更新')
    await loadJobs()
  } catch (error) {
    formError.value = error instanceof Error ? error.message : '请求失败'
  } finally {
    saving.value = false
  }
}

function toggleActionMenu(row: Record<string, any>) {
  const jobId = jobIdOf(row)
  if (!jobId) return
  actionError.value = ''
  rowActionErrors.value = { ...rowActionErrors.value, [String(jobId)]: '' }
  activeActionId.value = activeActionId.value === jobId ? null : jobId
}

async function changeJobStatus(row: Record<string, any>, status: string) {
  const jobId = jobIdOf(row)
  if (!jobId) return
  const actionKey = String(jobId)
  actionLoadingId.value = jobId
  actionError.value = ''
  rowActionErrors.value = { ...rowActionErrors.value, [actionKey]: '' }
  activeActionId.value = null
  try {
    await adminApi.updateJobStatus(jobId, status)
    notify(`职位已设为${statusText(status)}`)
    await loadJobs()
  } catch (error) {
    const message = error instanceof Error ? error.message : '请求失败'
    actionError.value = message || '请求失败'
    rowActionErrors.value = { ...rowActionErrors.value, [actionKey]: '请求失败' }
  } finally {
    actionLoadingId.value = null
  }
}

function rowActionError(row: Record<string, any>) {
  const jobId = jobIdOf(row)
  return jobId ? rowActionErrors.value[String(jobId)] || '' : ''
}

function formatNumber(value: unknown) {
  const number = Number(value)
  return Number.isFinite(number) ? number.toLocaleString('zh-CN') : String(value ?? '-')
}

function formatDate(value: unknown) {
  if (!value) return ''
  return String(value).slice(0, 10)
}

function salaryText(row: Record<string, any>) {
  if (row.salaryRange) return row.salaryRange
  const min = Number(row.salaryMin)
  const max = Number(row.salaryMax)
  if (!Number.isFinite(min) && !Number.isFinite(max)) return '-'
  const toK = (value: number) => value >= 1000 ? `${Math.round(value / 1000)}K` : `${value}K`
  if (Number.isFinite(min) && Number.isFinite(max) && min > 0 && max > 0) return `${toK(min)}-${toK(max)}`
  const value = Number.isFinite(min) && min > 0 ? min : max
  return Number.isFinite(value) && value > 0 ? toK(value) : '-'
}

function statusText(status: unknown) {
  const value = String(status || '').toUpperCase()
  if (value === 'OPEN' || value === 'PUBLISHED' || value === 'ACTIVE' || value === 'RECRUITING') return '招聘中'
  if (value === 'PENDING' || value === 'WAITING' || value === 'REVIEWING' || value === 'DRAFT') return '待审核'
  if (value === 'CLOSED' || value === 'CLOSE' || value === 'OFFLINE' || value === 'INACTIVE' || value === 'DISABLED') return '已关闭'
  if (value === 'DELETED' || value === 'DELETE') return '已删除'
  return String(status || '未知')
}

function statusClass(label: string) {
  if (label === '待审核') return 'bg-amber-50 text-amber-600'
  if (label === '已关闭' || label === '已删除') return 'bg-slate-100 text-slate-600'
  return 'bg-emerald-50 text-emerald-600'
}

onMounted(loadJobs)
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto w-full max-w-[1440px] flex-1 space-y-6 p-8">
      <div v-if="notice" class="rounded-lg border border-emerald-100 bg-emerald-50 px-4 py-3 text-sm font-bold text-emerald-700">{{ notice }}</div>
      <div v-if="actionError" class="rounded-lg border border-red-100 bg-red-50 px-4 py-3 text-sm font-bold text-red-600">{{ actionError }}</div>

      <div class="grid grid-cols-1 gap-6 md:grid-cols-2 xl:grid-cols-4">
        <div v-if="summaryLoading" class="rounded-lg border border-gray-100 bg-white p-6 text-sm font-bold text-primary shadow-sm md:col-span-2 xl:col-span-4">加载职位指标...</div>
        <div v-else-if="summaryError" class="rounded-lg border border-red-100 bg-red-50 p-6 text-sm font-bold text-red-600 shadow-sm md:col-span-2 xl:col-span-4">请求失败</div>
        <template v-else>
          <div v-for="metric in summary.metrics" :key="metric.key || metric.title" class="rounded-lg border border-gray-100 bg-white p-6 shadow-sm">
            <div class="flex items-start justify-between">
              <p class="text-sm text-slate-500">{{ metric.title }}</p>
              <span v-if="metric.trend" class="text-xs font-bold" :class="metric.tone === 'amber' ? 'text-amber-500' : 'text-emerald-600'">{{ metric.trend }}</span>
              <TriangleAlert v-else-if="metric.tone === 'amber'" class="h-5 w-5 text-amber-500" />
            </div>
            <p class="mt-2 text-2xl font-bold text-slate-950">{{ formatNumber(metric.value) }}</p>
          </div>
        </template>
      </div>

      <div class="flex flex-wrap items-center gap-4 rounded-lg border border-gray-100 bg-white p-6 shadow-sm">
        <div class="relative min-w-[240px] flex-1">
          <Search class="absolute left-3 top-1/2 h-5 w-5 -translate-y-1/2 text-gray-400" />
          <input
            v-model="keywordFilter"
            class="w-full rounded-lg border-none bg-gray-50 py-2 pl-10 pr-4 text-sm focus:ring-1 focus:ring-primary/20"
            placeholder="搜索职位名称、ID..."
            :disabled="loading"
            @keydown.enter="applyFilters"
          />
        </div>
        <select v-model="departmentFilter" class="rounded-lg border-none bg-gray-50 px-4 py-2 text-sm focus:ring-1 focus:ring-primary/20 disabled:cursor-not-allowed disabled:opacity-60" :disabled="loading" @change="applyFilters">
          <option value="">所有部门</option>
          <option v-for="item in departmentOptions" :key="item.value" :value="item.value">{{ item.label }}</option>
        </select>
        <select v-model="cityFilter" class="rounded-lg border-none bg-gray-50 px-4 py-2 text-sm focus:ring-1 focus:ring-primary/20 disabled:cursor-not-allowed disabled:opacity-60" :disabled="loading" @change="applyFilters">
          <option value="">所有城市</option>
          <option v-for="item in cityOptions" :key="item.value" :value="item.value">{{ item.label }}</option>
        </select>
        <select v-model="statusFilter" class="rounded-lg border-none bg-gray-50 px-4 py-2 text-sm focus:ring-1 focus:ring-primary/20 disabled:cursor-not-allowed disabled:opacity-60" :disabled="loading" @change="applyFilters">
          <option value="">职位状态</option>
          <option v-for="item in statusOptions" :key="item.value" :value="item.value">{{ item.label }}</option>
        </select>
        <button class="rounded-lg px-4 py-2 text-sm font-medium text-primary transition hover:bg-primary/5 disabled:cursor-not-allowed disabled:opacity-60" :disabled="loading" @click="applyFilters">搜索</button>
        <button class="rounded-lg px-4 py-2 text-sm font-medium text-primary transition hover:bg-primary/5 disabled:cursor-not-allowed disabled:opacity-60" :disabled="loading" @click="resetFilters">重置</button>
      </div>

      <div class="overflow-hidden rounded-lg border border-gray-100 bg-white shadow-sm">
        <table class="w-full border-collapse text-left">
          <thead class="border-b border-gray-100 bg-gray-50">
            <tr class="text-xs font-bold uppercase tracking-wider text-slate-500">
              <th class="px-6 py-4">职位信息</th>
              <th class="px-6 py-4">所属部门</th>
              <th class="px-6 py-4">经验 / 薪资</th>
              <th class="px-6 py-4">候选人 (总数/新增)</th>
              <th class="px-6 py-4">状态</th>
              <th class="px-6 py-4 text-right">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-gray-100 text-sm">
            <tr v-if="loading">
              <td colspan="6" class="px-6 py-10 text-center text-sm font-medium text-slate-500">正在加载职位数据...</td>
            </tr>
            <tr v-else-if="tableError">
              <td colspan="6" class="px-6 py-10 text-center text-sm font-bold text-red-600">请求失败</td>
            </tr>
            <tr v-else-if="!displayRows.length">
              <td colspan="6" class="px-6 py-10 text-center text-sm font-medium text-slate-500">暂无职位数据</td>
            </tr>
            <template v-else>
              <tr v-for="row in displayRows" :key="row.jobCode" class="transition hover:bg-gray-50">
                <td class="px-6 py-4">
                  <div class="font-bold text-slate-950">{{ row.jobName }}</div>
                  <div class="mt-0.5 text-xs text-slate-500">ID: {{ row.jobCode }} · 发布于 {{ row.publishedAt }}</div>
                </td>
                <td class="px-6 py-4">{{ row.department }}</td>
                <td class="px-6 py-4">{{ row.experienceSalary }}</td>
                <td class="px-6 py-4">{{ row.candidates }} / <span :class="row.newCandidates === '0' ? 'text-gray-400' : 'font-bold text-primary'">{{ row.newCandidates }}</span></td>
                <td class="px-6 py-4"><span class="rounded px-2 py-1 text-[11px] font-bold" :class="statusClass(row.statusLabel)">{{ row.statusLabel }}</span></td>
                <td class="px-6 py-4 text-right">
                  <div class="relative inline-flex items-center gap-3">
                    <button class="text-primary hover:underline" @click="openJobDetail(row, 'view')">查看</button>
                    <button class="text-primary hover:underline" @click="openJobDetail(row, 'edit')">编辑</button>
                    <button
                      class="rounded p-1 text-slate-500 transition hover:bg-slate-100 disabled:cursor-not-allowed disabled:opacity-50"
                      :disabled="actionLoadingId === jobIdOf(row)"
                      title="更多操作"
                      @click.stop="toggleActionMenu(row)"
                    >
                      <MoreHorizontal class="inline h-5 w-5 align-middle" />
                    </button>
                    <div v-if="activeActionId === jobIdOf(row)" class="absolute right-0 top-8 z-20 w-32 overflow-hidden rounded-lg border border-gray-100 bg-white py-1 text-left shadow-xl shadow-slate-900/10">
                      <button class="block w-full px-3 py-2 text-left text-xs font-medium text-slate-700 hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-50" :disabled="actionLoadingId === jobIdOf(row)" @click="changeJobStatus(row, 'OPEN')">设为招聘中</button>
                      <button class="block w-full px-3 py-2 text-left text-xs font-medium text-slate-700 hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-50" :disabled="actionLoadingId === jobIdOf(row)" @click="changeJobStatus(row, 'PENDING')">设为待审核</button>
                      <button class="block w-full px-3 py-2 text-left text-xs font-medium text-red-600 hover:bg-red-50 disabled:cursor-not-allowed disabled:opacity-50" :disabled="actionLoadingId === jobIdOf(row)" @click="changeJobStatus(row, 'CLOSED')">关闭职位</button>
                    </div>
                    <span v-if="actionLoadingId === jobIdOf(row)" class="absolute right-0 top-9 whitespace-nowrap rounded bg-slate-50 px-2 py-1 text-xs font-medium text-slate-500">处理中...</span>
                    <span v-else-if="rowActionError(row)" class="absolute right-0 top-9 whitespace-nowrap rounded bg-red-50 px-2 py-1 text-xs font-bold text-red-600">{{ rowActionError(row) }}</span>
                  </div>
                </td>
              </tr>
            </template>
          </tbody>
        </table>
        <div class="flex flex-wrap items-center justify-between gap-3 border-t border-gray-100 bg-white px-6 py-4">
          <div class="flex items-center gap-4">
            <div class="flex items-center gap-2">
              <span class="text-sm text-slate-500">每页显示</span>
              <select
                :value="pageSize"
                class="cursor-pointer rounded-lg border border-gray-200 bg-gray-50 px-3 py-1 text-sm text-slate-700 focus:border-primary focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
                :disabled="loading"
                @change="changePageSize"
              >
                <option v-for="option in pageSizeOptions" :key="option" :value="option">{{ option }}</option>
              </select>
            </div>
            <span class="text-sm text-slate-500">显示 {{ startIndex }} 到 {{ endIndex }} 条，共 {{ total }} 条记录</span>
          </div>
          <div class="flex flex-wrap items-center justify-end gap-2">
            <button class="rounded-lg border border-gray-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-600 transition hover:border-primary hover:text-primary disabled:cursor-not-allowed disabled:opacity-50" :disabled="pageNum <= 1 || loading" @click="changePage(pageNum - 1)">上一页</button>
            <template v-for="button in pageButtons" :key="button">
              <span v-if="typeof button === 'string'" class="px-2 text-sm text-slate-500">...</span>
              <button
                v-else
                class="grid h-8 min-w-8 place-items-center rounded px-2 text-xs font-bold transition disabled:cursor-not-allowed disabled:opacity-60"
                :class="pageNum === button ? 'bg-primary text-white' : 'text-slate-700 hover:bg-gray-200'"
                :disabled="loading"
                @click="changePage(button)"
              >
                {{ button }}
              </button>
            </template>
            <button class="rounded-lg border border-gray-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-600 transition hover:border-primary hover:text-primary disabled:cursor-not-allowed disabled:opacity-50" :disabled="pageNum >= totalPages || loading" @click="changePage(pageNum + 1)">下一页</button>
            <div class="flex items-center gap-1 text-xs text-slate-500">
              <span>跳至</span>
              <input
                v-model.number="pageJump"
                type="number"
                min="1"
                :max="totalPages"
                class="h-8 w-14 rounded-lg border border-gray-200 bg-white px-2 text-center text-xs text-slate-700 focus:border-primary focus:outline-none"
                :disabled="loading"
                @keydown.enter="jumpPage"
              />
              <span>页</span>
              <button class="rounded-lg bg-primary px-3 py-1.5 text-xs font-bold text-white disabled:cursor-not-allowed disabled:opacity-60" :disabled="loading" @click="jumpPage">确定</button>
            </div>
          </div>
        </div>
      </div>

      <div v-if="modalMode" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/35 p-6" @click.self="closeModal">
        <div class="max-h-[88vh] w-full max-w-4xl overflow-hidden rounded-xl bg-white shadow-2xl shadow-slate-900/20">
          <div class="flex items-center justify-between border-b border-gray-100 px-6 py-4">
            <div>
              <p class="text-xs font-semibold text-slate-500">{{ selectedJob?.jobCode || selectedJob?.jobId }}</p>
              <h3 class="mt-1 text-lg font-extrabold text-slate-950">{{ modalMode === 'edit' ? '编辑职位' : '职位详情' }}</h3>
            </div>
            <button class="rounded-lg px-3 py-1.5 text-sm font-bold text-slate-600 transition hover:bg-slate-50" @click="closeModal">关闭</button>
          </div>

          <div class="max-h-[calc(88vh-72px)] overflow-y-auto px-6 py-5">
            <p v-if="detailLoading" class="py-10 text-center text-sm font-medium text-slate-500">正在加载职位详情...</p>
            <p v-else-if="formError && modalMode === 'view'" class="rounded-lg bg-red-50 px-3 py-2 text-sm font-medium text-red-600">{{ formError }}</p>

            <template v-else-if="modalMode === 'view' && selectedJob">
              <div class="grid grid-cols-1 gap-4 text-sm md:grid-cols-3">
                <div><p class="text-xs font-bold text-slate-500">职位名称</p><p class="mt-1 font-semibold text-slate-950">{{ selectedJob.jobName || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">所属部门</p><p class="mt-1 font-semibold text-slate-950">{{ selectedJob.department || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">企业</p><p class="mt-1 font-semibold text-slate-950">{{ selectedJob.enterpriseName || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">城市</p><p class="mt-1 font-semibold text-slate-950">{{ selectedJob.city || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">经验/薪资</p><p class="mt-1 font-semibold text-slate-950">{{ selectedJob.experienceSalary || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">状态</p><p class="mt-1"><span class="rounded px-2 py-1 text-[11px] font-bold" :class="statusClass(selectedJob.statusLabel || statusText(selectedJob.status))">{{ selectedJob.statusLabel || statusText(selectedJob.status) }}</span></p></div>
                <div><p class="text-xs font-bold text-slate-500">学历要求</p><p class="mt-1 font-semibold text-slate-950">{{ selectedJob.educationRequirement || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">候选人</p><p class="mt-1 font-semibold text-slate-950">{{ selectedJob.candidateCount ?? 0 }} / +{{ selectedJob.newCandidateCount ?? 0 }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">发布时间</p><p class="mt-1 font-semibold text-slate-950">{{ selectedJob.publishedAt || formatDate(selectedJob.createdAt) || '-' }}</p></div>
              </div>

              <div class="mt-6">
                <p class="mb-2 text-xs font-bold text-slate-500">技能要求</p>
                <div v-if="skillsTextOf(selectedJob)" class="flex flex-wrap gap-2">
                  <span v-for="skill in skillsTextOf(selectedJob).split(/[，,]/).filter(Boolean)" :key="skill" class="rounded bg-blue-50 px-2 py-1 text-xs font-medium text-blue-600">{{ skill }}</span>
                </div>
                <p v-else class="text-sm text-slate-400">暂无技能信息</p>
              </div>

              <div class="mt-6 grid grid-cols-1 gap-4 md:grid-cols-2">
                <div>
                  <p class="mb-2 text-xs font-bold text-slate-500">职位描述</p>
                  <p class="whitespace-pre-wrap rounded-lg bg-slate-50 p-4 text-sm leading-6 text-slate-700">{{ selectedJob.jobDescription || '-' }}</p>
                </div>
                <div>
                  <p class="mb-2 text-xs font-bold text-slate-500">任职要求</p>
                  <p class="whitespace-pre-wrap rounded-lg bg-slate-50 p-4 text-sm leading-6 text-slate-700">{{ selectedJob.requirements || '-' }}</p>
                </div>
              </div>
            </template>

            <template v-else-if="modalMode === 'edit'">
              <p v-if="formError" class="mb-4 rounded-lg bg-red-50 px-3 py-2 text-sm font-medium text-red-600">{{ formError }}</p>
              <div class="grid grid-cols-1 gap-4 md:grid-cols-2">
                <label class="text-sm font-medium text-slate-600">职位名称<input v-model="form.jobName" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">所属部门<input v-model="form.department" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">城市<input v-model="form.city" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">学历要求<input v-model="form.educationRequirement" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">最低薪资<input v-model.number="form.salaryMin" type="number" min="0" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">最高薪资<input v-model.number="form.salaryMax" type="number" min="0" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">工作年限<input v-model.number="form.workYearsRequirement" type="number" min="0" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">职位状态
                  <select v-model="form.status" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none">
                    <option v-for="item in statusOptions" :key="item.value" :value="item.value">{{ item.label }}</option>
                  </select>
                </label>
                <label class="text-sm font-medium text-slate-600 md:col-span-2">技能要求<input v-model="form.skillsText" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" placeholder="用逗号分隔，例如 Java，Spring Boot，MySQL" /></label>
                <label class="text-sm font-medium text-slate-600 md:col-span-2">职位描述<textarea v-model="form.jobDescription" rows="5" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none"></textarea></label>
                <label class="text-sm font-medium text-slate-600 md:col-span-2">任职要求<textarea v-model="form.requirements" rows="5" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none"></textarea></label>
              </div>
              <div class="mt-6 flex justify-end gap-3">
                <button class="rounded-lg border border-gray-200 px-4 py-2 text-sm font-bold text-slate-600 transition hover:bg-slate-50" @click="closeModal">取消</button>
                <button class="rounded-lg bg-primary px-4 py-2 text-sm font-bold text-white transition hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-60" :disabled="saving" @click="saveJob">{{ saving ? '保存中...' : '保存' }}</button>
              </div>
            </template>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

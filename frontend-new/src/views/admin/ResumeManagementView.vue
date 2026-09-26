<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Eye, Pencil, Trash2, TrendingUp } from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'

type ResumeForm = {
  name: string
  gender: string
  age: number | ''
  phone: string
  email: string
  currentCity: string
  expectedCity: string
  educationLevel: string
  major: string
  workYears: number | ''
  expectedPosition: string
  skillsText: string
}

const rows = ref<Record<string, any>[]>([])
const summary = ref<Record<string, any>>({ metrics: [] })
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const pages = ref(1)
const pageJump = ref(1)
const loading = ref(false)
const detailLoading = ref(false)
const saving = ref(false)
const deletingId = ref<string | number | null>(null)
const tableError = ref('')
const summaryError = ref('')
const formError = ref('')
const notice = ref('')

const educationFilter = ref('')
const experienceFilter = ref('')
const cityFilter = ref('')
const parseStatusFilter = ref('')

const pageSizeOptions = [5, 10, 20, 50, 100]
const cityOptions = [
  '北京', '上海', '广州', '深圳', '杭州', '南京', '苏州', '无锡', '宁波',
  '成都', '重庆', '武汉', '西安', '天津', '郑州', '长沙', '合肥',
  '青岛', '济南', '厦门', '福州', '东莞', '佛山', '珠海',
  '大连', '沈阳', '长春', '哈尔滨', '昆明', '南宁', '贵阳',
  '南昌', '石家庄', '太原', '呼和浩特', '乌鲁木齐', '兰州',
  '银川', '西宁', '海口', '三亚', '拉萨'
]
const modalMode = ref<'view' | 'edit' | ''>('')
const selectedResume = ref<Record<string, any> | null>(null)
const form = ref<ResumeForm>({
  name: '',
  gender: '',
  age: '',
  phone: '',
  email: '',
  currentCity: '',
  expectedCity: '',
  educationLevel: '',
  major: '',
  workYears: '',
  expectedPosition: '',
  skillsText: ''
})

const displayRows = computed(() => rows.value.map((row) => {
  const skills = Array.isArray(row.skills) ? row.skills.filter(Boolean) : []
  const workYears = Number(row.workYears)
  const matchScore = Number(row.matchScore)

  return {
    ...row,
    candidateName: row.candidateName || row.name || row.username || '-',
    talentId: row.talentId || row.resumeId || row.id || '-',
    education: row.education || [row.educationLevel, row.major].filter(Boolean).join(' · ') || '-',
    experience: row.experience || (Number.isFinite(workYears) ? `${workYears <= 0 ? '应届/无' : workYears + '年'}工作经验` : '-'),
    skills,
    matchScore: Number.isFinite(matchScore) ? Math.max(0, Math.min(100, Math.round(matchScore))) : null,
    statusLabel: row.statusLabel || row.parseStatusText || (row.parseStatus === 'PARSED' ? '已解析' : '待审核')
  }
}))

const startIndex = computed(() => total.value === 0 ? 0 : (pageNum.value - 1) * pageSize.value + 1)
const endIndex = computed(() => Math.min(pageNum.value * pageSize.value, total.value))
const totalPages = computed(() => Math.max(1, pages.value))
const pageButtons = computed(() => {
  const count = totalPages.value
  if (count <= 5) {
    return Array.from({ length: count }, (_, index) => index + 1)
  }

  const buttons: Array<number | string> = [1]
  const start = Math.max(2, pageNum.value - 1)
  const end = Math.min(count - 1, pageNum.value + 1)

  if (start > 2) buttons.push('start-ellipsis')
  for (let page = start; page <= end; page += 1) buttons.push(page)
  if (end < count - 1) buttons.push('end-ellipsis')
  buttons.push(count)

  return buttons
})

function resumeParams() {
  return {
    pageNum: pageNum.value,
    pageSize: pageSize.value,
    educationLevel: educationFilter.value,
    experience: experienceFilter.value,
    expectedCity: cityFilter.value,
    parseStatus: parseStatusFilter.value
  }
}

async function loadResumeLibrary() {
  loading.value = true
  tableError.value = ''
  summaryError.value = ''

  const [resumeResult, summaryResult] = await Promise.allSettled([
    adminApi.resumes(resumeParams()),
    adminApi.resumeSummary()
  ])

  if (resumeResult.status === 'fulfilled') {
    const resumePage = resumeResult.value
    rows.value = resumePage.records as Record<string, any>[]
    total.value = Number(resumePage.total || resumePage.records?.length || 0)
    pages.value = Number(resumePage.pages || Math.max(1, Math.ceil(total.value / pageSize.value)))
    pageNum.value = Number(resumePage.pageNum || pageNum.value)
    pageSize.value = Number(resumePage.pageSize || pageSize.value)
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
    summary.value = { metrics: [] }
    summaryError.value = '请求失败'
  }

  loading.value = false
}

async function applyFilters() {
  pageNum.value = 1
  await loadResumeLibrary()
}

async function resetFilters() {
  educationFilter.value = ''
  experienceFilter.value = ''
  cityFilter.value = ''
  parseStatusFilter.value = ''
  pageNum.value = 1
  await loadResumeLibrary()
}

async function changePage(target: number) {
  if (target < 1 || target > totalPages.value || target === pageNum.value) return
  pageNum.value = target
  pageJump.value = target
  await loadResumeLibrary()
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
  await loadResumeLibrary()
}

const resumeIdOf = (row: Record<string, any>) => row.resumeId || row.id

const notify = (message: string) => {
  notice.value = message
  window.setTimeout(() => {
    if (notice.value === message) notice.value = ''
  }, 2400)
}

function skillTextOf(row: Record<string, any>) {
  if (typeof row.skillsText === 'string') return row.skillsText
  if (Array.isArray(row.skillNames)) return row.skillNames.join('，')
  if (Array.isArray(row.skills)) {
    return row.skills.map((skill: any) => typeof skill === 'string' ? skill : skill?.skillName || skill?.name || '').filter(Boolean).join('，')
  }
  return ''
}

function fillForm(row: Record<string, any>) {
  form.value = {
    name: row.name || row.candidateName || '',
    gender: row.gender || '',
    age: row.age ?? '',
    phone: row.phone || '',
    email: row.email || '',
    currentCity: row.currentCity || '',
    expectedCity: row.expectedCity || '',
    educationLevel: row.educationLevel || '',
    major: row.major || '',
    workYears: row.workYears ?? '',
    expectedPosition: row.expectedPosition || '',
    skillsText: skillTextOf(row)
  }
}

async function openDetail(row: Record<string, any>, mode: 'view' | 'edit') {
  const resumeId = resumeIdOf(row)
  if (!resumeId) return
  modalMode.value = mode
  selectedResume.value = row
  formError.value = ''
  detailLoading.value = true
  try {
    const detail = await adminApi.resumeDetail(resumeId) as Record<string, any>
    selectedResume.value = detail
    fillForm(detail)
  } catch (error) {
    formError.value = error instanceof Error ? error.message : '请求失败'
    if (mode === 'edit') fillForm(row)
  } finally {
    detailLoading.value = false
  }
}

function closeModal() {
  modalMode.value = ''
  selectedResume.value = null
  formError.value = ''
}

function skillPayload() {
  return form.value.skillsText
    .split(/[,，;；\n\r]+/)
    .map((name) => name.trim())
    .filter(Boolean)
    .map((skillName) => ({ skillName, level: 60 }))
}

async function saveResume() {
  if (!selectedResume.value) return
  const resumeId = resumeIdOf(selectedResume.value)
  if (!resumeId) return
  if (!form.value.name.trim()) {
    formError.value = '姓名不能为空'
    return
  }
  saving.value = true
  formError.value = ''
  try {
    await adminApi.updateResume(resumeId, {
      ...form.value,
      age: form.value.age === '' ? 0 : Number(form.value.age),
      workYears: form.value.workYears === '' ? 0 : Number(form.value.workYears),
      skills: skillPayload()
    })
    closeModal()
    notify('简历已更新')
    await loadResumeLibrary()
  } catch (error) {
    formError.value = error instanceof Error ? error.message : '请求失败'
  } finally {
    saving.value = false
  }
}

async function deleteResume(row: Record<string, any>) {
  const resumeId = resumeIdOf(row)
  if (!resumeId || !window.confirm(`确认删除 ${row.candidateName || row.name || '该候选人'} 的简历？`)) return
  deletingId.value = resumeId
  tableError.value = ''
  try {
    await adminApi.deleteResume(resumeId)
    notify('简历已删除')
    await loadResumeLibrary()
  } catch {
    tableError.value = '请求失败'
  } finally {
    deletingId.value = null
  }
}

onMounted(loadResumeLibrary)
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto w-full max-w-[1440px] flex-1 space-y-6 p-8">
      <div v-if="notice" class="rounded-lg border border-emerald-100 bg-emerald-50 px-4 py-3 text-sm font-medium text-emerald-700">
        {{ notice }}
      </div>

      <div class="grid grid-cols-1 gap-6 md:grid-cols-2 lg:grid-cols-4">
        <div v-if="summaryError" class="col-span-full rounded-xl border border-red-100 bg-white p-8 text-center text-sm font-bold text-red-600 shadow-sm">
          请求失败
        </div>
        <template v-else>
          <div v-for="metric in summary.metrics || []" :key="metric.title" class="rounded-xl border border-gray-100 bg-white p-6 shadow-sm">
            <p class="text-sm font-medium text-slate-500">{{ metric.title }}</p>
            <div class="mt-2 flex items-end justify-between">
              <h3 class="text-2xl font-bold text-slate-950">{{ metric.value }}</h3>
              <span v-if="metric.trend" class="flex items-center text-xs font-bold text-emerald-600"><TrendingUp class="mr-0.5 h-3.5 w-3.5" />{{ metric.trend }}</span>
              <div v-else class="h-1.5 w-16 overflow-hidden rounded-full bg-gray-100"><div class="h-full bg-primary" :style="{ width: `${metric.progress || 0}%` }" /></div>
            </div>
          </div>
        </template>
      </div>

      <div class="flex flex-wrap items-center gap-4 rounded-xl border border-gray-100 bg-white p-4 shadow-sm">
        <div class="flex items-center gap-2">
          <span class="text-sm text-slate-500">学历要求:</span>
          <select v-model="educationFilter" class="rounded-lg border-none bg-gray-50 py-1.5 pl-3 pr-8 text-sm focus:ring-1 focus:ring-primary/20" :disabled="loading" @change="applyFilters">
            <option value="">全部学历</option>
            <option value="大专">大专</option>
            <option value="本科">本科</option>
            <option value="硕士">硕士</option>
            <option value="博士">博士</option>
          </select>
        </div>
        <div class="flex items-center gap-2">
          <span class="text-sm text-slate-500">工作经验:</span>
          <select v-model="experienceFilter" class="rounded-lg border-none bg-gray-50 py-1.5 pl-3 pr-8 text-sm focus:ring-1 focus:ring-primary/20" :disabled="loading" @change="applyFilters">
            <option value="">不限经验</option>
            <option value="0">应届/无经验</option>
            <option value="1-3">1-3年</option>
            <option value="3-5">3-5年</option>
            <option value="5+">5年以上</option>
          </select>
        </div>
        <div class="flex items-center gap-2">
          <span class="text-sm text-slate-500">意向城市:</span>
          <select v-model="cityFilter" class="rounded-lg border-none bg-gray-50 py-1.5 pl-3 pr-8 text-sm focus:ring-1 focus:ring-primary/20" :disabled="loading" @change="applyFilters">
            <option value="">全部城市</option>
            <option v-for="city in cityOptions" :key="city" :value="city">{{ city }}</option>
          </select>
        </div>
        <div class="flex items-center gap-2">
          <span class="text-sm text-slate-500">解析状态:</span>
          <select v-model="parseStatusFilter" class="rounded-lg border-none bg-gray-50 py-1.5 pl-3 pr-8 text-sm focus:ring-1 focus:ring-primary/20" :disabled="loading" @change="applyFilters">
            <option value="">全部</option>
            <option value="PARSED">已解析</option>
            <option value="PENDING">待审核</option>
          </select>
        </div>
        <button class="ml-auto text-sm font-medium text-primary hover:underline disabled:cursor-not-allowed disabled:opacity-60" :disabled="loading" @click="resetFilters">重置筛选</button>
      </div>

      <div class="overflow-hidden rounded-xl border border-gray-100 bg-white shadow-sm">
        <table class="w-full border-collapse text-left">
          <thead class="border-b border-gray-100 bg-gray-50">
            <tr class="text-xs font-bold uppercase tracking-wider text-slate-500">
              <th class="px-6 py-4">姓名与基本信息</th>
              <th class="px-6 py-4">教育/经验</th>
              <th class="px-6 py-4">核心技术栈</th>
              <th class="px-6 py-4">岗位匹配</th>
              <th class="px-6 py-4">状态</th>
              <th class="px-6 py-4 text-right">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-gray-100">
            <tr v-if="loading">
              <td colspan="6" class="px-6 py-10 text-center text-sm font-medium text-slate-500">正在加载简历数据...</td>
            </tr>
            <tr v-else-if="tableError">
              <td colspan="6" class="px-6 py-10 text-center text-sm font-bold text-red-600">请求失败</td>
            </tr>
            <tr v-else-if="!displayRows.length">
              <td colspan="6" class="px-6 py-10 text-center text-sm font-medium text-slate-500">暂无简历数据</td>
            </tr>
            <template v-else>
              <tr v-for="row in displayRows" :key="row.talentId" class="transition hover:bg-gray-50">
                <td class="px-6 py-4">
                  <div class="flex items-center gap-3">
                    <div class="grid h-8 w-8 place-items-center rounded-full bg-primary/10 text-xs font-bold text-primary">{{ row.candidateName.slice(0, 1) }}</div>
                    <div>
                      <p class="text-sm font-bold text-slate-950">{{ row.candidateName }}</p>
                      <p class="text-[11px] text-slate-500">ID: {{ row.talentId }}</p>
                    </div>
                  </div>
                </td>
                <td class="px-6 py-4"><p class="text-sm text-slate-950">{{ row.education }}</p><p class="text-xs text-slate-500">{{ row.experience }}</p></td>
                <td class="px-6 py-4">
                  <div v-if="row.skills.length" class="flex flex-wrap gap-1.5">
                    <span v-for="skill in row.skills" :key="skill" class="rounded bg-blue-50 px-2 py-0.5 text-[10px] font-medium text-blue-600">{{ skill }}</span>
                  </div>
                  <span v-else class="text-xs text-slate-400">-</span>
                </td>
                <td class="px-6 py-4">
                  <span class="text-xs text-slate-400">需选择职位</span>
                </td>
                <td class="px-6 py-4"><span class="inline-flex rounded-full px-2 py-0.5 text-[10px] font-medium" :class="row.statusLabel === '待审核' || row.statusLabel === '未知' ? 'bg-amber-100 text-amber-700' : 'bg-green-100 text-green-700'">{{ row.statusLabel }}</span></td>
                <td class="px-6 py-4 text-right">
                  <div class="flex justify-end gap-2">
                    <button class="p-1 text-slate-500 hover:text-primary" title="查看详情" @click="openDetail(row, 'view')"><Eye class="h-4 w-4" /></button>
                    <button class="p-1 text-slate-500 hover:text-primary" title="编辑简历" @click="openDetail(row, 'edit')"><Pencil class="h-4 w-4" /></button>
                    <button class="p-1 text-slate-500 hover:text-red-500 disabled:cursor-not-allowed disabled:opacity-50" title="删除简历" :disabled="deletingId === resumeIdOf(row)" @click="deleteResume(row)"><Trash2 class="h-4 w-4" /></button>
                  </div>
                </td>
              </tr>
            </template>
          </tbody>
        </table>
        <div class="flex flex-wrap items-center justify-between gap-3 border-t border-gray-100 bg-gray-50 px-6 py-4">
          <div class="flex items-center gap-2 text-xs text-slate-500">
            <span class="whitespace-nowrap">每页显示</span>
            <select
              :value="pageSize"
              class="cursor-pointer rounded-lg border border-gray-200 bg-white px-3 py-1.5 text-sm text-slate-700 focus:border-primary focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
              :disabled="loading"
              @change="changePageSize"
            >
              <option v-for="option in pageSizeOptions" :key="option" :value="option">{{ option }}</option>
            </select>
          </div>
          <p class="text-xs text-slate-500">显示 {{ startIndex }} 到 {{ endIndex }} 条，共 {{ total }} 条记录</p>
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
        <div class="max-h-[86vh] w-full max-w-3xl overflow-hidden rounded-xl bg-white shadow-2xl shadow-slate-900/20">
          <div class="flex items-center justify-between border-b border-gray-100 px-6 py-4">
            <div>
              <p class="text-xs font-semibold text-slate-500">{{ selectedResume?.talentId || selectedResume?.resumeId }}</p>
              <h3 class="mt-1 text-lg font-extrabold text-slate-950">{{ modalMode === 'edit' ? '编辑简历' : '简历详情' }}</h3>
            </div>
            <button class="rounded-lg px-3 py-1.5 text-sm font-bold text-slate-600 transition hover:bg-slate-50" @click="closeModal">关闭</button>
          </div>

          <div class="max-h-[calc(86vh-72px)] overflow-y-auto px-6 py-5">
            <p v-if="detailLoading" class="py-10 text-center text-sm font-medium text-slate-500">正在加载简历详情...</p>
            <p v-else-if="formError && modalMode === 'view'" class="rounded-lg bg-red-50 px-3 py-2 text-sm font-medium text-red-600">{{ formError }}</p>

            <template v-else-if="modalMode === 'view' && selectedResume">
              <div class="grid grid-cols-1 gap-4 text-sm md:grid-cols-3">
                <div><p class="text-xs font-bold text-slate-500">姓名</p><p class="mt-1 font-semibold text-slate-950">{{ selectedResume.name || selectedResume.candidateName || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">性别/年龄</p><p class="mt-1 font-semibold text-slate-950">{{ selectedResume.gender || '-' }} / {{ selectedResume.age ?? '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">期望岗位</p><p class="mt-1 font-semibold text-slate-950">{{ selectedResume.expectedPosition || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">学历/专业</p><p class="mt-1 font-semibold text-slate-950">{{ selectedResume.education || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">城市</p><p class="mt-1 font-semibold text-slate-950">{{ selectedResume.currentCity || '-' }} → {{ selectedResume.expectedCity || '-' }}</p></div>
                <div><p class="text-xs font-bold text-slate-500">联系方式</p><p class="mt-1 font-semibold text-slate-950">{{ selectedResume.phone || '-' }}</p><p class="mt-0.5 text-xs text-slate-500">{{ selectedResume.email || '-' }}</p></div>
              </div>

              <div class="mt-6">
                <p class="mb-2 text-xs font-bold text-slate-500">核心技术栈</p>
                <div v-if="skillTextOf(selectedResume)" class="flex flex-wrap gap-2">
                  <span v-for="skill in skillTextOf(selectedResume).split(/[，,]/).filter(Boolean)" :key="skill" class="rounded bg-blue-50 px-2 py-1 text-xs font-medium text-blue-600">{{ skill }}</span>
                </div>
                <p v-else class="text-sm text-slate-400">暂无技能信息</p>
              </div>
            </template>

            <template v-else-if="modalMode === 'edit'">
              <p v-if="formError" class="mb-4 rounded-lg bg-red-50 px-3 py-2 text-sm font-medium text-red-600">{{ formError }}</p>
              <div class="grid grid-cols-1 gap-4 md:grid-cols-2">
                <label class="text-sm font-medium text-slate-600">姓名<input v-model="form.name" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">期望岗位<input v-model="form.expectedPosition" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">性别<input v-model="form.gender" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">年龄<input v-model.number="form.age" type="number" min="0" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">电话<input v-model="form.phone" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">邮箱<input v-model="form.email" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">当前城市<input v-model="form.currentCity" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">意向城市<input v-model="form.expectedCity" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">学历
                  <select v-model="form.educationLevel" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none">
                    <option value="">未填写</option>
                    <option value="大专">大专</option>
                    <option value="本科">本科</option>
                    <option value="硕士">硕士</option>
                    <option value="博士">博士</option>
                  </select>
                </label>
                <label class="text-sm font-medium text-slate-600">专业<input v-model="form.major" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600">工作年限<input v-model.number="form.workYears" type="number" min="0" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" /></label>
                <label class="text-sm font-medium text-slate-600 md:col-span-2">技能标签<input v-model="form.skillsText" class="mt-1 w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none" placeholder="用逗号分隔，例如 Java，Spring Boot，MySQL" /></label>
              </div>
              <div class="mt-6 flex justify-end gap-3">
                <button class="rounded-lg border border-gray-200 px-4 py-2 text-sm font-bold text-slate-600 transition hover:bg-slate-50" @click="closeModal">取消</button>
                <button class="rounded-lg bg-primary px-4 py-2 text-sm font-bold text-white transition hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-60" :disabled="saving" @click="saveResume">{{ saving ? '保存中...' : '保存' }}</button>
              </div>
            </template>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

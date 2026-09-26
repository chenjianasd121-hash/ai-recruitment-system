<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElDialog, ElMessage, ElOption, ElSelect } from 'element-plus'
import {
  AlertCircle,
  Bot,
  CheckCircle2,
  FileText,
  LoaderCircle,
  Plus,
  RefreshCw,
  Save,
  Search,
  Sparkles,
  Trash2,
  UploadCloud
} from 'lucide-vue-next'
import { jobApi, type JobDocument } from '@/services/api/jobApi'
import JobV2ConfigurationPanel from '@/components/match/JobV2ConfigurationPanel.vue'
import { PARSE_POLL_TIMEOUT_MS as JD_POLL_TIMEOUT_MS } from '@/config/timeouts'
import type { JobDimensionWeightsV2, JobItem, JobRequirementV2, JobSkill } from '@/types/job'

interface EnterpriseJob extends Omit<JobItem, 'skills'> {
  localDraft?: boolean
  skillsText?: string
  skills?: JobSkill[]
  jobRequirements?: JobRequirementV2[]
}

type DeleteConfirmMode = 'draft' | 'closed'

interface DeleteConfirmTarget {
  mode: DeleteConfirmMode
  id: number | string
  title: string
  code: string
}

const router = useRouter()
const jobs = ref<EnterpriseJob[]>([])
const selectedId = ref<number | string | null>(null)
const keyword = ref('')
const notice = ref('')
const listLoading = ref(false)
const listError = ref('')
const actionLoading = ref(false)
const actionError = ref('')
const v2PanelRef = ref<{
  validateConfiguration: () => { requirements: JobRequirementV2[]; weights: JobDimensionWeightsV2 }
  reload: () => Promise<void>
} | null>(null)
const v2Configuration = ref<{ requirements: JobRequirementV2[]; weights: JobDimensionWeightsV2 } | null>(null)
const v2Dirty = ref(false)
const v2Status = ref('')
const deleteConfirmVisible = ref(false)
const deleteConfirmLoading = ref(false)
const deleteConfirmTarget = ref<DeleteConfirmTarget | null>(null)
const polishDialogVisible = ref(false)
const polishText = ref('')
const polishParsing = ref(false)
const polishError = ref('')
const polishProgress = ref(0)
let polishProgressTimer: number | null = null
let polishAbortController: AbortController | null = null

const jdFileInput = ref<HTMLInputElement | null>(null)
const latestJdDocument = ref<JobDocument | null>(null)
const jdUploading = ref(false)
const jdParsing = ref(false)
const jdActionError = ref('')
const jdActionMessage = ref('')
const jdProgress = ref(0)
let jdPollToken = 0

const JD_POLL_INTERVAL_MS = 1500

const filteredJobs = computed(() => {
  const value = keyword.value.trim().toLowerCase()
  if (!value) return jobs.value
  return jobs.value.filter((job) => {
    return [
      job.title,
      job.jobName,
      job.department,
      job.city,
      jobCode(job),
      skillNames(job).join(' ')
    ].some((item) => String(item || '').toLowerCase().includes(value))
  })
})

const selectedJob = computed(() => {
  if (!jobs.value.length) return null
  const id = selectedId.value == null ? '' : String(selectedId.value)
  return jobs.value.find((job) => String(job.id) === id || String(job.jobId) === id) || jobs.value[0]
})

const educationOptions = [
  { value: '', label: '不限学历' },
  { value: '高中', label: '高中' },
  { value: '大专', label: '大专' },
  { value: '本科', label: '本科' },
  { value: '硕士', label: '硕士' },
  { value: '博士', label: '博士' }
]

const educationSelectOptions = computed(() => {
  const current = String(selectedJob.value?.educationRequirement || '').trim()
  if (!current || educationOptions.some(option => option.value === current)) return educationOptions
  return [...educationOptions, { value: current, label: `${current}（当前值）` }]
})

const selectedSkills = computed(() => selectedJob.value ? skillNames(selectedJob.value) : [])
const hardRequirements = computed(() => requirementTexts('HARD'))
const coreRequirements = computed(() => requirementTexts('CORE'))
const normalRequirements = computed(() => requirementTexts('NORMAL'))
const bonusRequirements = computed(() => requirementTexts('BONUS'))

const jobStats = computed(() => {
  const job = selectedJob.value
  return [
    { label: '职位状态', value: job ? statusText(job.status) : '-' },
    { label: '技能标签', value: String(selectedSkills.value.length) },
    { label: '资历要求', value: job?.workYearsRequirement ? `${job.workYearsRequirement} 年` : '-' },
    { label: 'JD 来源', value: job?.documentId ? 'JD解析' : job?.localDraft ? '待保存' : '手动' }
  ]
})

const jdBusy = computed(() => jdUploading.value || jdParsing.value)
const jdStatusValue = computed(() => (latestJdDocument.value?.status || '').toUpperCase())
const jdStatusProgress = computed(() => {
  if (jdActionError.value || jdStatusValue.value === 'FAILED') return 100
  if (jdUploading.value) return Math.max(jdProgress.value, 8)
  if (jdParsing.value || jdStatusValue.value === 'PARSING') {
    return Math.max(jdProgress.value, normalizeProgress(latestJdDocument.value?.parseProgress) ?? 12)
  }
  if (jdStatusValue.value === 'PARSED') return 100
  return normalizeProgress(latestJdDocument.value?.parseProgress) ?? jdProgress.value
})

const jdProgressTitle = computed(() => {
  if (jdUploading.value) return '正在上传 JD'
  if (jdParsing.value || jdStatusValue.value === 'PARSING') return 'AI 正在解析 JD'
  if (jdActionError.value || jdStatusValue.value === 'FAILED') return '请求失败'
  if (jdStatusValue.value === 'PARSED') return 'JD 解析完成'
  return 'JD 上传解析'
})

const jdProgressHint = computed(() => {
  if (jdActionError.value || jdStatusValue.value === 'FAILED') return '请求失败'
  if (latestJdDocument.value?.parseMessage) return latestJdDocument.value.parseMessage
  if (jdUploading.value) return '文件正在上传到后端'
  if (jdParsing.value) return '正在调用 AI 模块抽取职位字段'
  if (jdStatusValue.value === 'PARSED') return '已生成职位并刷新列表'
  return '支持 PDF、DOCX 格式'
})

const canParsePolishText = computed(() => polishText.value.trim().length > 0 && !polishParsing.value)
const deleteConfirmCopy = computed(() => {
  const target = deleteConfirmTarget.value
  const isDraft = target?.mode === 'draft'
  return {
    title: isDraft ? '删除草稿' : '删除职位',
    description: isDraft ? '当前未保存的职位草稿会被移除。' : '该职位会从企业职位列表移除，并停止对外展示。',
    detail: isDraft ? '草稿尚未写入后端，删除后无法恢复。' : '已产生的历史投递记录不会被清空，但该职位将不再出现在职位管理列表。',
    confirmText: isDraft ? '删除草稿' : '删除职位'
  }
})
const showPolishProgress = computed(() => polishParsing.value || polishProgress.value > 0 || Boolean(polishError.value))
const polishStatusProgress = computed(() => {
  if (polishError.value) return 100
  if (polishParsing.value) return Math.max(polishProgress.value, 8)
  return polishProgress.value
})
const polishProgressTitle = computed(() => {
  if (polishError.value) return '解析失败'
  if (polishStatusProgress.value >= 100) return '解析完成'
  if (polishParsing.value) return 'AI 正在解析 JD 文本'
  return '解析进度'
})
const polishProgressHint = computed(() => {
  if (polishError.value) return '请求失败'
  if (polishStatusProgress.value >= 100) return '已填充到当前职位表单'
  if (polishParsing.value) return '正在提取职位字段、技能标签和任职要求，通常需要 20-60 秒'
  return '等待开始解析'
})

onMounted(() => {
  void loadJobs()
})

onBeforeUnmount(() => {
  jdPollToken += 1
  polishAbortController?.abort()
  polishAbortController = null
  stopPolishProgressTimer()
})

async function loadJobs(targetId?: number | string) {
  listLoading.value = true
  listError.value = ''
  try {
    const page = await jobApi.enterpriseJobs({ pageNum: 1, pageSize: 100 })
    jobs.value = page.records.map(toEnterpriseJob)
    const preferredId = targetId ?? selectedId.value
    if (preferredId != null && jobs.value.some((job) => String(job.id) === String(preferredId) || String(job.jobId) === String(preferredId))) {
      selectedId.value = preferredId
    } else {
      selectedId.value = jobs.value[0]?.id ?? null
    }
  } catch {
    jobs.value = []
    selectedId.value = null
    listError.value = '请求失败'
  } finally {
    listLoading.value = false
  }
}

function toEnterpriseJob(job: JobItem): EnterpriseJob {
  const skills = normalizeJobSkills(job.skills, job.tags)
  const names = skills.map(skillLabel).filter(Boolean)
  return {
    ...job,
    title: job.title || job.jobName || '未命名职位',
    jobName: job.jobName || job.title || '未命名职位',
    tags: names,
    skills,
    skillsText: names.join('、')
  }
}

function createJob() {
  const id = `draft-${Date.now()}`
  jobs.value.unshift({
    id,
    jobId: id,
    title: '新建职位',
    jobName: '新建职位',
    city: '',
    department: '',
    salaryMin: 0,
    salaryMax: 0,
    educationRequirement: '',
    workYearsRequirement: 0,
    jobDescription: '',
    requirements: '',
    skills: [],
    tags: [],
    status: 'DRAFT',
    localDraft: true,
    skillsText: ''
  })
  selectedId.value = id
  actionError.value = ''
  notice.value = '请填写职位信息后保存'
}

async function saveJob() {
  const job = selectedJob.value
  if (!job || actionLoading.value) return
  actionLoading.value = true
  actionError.value = ''
  notice.value = ''
  try {
    const validatedV2Configuration = job.localDraft ? null : v2PanelRef.value?.validateConfiguration()
    const configuration = validatedV2Configuration || v2Configuration.value
    const payload = buildJobPayload(job)
    if (!job.localDraft && configuration) {
      payload.jobRequirements = configuration.requirements.map(item => ({
        ...item,
        canonicalTarget: matchingCanonicalTarget(item.canonicalTarget || '', item.category)
      }))
      payload.dimensionWeights = configuration.weights
    }
    const saved = job.localDraft ? await jobApi.create(payload) : await jobApi.update(job.jobId || job.id, payload)
    if (!job.localDraft && configuration) {
      await jobApi.confirmV2Configuration(job.jobId || job.id)
    }
    ElMessage.success({ message: '保存成功', duration: 1800 })
    await loadJobs(saved.jobId || saved.id || job.jobId || job.id)
    await nextTick()
    await v2PanelRef.value?.reload()
    v2Dirty.value = false
  } catch (error: any) {
    actionError.value = error?.message || '请求失败'
  } finally {
    actionLoading.value = false
  }
}

function handleV2ConfigurationChange(payload: { requirements: JobRequirementV2[]; weights: JobDimensionWeightsV2; dirty: boolean; status: string }) {
  v2Configuration.value = { requirements: payload.requirements, weights: payload.weights }
  v2Dirty.value = payload.dirty
  v2Status.value = payload.status
  if (selectedJob.value) selectedJob.value.jobRequirements = payload.requirements
}

function matchingCanonicalTarget(value: string, category: JobRequirementV2['category']) {
  if (category === 'CITY') return value.replace(/／/g, '/').replace(/、/g, '/')
  return value
}

async function toggleJobStatus() {
  const job = selectedJob.value
  if (!job || job.localDraft || actionLoading.value) return
  actionLoading.value = true
  actionError.value = ''
  notice.value = ''
  try {
    const nextStatus = String(job.status || '').toUpperCase() === 'CLOSED' ? 'OPEN' : 'CLOSED'
    await jobApi.updateStatus(job.jobId || job.id, nextStatus)
    ElMessage.success({ message: nextStatus === 'OPEN' ? '职位已重新发布' : '职位已停止发布', duration: 1800 })
    await loadJobs(job.jobId || job.id)
  } catch {
    actionError.value = '请求失败'
  } finally {
    actionLoading.value = false
  }
}

function deleteDraftJob() {
  const job = selectedJob.value
  if (!job?.localDraft) return
  openDeleteConfirm('draft', job)
}

function deleteClosedJob() {
  const job = selectedJob.value
  if (!job || job.localDraft || !isClosedJob(job) || actionLoading.value) return
  openDeleteConfirm('closed', job)
}

function viewGraph(job: EnterpriseJob) {
  if (job.localDraft) return
  void router.push({ path: '/enterprise/skills-map', query: { jobId: String(job.jobId || job.id) } })
}

function recommendCandidates(job: EnterpriseJob) {
  if (job.localDraft) return
  void router.push({ path: '/enterprise/recommendations', query: { jobId: String(job.jobId || job.id) } })
}

function openDeleteConfirm(mode: DeleteConfirmMode, job: EnterpriseJob) {
  deleteConfirmTarget.value = {
    mode,
    id: job.jobId || job.id,
    title: job.title || job.jobName || '未命名职位',
    code: jobCode(job)
  }
  deleteConfirmVisible.value = true
}

function closeDeleteConfirm() {
  if (deleteConfirmLoading.value) return
  deleteConfirmVisible.value = false
  deleteConfirmTarget.value = null
}

function handleDeleteConfirmBeforeClose(done: () => void) {
  if (deleteConfirmLoading.value) return
  deleteConfirmTarget.value = null
  done()
}

async function confirmDeleteJob() {
  const target = deleteConfirmTarget.value
  if (!target || deleteConfirmLoading.value) return
  if (target.mode === 'draft') {
    jobs.value = jobs.value.filter((item) => String(item.id) !== String(target.id) && String(item.jobId) !== String(target.id))
    selectedId.value = jobs.value[0]?.id ?? null
    actionError.value = ''
    deleteConfirmVisible.value = false
    deleteConfirmTarget.value = null
    ElMessage.success({ message: '草稿已删除', duration: 1800 })
    return
  }

  deleteConfirmLoading.value = true
  actionLoading.value = true
  actionError.value = ''
  notice.value = ''
  try {
    await jobApi.remove(target.id)
    ElMessage.success({ message: '删除成功', duration: 1800 })
    deleteConfirmVisible.value = false
    deleteConfirmTarget.value = null
    await loadJobs()
  } catch {
    actionError.value = '请求失败'
  } finally {
    deleteConfirmLoading.value = false
    actionLoading.value = false
  }
}

function polishJd() {
  polishError.value = ''
  resetPolishProgress()
  polishText.value = [selectedJob.value?.jobDescription, selectedJob.value?.requirements].filter(Boolean).join('\n\n')
  polishDialogVisible.value = true
}

async function parsePolishText() {
  const job = selectedJob.value
  if (!job || !canParsePolishText.value) return
  const controller = new AbortController()
  polishAbortController = controller
  polishParsing.value = true
  polishError.value = ''
  startPolishProgress()
  try {
    const parsed = await jobApi.parseJdText(polishText.value.trim(), controller.signal)
    completePolishProgress()
    await delay(300)
    if (controller.signal.aborted) return
    const filledCount = applyParsedJd(job, parsed)
    polishDialogVisible.value = false
    notice.value = filledCount > 0 ? 'AI 解析已填充到当前职位，确认无误后请保存修改' : '未识别到可填充字段'
  } catch {
    if (controller.signal.aborted) {
      polishError.value = ''
      resetPolishProgress()
      return
    }
    polishError.value = '请求失败'
    failPolishProgress()
  } finally {
    if (polishAbortController === controller) {
      polishAbortController = null
    }
    polishParsing.value = false
    stopPolishProgressTimer()
  }
}

function startPolishProgress() {
  stopPolishProgressTimer()
  polishProgress.value = 8
  polishProgressTimer = window.setInterval(() => {
    if (!polishParsing.value || polishProgress.value >= 94) return
    const current = polishProgress.value
    const step = current < 35 ? 9 : current < 65 ? 6 : current < 84 ? 3 : 1
    polishProgress.value = Math.min(94, current + step)
  }, 900)
}

function stopPolishProgressTimer() {
  if (polishProgressTimer == null) return
  window.clearInterval(polishProgressTimer)
  polishProgressTimer = null
}

function resetPolishProgress() {
  stopPolishProgressTimer()
  polishProgress.value = 0
}

function completePolishProgress() {
  polishProgress.value = 100
}

function failPolishProgress() {
  polishProgress.value = 100
}

function closePolishDialog() {
  if (polishParsing.value) {
    cancelPolishParsing()
    return
  }
  polishDialogVisible.value = false
  resetPolishProgress()
}

function cancelPolishParsing() {
  polishAbortController?.abort()
  polishAbortController = null
  polishParsing.value = false
  polishError.value = ''
  polishDialogVisible.value = false
  resetPolishProgress()
}

function handlePolishDialogBeforeClose(done: () => void) {
  if (polishParsing.value) {
    cancelPolishParsing()
    return
  }
  done()
}

function applyParsedJd(job: EnterpriseJob, parsed: Record<string, any>) {
  let filledCount = 0
  const setText = (key: keyof EnterpriseJob, value: unknown) => {
    if (!hasText(value)) return
    ;(job as unknown as Record<string, unknown>)[key] = String(value).trim()
    filledCount += 1
  }
  const setNumber = (key: keyof EnterpriseJob, value: unknown) => {
    const number = Number(value)
    if (!Number.isFinite(number) || number <= 0) return
    ;(job as unknown as Record<string, unknown>)[key] = Math.round(number)
    filledCount += 1
  }

  setText('title', parsed.jobName || parsed.title)
  setText('jobName', parsed.jobName || parsed.title)
  setText('department', parsed.department)
  setText('city', parsed.city)
  setText('educationRequirement', parsed.educationRequirement)
  setText('jobDescription', parsed.jobDescription)
  setText('requirements', parsed.requirements)
  setNumber('salaryMin', parsed.salaryMin)
  setNumber('salaryMax', parsed.salaryMax)
  setNumber('workYearsRequirement', parsed.workYearsRequirement)

  const parsedSkills = normalizeJobSkills(Array.isArray(parsed.skills) ? parsed.skills : [], [])
  if (parsedSkills.length) {
    job.skills = parsedSkills
    syncSkillText(job)
    filledCount += parsedSkills.length
  }
  if (Array.isArray(parsed.jobRequirements) && parsed.jobRequirements.length) {
    job.jobRequirements = parsed.jobRequirements as JobRequirementV2[]
    filledCount += parsed.jobRequirements.length
  }
  return filledCount
}

function openJdFilePicker() {
  if (!jdBusy.value) jdFileInput.value?.click()
}

async function handleSelectedJd(event: Event) {
  const target = event.target as HTMLInputElement
  await uploadJdFile(target.files?.[0])
  target.value = ''
}

async function handleJdDrop(event: DragEvent) {
  await uploadJdFile(event.dataTransfer?.files?.[0])
}

async function uploadJdFile(file?: File) {
  jdActionError.value = ''
  jdActionMessage.value = ''
  resetJdProgress()
  if (!file) return
  if (!isAllowedFile(file) || file.size > 10 * 1024 * 1024) {
    jdActionError.value = '仅支持 PDF、DOCX 文件，且大小不超过 10MB'
    failJdProgress()
    return
  }

  jdUploading.value = true
  advanceJdProgress(8)
  let uploaded: JobDocument
  try {
    uploaded = await jobApi.uploadJd(file)
    syncJdDocument(uploaded, 18)
    jdActionMessage.value = '上传成功，正在解析'
  } catch {
    jdActionError.value = '请求失败'
    failJdProgress()
    return
  } finally {
    jdUploading.value = false
  }

  await parseJdDocumentById(uploaded.documentId)
}

async function parseJdDocumentById(documentId: number | string) {
  jdParsing.value = true
  jdActionError.value = ''
  advanceJdProgress(Math.max(jdProgress.value, 18))
  try {
    const started = await jobApi.parseJdDocument(documentId)
    syncJdDocument(started, 24)
    const completed = await pollJdParseUntilDone(documentId)
    if ((completed.status || '').toUpperCase() !== 'PARSED') throw new Error('请求失败')
    completeJdProgress()
    jdActionMessage.value = 'JD 解析完成，职位已生成'
    const generatedJobId = completed.jobId || completed.generatedJobId || completed.job?.jobId || completed.job?.id
    await loadJobs(generatedJobId)
  } catch {
    jdActionError.value = '请求失败'
    failJdProgress()
  } finally {
    jdParsing.value = false
  }
}

async function pollJdParseUntilDone(documentId: number | string) {
  const token = ++jdPollToken
  const startedAt = Date.now()
  while (token === jdPollToken) {
    const current = await jobApi.getJdDocumentStatus(documentId)
    syncJdDocument(current)
    const status = (current.status || '').toUpperCase()
    if (status === 'PARSED') return current
    if (status === 'FAILED') throw new Error('请求失败')
    if (Date.now() - startedAt > JD_POLL_TIMEOUT_MS) throw new Error('请求失败')
    await delay(JD_POLL_INTERVAL_MS)
  }
  throw new Error('请求失败')
}

function syncJdDocument(document: JobDocument, fallback = 0) {
  latestJdDocument.value = { ...(latestJdDocument.value || {}), ...document }
  advanceJdProgress(normalizeProgress(document.parseProgress) ?? fallback)
}

function buildJobPayload(job: EnterpriseJob): Record<string, any> {
  const salary = normalizeSalaryRange(job)
  return {
    jobName: (job.title || job.jobName || '未命名职位').trim(),
    department: job.department || '',
    city: job.city || '',
    salaryMin: salary.salaryMin,
    salaryMax: salary.salaryMax,
    educationRequirement: job.educationRequirement || '',
    workYearsRequirement: normalizeInteger(job.workYearsRequirement),
    jobDescription: job.jobDescription || '',
    requirements: job.requirements || ''
  }
}

function normalizeSalaryRange(job: EnterpriseJob) {
  const fromNumbers = {
    salaryMin: normalizeInteger(job.salaryMin),
    salaryMax: normalizeInteger(job.salaryMax)
  }
  if (fromNumbers.salaryMin || fromNumbers.salaryMax) return fromNumbers
  const text = String(job.salary || '')
  const matched = text.match(/(\d+(?:\.\d+)?)\s*[kK千]?\D+(\d+(?:\.\d+)?)\s*[kK千]?/)
  if (!matched) return fromNumbers
  return {
    salaryMin: toMonthlySalary(matched[1]),
    salaryMax: toMonthlySalary(matched[2])
  }
}

function toMonthlySalary(value: string) {
  const number = Number(value)
  if (!Number.isFinite(number) || number <= 0) return 0
  return number < 1000 ? Math.round(number * 1000) : Math.round(number)
}

function normalizeInteger(value: unknown) {
  const number = Number(value)
  return Number.isFinite(number) && number > 0 ? Math.round(number) : 0
}

function hasText(value: unknown) {
  return typeof value === 'string' ? value.trim().length > 0 : value != null && String(value).trim().length > 0
}

function normalizeJobSkills(skills?: Array<string | JobSkill>, tags?: string[]): JobSkill[] {
  const source = skills?.length ? skills : tags || []
  return source
    .map((item) => normalizeJobSkill(item))
    .filter((skill): skill is JobSkill => Boolean(skill?.skillName))
}

function normalizeJobSkill(item: string | JobSkill): JobSkill | null {
  if (typeof item === 'string') {
    const skillName = item.trim()
    return skillName ? { skillName } : null
  }
  const name = skillLabel(item)
  if (!name) return null
  return {
    ...item,
    skillName: name
  }
}

function syncSkillText(job: EnterpriseJob) {
  job.skillsText = skillNames(job).join('、')
  job.tags = skillNames(job)
}

function skillLabel(skill: string | JobSkill) {
  if (typeof skill === 'string') return skill.trim()
  return String(skill.skillName || skill.name || skill.title || '').trim()
}

function requirementTexts(importance: JobRequirementV2['importance']) {
  return (selectedJob.value?.jobRequirements || [])
    .filter((item) => item.importance === importance)
    .map((item) => item.requirementText?.trim())
    .filter(Boolean)
    .slice(0, 8)
}

function skillNames(job: Partial<EnterpriseJob> & { skillsText?: string }) {
  const source = job.skills?.length ? job.skills : splitTags(job.skillsText).length ? splitTags(job.skillsText) : job.tags || []
  return source
    .map(skillLabel)
    .map((item) => item.trim())
    .filter(Boolean)
}

function splitTags(value?: string) {
  if (!value) return []
  return value.split(/[,，、\n]/).map((item) => item.trim()).filter(Boolean)
}

function jobCode(job: Partial<JobItem>) {
  const id = job.jobId || job.id
  return id ? `JOB-${id}` : '待保存'
}

function statusText(status?: string) {
  const value = String(status || '').toUpperCase()
  if (value === 'OPEN' || value === 'PUBLISHED' || value === 'ACTIVE') return '招聘中'
  if (value === 'CLOSED' || value === 'OFFLINE' || value === 'INACTIVE') return '已关闭'
  if (value === 'DRAFT') return '草稿'
  if (value === 'PENDING' || value === 'PENDING_REVIEW') return '待审核'
  return status || '未知'
}

function statusDotClass(status?: string) {
  const value = String(status || '').toUpperCase()
  if (value === 'CLOSED' || value === 'OFFLINE' || value === 'INACTIVE') return 'bg-[#ba1a1a]'
  if (value === 'DRAFT' || value === 'PENDING' || value === 'PENDING_REVIEW') return 'bg-[#f59e0b]'
  return 'bg-[#16a34a]'
}

function statusButtonText(job: EnterpriseJob) {
  return isClosedJob(job) ? '重新发布' : '停止发布'
}

function isClosedJob(job: Partial<EnterpriseJob>) {
  const value = String(job.status || '').toUpperCase()
  return value === 'CLOSED' || value === 'OFFLINE' || value === 'INACTIVE'
}

function isAllowedFile(file: File) {
  const name = file.name.toLowerCase()
  return name.endsWith('.pdf') || name.endsWith('.docx')
}

function normalizeProgress(value?: number) {
  if (typeof value !== 'number' || Number.isNaN(value)) return null
  return clampProgress(value)
}

function advanceJdProgress(value: number) {
  jdProgress.value = Math.max(jdProgress.value, clampProgress(value))
}

function completeJdProgress() {
  jdProgress.value = 100
}

function failJdProgress() {
  jdProgress.value = 100
}

function resetJdProgress() {
  jdProgress.value = 0
}

function clampProgress(value: number) {
  return Math.max(0, Math.min(100, Math.round(value)))
}

function formatDate(value?: string) {
  return value ? value.replace('T', ' ').slice(0, 10) : '-'
}

function delay(ms: number) {
  return new Promise((resolve) => window.setTimeout(resolve, ms))
}
</script>

<template>
  <div class="h-[calc(100vh-64px-48px)] overflow-hidden bg-[#f8f9ff] text-[#121c2a]">
    <div class="flex h-full gap-4">
      <section class="flex w-[320px] shrink-0 flex-col overflow-hidden rounded-xl border border-[#c4c5d7] bg-white shadow-sm">
        <div class="border-b border-[#c4c5d7] bg-[#eff4ff] p-4">
          <div class="mb-4 flex items-center justify-between">
            <div>
              <h2 class="text-[20px] font-semibold leading-7">职位列表</h2>
              <p class="mt-0.5 text-[12px] text-[#434655]">{{ listLoading ? '加载中' : listError ? '请求失败' : `${filteredJobs.length} 个职位正在管理` }}</p>
            </div>
            <button class="inline-flex items-center gap-1 rounded-lg bg-[#0037b0] px-3 py-1.5 text-[14px] font-medium text-white shadow-sm transition hover:bg-[#0039b5]" @click="createJob"><Plus class="h-4 w-4" />新建</button>
          </div>
          <label class="relative block">
            <Search class="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[#747686]" />
            <input v-model="keyword" class="w-full rounded-lg border border-[#c4c5d7] bg-white py-2 pl-10 pr-3 text-[14px] outline-none transition focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="搜索职位名称或编号..." />
          </label>
        </div>

        <div class="custom-scrollbar flex-1 space-y-2 overflow-y-auto p-2">
          <div v-if="listLoading" class="flex h-40 items-center justify-center gap-2 text-[14px] font-semibold text-[#0037b0]">
            <LoaderCircle class="h-5 w-5 animate-spin" />加载中
          </div>
          <div v-else-if="listError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-8 text-center text-[14px] font-bold text-[#ba1a1a]">请求失败</div>
          <div v-else-if="!filteredJobs.length" class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] px-4 py-8 text-center text-[14px] font-medium text-[#434655]">暂无职位</div>
          <template v-else>
            <button v-for="job in filteredJobs" :key="job.id" class="relative w-full rounded-lg border p-4 text-left transition" :class="String(selectedId) === String(job.id) || String(selectedId) === String(job.jobId) ? 'border-2 border-[#0037b0] bg-white shadow-sm' : 'border-[#c4c5d7] bg-white hover:border-[#b7c4ff] hover:bg-[#eff4ff]'" @click="selectedId = job.id">
              <span class="absolute right-4 top-4 h-2 w-2 rounded-full" :class="statusDotClass(job.status)" />
              <h3 class="pr-5 text-[16px] font-semibold leading-6">{{ job.title }}</h3>
              <p class="mt-1 text-[12px] leading-[18px] text-[#585f6c]">{{ job.city || '未填写城市' }} · {{ job.department || '未填写部门' }} · {{ job.salary || `${job.salaryMin || 0}-${job.salaryMax || 0}` }}</p>
              <p class="mt-1 text-[11px] leading-[16px] text-[#747686]">{{ jobCode(job) }} · {{ statusText(job.status) }} · {{ formatDate(job.createdAt) }}</p>
              <div class="mt-3 flex flex-wrap gap-2">
                <span v-for="tag in skillNames(job).slice(0, 4)" :key="tag" class="rounded bg-[#d9e3f6] px-2 py-1 text-[12px] leading-[18px] text-[#434655]">{{ tag }}</span>
              </div>
            </button>
          </template>
        </div>
      </section>

      <main v-if="selectedJob" class="custom-scrollbar flex-1 space-y-4 overflow-y-auto pr-1">
        <section class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
          <div class="mb-6 flex flex-wrap items-start justify-between gap-4">
            <div>
              <p class="text-[12px] font-medium text-[#0037b0]">{{ jobCode(selectedJob) }} · {{ formatDate(selectedJob.createdAt) }}</p>
              <h2 class="mt-1 text-[24px] font-semibold leading-8">{{ selectedJob.title }}</h2>
              <p class="mt-1 text-[14px] leading-[22px] text-[#434655]">{{ selectedJob.city || '未填写城市' }} · {{ selectedJob.department || '未填写部门' }}</p>
            </div>
            <div class="flex gap-3">
              <button v-if="selectedJob.localDraft" class="inline-flex items-center gap-2 rounded-lg border border-[#ffdad6] bg-white px-4 py-2 text-[14px] font-semibold text-[#ba1a1a] transition hover:bg-[#fff8f7]" @click="deleteDraftJob">
                <Trash2 class="h-4 w-4" />删除草稿
              </button>
              <button v-if="!selectedJob.localDraft" class="rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] text-[#121c2a] transition hover:bg-[#eff4ff]" @click="viewGraph(selectedJob)">查看图谱</button>
              <button v-if="!selectedJob.localDraft" class="rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] text-[#121c2a] transition hover:bg-[#eff4ff]" @click="recommendCandidates(selectedJob)">推荐候选人</button>
              <button v-if="!selectedJob.localDraft" class="rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] text-[#121c2a] transition hover:bg-[#eff4ff] disabled:cursor-wait disabled:opacity-60" :disabled="actionLoading" @click="toggleJobStatus">{{ statusButtonText(selectedJob) }}</button>
              <button v-if="!selectedJob.localDraft && isClosedJob(selectedJob)" class="inline-flex items-center gap-2 rounded-lg border border-[#ffdad6] bg-white px-4 py-2 text-[14px] font-semibold text-[#ba1a1a] transition hover:bg-[#fff8f7] disabled:cursor-wait disabled:opacity-60" :disabled="actionLoading" @click="deleteClosedJob">
                <Trash2 class="h-4 w-4" />删除职位
              </button>
              <button class="inline-flex items-center gap-2 rounded-lg bg-[#0037b0] px-4 py-2 text-[14px] font-medium text-white shadow-sm transition hover:bg-[#0039b5] disabled:cursor-wait disabled:opacity-60" :disabled="actionLoading" @click="saveJob">
                <LoaderCircle v-if="actionLoading" class="h-4 w-4 animate-spin" />
                <Save v-else class="h-4 w-4" />{{ v2Dirty ? '保存全部修改' : '保存修改' }}
              </button>
              <button class="inline-flex items-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] text-[#121c2a] transition hover:bg-[#eff4ff]" @click="loadJobs(selectedJob.jobId || selectedJob.id)">
                <RefreshCw class="h-4 w-4" />刷新
              </button>
            </div>
          </div>

          <div class="mb-6 grid gap-4 md:grid-cols-4">
            <div v-for="item in jobStats" :key="item.label" class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
              <p class="text-[12px] text-[#434655]">{{ item.label }}</p>
              <p class="mt-2 text-[24px] font-bold leading-8 text-[#0037b0]">{{ item.value }}</p>
            </div>
          </div>

          <div class="grid grid-cols-1 gap-4 md:grid-cols-4">
            <label class="space-y-1 md:col-span-2"><span class="text-[12px] text-[#585f6c]">职位名称</span><input v-model="selectedJob.title" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" /></label>
            <label class="space-y-1"><span class="text-[12px] text-[#585f6c]">薪资下限</span><input v-model.number="selectedJob.salaryMin" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" type="number" /></label>
            <label class="space-y-1"><span class="text-[12px] text-[#585f6c]">薪资上限</span><input v-model.number="selectedJob.salaryMax" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" type="number" /></label>
            <label class="space-y-1"><span class="text-[12px] text-[#585f6c]">工作地点</span><input v-model="selectedJob.city" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" /></label>
            <label class="space-y-1"><span class="text-[12px] text-[#585f6c]">所属部门</span><input v-model="selectedJob.department" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" /></label>
            <label class="space-y-1">
              <span class="text-[12px] text-[#585f6c]">学历要求</span>
              <ElSelect v-model="selectedJob.educationRequirement" class="position-education-select w-full" :empty-values="[null, undefined]" popper-class="position-education-select-popper" placeholder="请选择学历要求">
                <ElOption v-for="option in educationSelectOptions" :key="option.value" :label="option.label" :value="option.value" />
              </ElSelect>
            </label>
            <label class="space-y-1"><span class="text-[12px] text-[#585f6c]">经验要求(年)</span><input v-model.number="selectedJob.workYearsRequirement" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-2 text-[14px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" type="number" /></label>
          </div>
          <p v-if="v2Dirty" class="mt-4 text-[12px] font-medium text-[#0037b0]">岗位标准或权重有未保存修改，点击上方“保存全部修改”统一提交。</p>
          <p v-if="actionError" class="mt-4 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-semibold text-[#ba1a1a]">{{ actionError }}</p>
        </section>

        <JobV2ConfigurationPanel v-if="!selectedJob.localDraft" ref="v2PanelRef" :job-id="selectedJob.jobId || selectedJob.id" @configuration-change="handleV2ConfigurationChange" />

        <section class="rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-sm">
          <div class="mb-4 flex flex-wrap items-center justify-between gap-3">
            <div class="flex items-center gap-2"><FileText class="h-5 w-5 text-[#0037b0]" /><h3 class="text-[20px] font-semibold leading-7">职位描述 (JD)</h3></div>
            <div class="flex flex-wrap gap-3">
              <input ref="jdFileInput" accept=".pdf,.docx" class="hidden" type="file" @change="handleSelectedJd" />
              <button class="inline-flex items-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] font-medium text-[#121c2a] shadow-sm transition hover:bg-[#eff4ff] disabled:cursor-wait disabled:opacity-60" :disabled="jdBusy" @click="openJdFilePicker">
                <LoaderCircle v-if="jdBusy" class="h-4 w-4 animate-spin" />
                <UploadCloud v-else class="h-4 w-4" />上传 JD 并解析
              </button>
              <button class="inline-flex -translate-y-0 items-center gap-2 rounded-lg bg-gradient-to-r from-[#2563eb] to-[#4f46e5] px-4 py-2 text-[14px] font-medium text-white shadow-md transition hover:-translate-y-0.5 hover:shadow-lg" @click="polishJd"><Sparkles class="h-4 w-4" />AI 一键润色并提取标签</button>
            </div>
          </div>

          <div
            class="mb-4 rounded-lg border border-dashed border-[#c4c5d7] bg-[#f8f9ff] px-4 py-3 text-[13px] leading-5 text-[#434655] transition hover:border-[#0037b0] hover:bg-[#eff4ff]"
            @dragover.prevent
            @drop.prevent="handleJdDrop"
          >
            <div class="flex flex-wrap items-center justify-between gap-3">
              <span>{{ latestJdDocument?.fileName || '可拖拽 PDF / DOCX 格式的 JD 到这里上传解析' }}</span>
              <span :class="jdActionError || jdStatusValue === 'FAILED' ? 'font-semibold text-[#ba1a1a]' : 'text-[#0037b0]'">{{ jdProgressHint }}</span>
            </div>
            <div v-if="jdBusy || jdProgress || jdStatusValue === 'FAILED'" class="mt-3">
              <div class="mb-1 flex items-center justify-between text-[12px]">
                <span class="font-semibold">{{ jdProgressTitle }}</span>
                <span class="font-mono font-bold">{{ jdStatusProgress }}%</span>
              </div>
              <div class="h-2 overflow-hidden rounded-full bg-[#d9e3f6]">
                <div class="h-2 rounded-full transition-all duration-500" :class="jdActionError || jdStatusValue === 'FAILED' ? 'bg-[#ba1a1a]' : 'bg-[#0037b0]'" :style="{ width: `${jdStatusProgress}%` }" />
              </div>
            </div>
            <p v-if="jdActionError || jdStatusValue === 'FAILED'" class="mt-3 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-3 py-2 text-[13px] font-semibold text-[#ba1a1a]">请求失败</p>
            <p v-else-if="jdActionMessage" class="mt-3 rounded-lg border border-[#b8e6ca] bg-[#f0fff4] px-3 py-2 text-[13px] font-semibold text-[#15803d]">{{ jdActionMessage }}</p>
          </div>

          <div class="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_300px]">
            <div class="min-w-0 space-y-3">
              <textarea v-model="selectedJob.jobDescription" class="h-[180px] w-full resize-y rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-4 text-[14px] leading-[24px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="职位描述" />
              <textarea v-model="selectedJob.requirements" class="h-[120px] w-full resize-y rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-4 text-[14px] leading-[24px] outline-none focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="任职要求" />
            </div>
            <aside class="relative flex max-h-[315px] min-h-[315px] flex-col overflow-hidden rounded-lg border border-[#c4c5d7] bg-[#eff4ff] p-4">
              <div class="relative z-10 mb-4 flex items-center gap-2"><Bot class="h-5 w-5 text-[#0037b0]" /><h4 class="text-[16px] font-semibold">AI 提取岗位画像</h4></div>
              <div class="relative z-10 flex-1 space-y-4 overflow-y-auto">
                <div>
                  <h5 class="mb-2 text-[12px] font-medium text-[#585f6c]">硬门槛</h5>
                  <div v-if="hardRequirements.length" class="flex flex-wrap gap-2"><span v-for="tag in hardRequirements" :key="tag" class="rounded border border-red-200 bg-red-50 px-2.5 py-1 text-[12px] text-red-700">{{ tag }}</span></div>
                  <p v-else class="text-[12px] text-[#747686]">暂无</p>
                </div>
                <div>
                  <h5 class="mb-2 text-[12px] font-medium text-[#585f6c]">核心要求</h5>
                  <div v-if="coreRequirements.length" class="flex flex-wrap gap-2"><span v-for="tag in coreRequirements" :key="tag" class="rounded border border-blue-200 bg-blue-50 px-2.5 py-1 text-[12px] text-blue-700">{{ tag }}</span></div>
                  <p v-else class="text-[12px] text-[#747686]">暂无</p>
                </div>
                <div>
                  <h5 class="mb-2 text-[12px] font-medium text-[#585f6c]">普通要求</h5>
                  <div v-if="normalRequirements.length" class="flex flex-wrap gap-2"><span v-for="tag in normalRequirements" :key="tag" class="rounded border border-slate-200 bg-white px-2.5 py-1 text-[12px] text-slate-700">{{ tag }}</span></div>
                  <p v-else class="text-[12px] text-[#747686]">暂无</p>
                </div>
                <div>
                  <h5 class="mb-2 text-[12px] font-medium text-[#585f6c]">加分要求</h5>
                  <div v-if="bonusRequirements.length" class="flex flex-wrap gap-2"><span v-for="tag in bonusRequirements" :key="tag" class="rounded border border-amber-200 bg-amber-50 px-2.5 py-1 text-[12px] text-amber-700">{{ tag }}</span></div>
                  <p v-else class="text-[12px] text-[#747686]">暂无</p>
                </div>
                <div class="rounded-lg bg-white p-3 text-[12px] leading-[20px] text-[#434655]">
                  <CheckCircle2 v-if="selectedJob.documentId" class="mb-2 h-4 w-4 text-[#16a34a]" />
                  <AlertCircle v-else class="mb-2 h-4 w-4 text-[#0037b0]" />
                  {{ selectedJob.documentId ? '该职位由 JD 解析生成，岗位标准以 V2 配置为准。' : '保存职位后请在岗位标准面板确认 V2 要求与权重。' }}
                </div>
              </div>
            </aside>
          </div>
        </section>
        <p v-if="notice" class="rounded-lg bg-[#dcfce7] px-4 py-3 text-[14px] font-medium text-[#15803d]">{{ notice }}</p>
      </main>

      <main v-else class="grid flex-1 place-items-center rounded-xl border border-[#c4c5d7] bg-white text-center shadow-sm">
        <div>
          <AlertCircle class="mx-auto mb-3 h-8 w-8 text-[#0037b0]" />
          <p class="text-[16px] font-semibold text-[#121c2a]">{{ listError ? '请求失败' : '暂无职位' }}</p>
          <button v-if="!listError" class="mt-4 inline-flex items-center gap-2 rounded-lg bg-[#0037b0] px-4 py-2 text-[14px] font-medium text-white" @click="createJob"><Plus class="h-4 w-4" />新建职位</button>
        </div>
      </main>
    </div>

    <ElDialog
      v-model="deleteConfirmVisible"
      align-center
      width="min(480px, calc(100vw - 32px))"
      :before-close="handleDeleteConfirmBeforeClose"
      :close-on-click-modal="!deleteConfirmLoading"
      :close-on-press-escape="!deleteConfirmLoading"
      destroy-on-close
    >
      <template #header>
        <div class="flex items-start gap-3">
          <div class="grid h-10 w-10 shrink-0 place-items-center rounded-lg border border-[#ffdad6] bg-[#fff8f7] text-[#ba1a1a]">
            <Trash2 class="h-5 w-5" />
          </div>
          <div class="min-w-0">
            <h3 class="text-[18px] font-bold leading-6 text-[#121c2a]">{{ deleteConfirmCopy.title }}</h3>
            <p class="mt-1 text-[13px] leading-5 text-[#585f6c]">{{ deleteConfirmCopy.description }}</p>
          </div>
        </div>
      </template>

      <div class="space-y-4">
        <div class="rounded-xl border border-[#d9e3f6] bg-[#f8f9ff] p-4">
          <p class="text-[12px] font-semibold text-[#585f6c]">即将删除</p>
          <p class="mt-1 truncate text-[16px] font-bold leading-6 text-[#121c2a]">{{ deleteConfirmTarget?.title || '-' }}</p>
          <div class="mt-3 inline-flex max-w-full items-center rounded-md bg-white px-2.5 py-1 text-[12px] font-semibold text-[#0037b0] ring-1 ring-[#d9e3f6]">
            {{ deleteConfirmTarget?.code || '-' }}
          </div>
        </div>

        <div class="rounded-xl border border-[#ffdad6] bg-[#fff8f7] px-4 py-3">
          <p class="text-[13px] font-semibold leading-5 text-[#ba1a1a]">{{ deleteConfirmCopy.detail }}</p>
        </div>
      </div>

      <template #footer>
        <div class="flex items-center justify-end gap-3">
          <button class="rounded-lg border border-[#c4c5d7] bg-white px-5 py-2.5 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff] disabled:cursor-wait disabled:opacity-60" :disabled="deleteConfirmLoading" type="button" @click="closeDeleteConfirm">取消</button>
          <button class="inline-flex items-center gap-2 rounded-lg bg-[#ba1a1a] px-5 py-2.5 text-[14px] font-semibold text-white shadow-sm transition hover:bg-[#9f1111] disabled:cursor-wait disabled:opacity-60" :disabled="deleteConfirmLoading" type="button" @click="confirmDeleteJob">
            <LoaderCircle v-if="deleteConfirmLoading" class="h-4 w-4 animate-spin" />
            <Trash2 v-else class="h-4 w-4" />
            {{ deleteConfirmLoading ? '删除中' : deleteConfirmCopy.confirmText }}
          </button>
        </div>
      </template>
    </ElDialog>

    <ElDialog v-model="polishDialogVisible" align-center width="min(760px, calc(100vw - 32px))" :before-close="handlePolishDialogBeforeClose" :close-on-click-modal="!polishParsing" :close-on-press-escape="!polishParsing" @closed="resetPolishProgress">
      <template #header>
        <div class="flex items-start gap-3">
          <div class="grid h-10 w-10 place-items-center rounded-lg bg-[#eff4ff] text-[#0037b0]">
            <Sparkles class="h-5 w-5" />
          </div>
          <div>
            <h3 class="text-[18px] font-bold leading-6 text-[#121c2a]">AI 解析 JD 文本</h3>
            <p class="mt-1 text-[13px] leading-5 text-[#585f6c]">粘贴岗位描述，系统会提取职位名称、部门、地点、薪资、要求和技能标签。</p>
          </div>
        </div>
      </template>

      <div class="space-y-4">
        <div class="rounded-xl border border-[#d9e3f6] bg-[#f8f9ff] p-4">
          <div class="mb-3 flex items-center justify-between gap-3">
            <label class="text-[14px] font-semibold text-[#121c2a]">JD 原文</label>
            <span class="font-mono text-[12px] text-[#747686]">{{ polishText.trim().length }} 字</span>
          </div>
          <textarea
            v-model="polishText"
            class="h-[300px] w-full resize-none rounded-lg border border-[#c4c5d7] bg-white p-4 text-[14px] leading-6 text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15"
            placeholder="请粘贴 JD 文本，例如岗位职责、任职要求、技能要求、薪资范围等。未出现的字段不会被填充。"
          />
          <p class="mt-3 text-[12px] leading-5 text-[#585f6c]">解析结果只会先填入当前表单，不会自动保存到后端。</p>
        </div>

        <div v-if="showPolishProgress" class="rounded-xl border border-[#d9e3f6] bg-white p-4">
          <div class="mb-2 flex items-center justify-between gap-3">
            <span class="min-w-0 truncate text-[13px] font-semibold leading-5 text-[#121c2a]">{{ polishProgressTitle }}</span>
            <span class="shrink-0 font-mono text-[13px] font-bold leading-5" :class="polishError ? 'text-[#ba1a1a]' : 'text-[#0037b0]'">{{ polishStatusProgress }}%</span>
          </div>
          <div class="h-2 w-full overflow-hidden rounded-full bg-[#d9e3f6]">
            <div
              class="relative h-2 overflow-hidden rounded-full transition-all duration-500"
              :class="polishError ? 'bg-[#ba1a1a]' : 'bg-[#0037b0]'"
              :style="{ width: `${polishStatusProgress}%` }"
            >
              <div v-if="polishParsing" class="absolute inset-0 -translate-x-full animate-[polish-shimmer_2s_infinite] bg-gradient-to-r from-transparent via-white/30 to-transparent" />
            </div>
          </div>
          <p class="mt-2 text-[12px] leading-[18px]" :class="polishError ? 'text-[#ba1a1a]' : 'text-[#434655]'">{{ polishProgressHint }}</p>
        </div>

        <div v-if="polishError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-semibold text-[#ba1a1a]">请求失败</div>
      </div>

      <template #footer>
        <div class="flex items-center justify-end gap-3">
          <button class="rounded-lg border border-[#c4c5d7] bg-white px-5 py-2.5 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff]" type="button" @click="closePolishDialog">{{ polishParsing ? '取消解析' : '取消' }}</button>
          <button class="inline-flex items-center gap-2 rounded-lg bg-[#0037b0] px-5 py-2.5 text-[14px] font-semibold text-white shadow-sm transition hover:bg-[#0039b5] disabled:cursor-not-allowed disabled:opacity-60" :disabled="!canParsePolishText" type="button" @click="parsePolishText">
            <LoaderCircle v-if="polishParsing" class="h-4 w-4 animate-spin" />
            <Sparkles v-else class="h-4 w-4" />
            {{ polishParsing ? '解析中' : '开始解析并填充' }}
          </button>
        </div>
      </template>
    </ElDialog>
  </div>
</template>

<style scoped>
.position-education-select :deep(.el-select__wrapper) {
  min-height: 42px;
  border-radius: 8px;
  background: #f8f9ff;
  box-shadow: 0 0 0 1px #c4c5d7 inset;
  transition: background-color 160ms ease, box-shadow 160ms ease;
}

.position-education-select :deep(.el-select__wrapper:hover) {
  background: #ffffff;
  box-shadow: 0 0 0 1px #7d9dde inset, 0 2px 7px rgba(0, 55, 176, 0.08);
}

.position-education-select :deep(.el-select__wrapper.is-focused) {
  background: #ffffff;
  box-shadow: 0 0 0 2px #246bfd inset, 0 0 0 3px rgba(36, 107, 253, 0.12);
}

:global(.position-education-select-popper.el-popper) {
  overflow: hidden;
  border: 1px solid #d3deef;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 14px 34px rgba(37, 52, 78, 0.14), 0 3px 8px rgba(37, 52, 78, 0.08);
}

:global(.position-education-select-popper .el-select-dropdown__list) {
  padding: 6px;
}

:global(.position-education-select-popper .el-select-dropdown__item) {
  height: 38px;
  margin: 2px 0;
  padding: 0 12px;
  border-radius: 6px;
  color: #434655;
  font-size: 13px;
  font-weight: 500;
  line-height: 38px;
}

:global(.position-education-select-popper .el-select-dropdown__item:hover),
:global(.position-education-select-popper .el-select-dropdown__item.is-hovering) {
  color: #174ea6;
  background: #f1f5fc;
}

:global(.position-education-select-popper .el-select-dropdown__item.is-selected) {
  color: #174ea6;
  background: #eaf2ff;
  font-weight: 700;
}

:global(.position-education-select-popper .el-popper__arrow) {
  display: none;
}

@keyframes polish-shimmer {
  100% {
    transform: translateX(100%);
  }
}
</style>

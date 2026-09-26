<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  AlertCircle,
  Award,
  BadgeCheck,
  CheckCircle2,
  Cpu,
  FileText,
  FolderKanban,
  GraduationCap,
  History,
  Languages,
  Link2,
  LoaderCircle,
  Mail,
  MapPin,
  RefreshCw,
  Rocket,
  ShieldCheck,
  Smartphone,
  Sparkles,
  UploadCloud,
  X,
  Zap
} from 'lucide-vue-next'
import { resumeApi, type ResumeDocument } from '@/services/api/resumeApi'
import { profileApi } from '@/services/api/profileApi'
import { PARSE_POLL_TIMEOUT_MS } from '@/config/timeouts'
import { notifyResumeUpdated } from '@/services/resumeEvents'
import { useAuthStore } from '@/stores/auth'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'
import type { ResumeExperience, ResumeProfile, ResumeSkill } from '@/types/resume'

type ResumeOwnerType = 'SELF' | 'SAMPLE'

const router = useRouter()
const auth = useAuthStore()
const fileInput = ref<HTMLInputElement | null>(null)
const resume = ref<ResumeProfile | null>(null)
const resumes = ref<ResumeProfile[]>([])
const selectedResumeId = ref<string>('')
const selectedResume = computed(() => resumes.value.find((item) => String(item.resumeId) === selectedResumeId.value) || resume.value)
const latestDocument = ref<ResumeDocument | null>(null)
const loadingResume = ref(false)
const loadingDocuments = ref(false)
const uploading = ref(false)
const parsing = ref(false)
const cancelling = ref(false)
const ownerUpdatingId = ref('')
const ownerUpdatingType = ref<ResumeOwnerType | ''>('')
const deleteDialogOpen = ref(false)
const deletingResume = ref(false)
const resumePendingDelete = ref<ResumeProfile | null>(null)
const deleteError = ref('')
const resumeError = ref('')
const documentError = ref('')
const actionError = ref('')
const actionMessage = ref('')
const parseEnabled = ref(true)
const parseProgress = ref(0)
let parsePollToken = 0
let cancelRequestedDocumentId: string | null = null
const PARSE_POLL_INTERVAL_MS = 1500
const POLL_CANCELLED = 'POLL_CANCELLED'
const RESUME_LIMIT = 3
const resumeLimitMessage = `最多只能保留 ${RESUME_LIMIT} 份简历，请删除一份后再上传`

const initialLoading = computed(() => loadingResume.value && !resume.value && !resumeError.value)
const busy = computed(() => uploading.value || parsing.value || cancelling.value)
const canUploadResume = computed(() => resumes.value.length < RESUME_LIMIT)
const skills = computed(() => selectedResume.value?.skills || [])
const resumeEntries = computed(() => selectedResume.value?.experiences || [])
const experiences = computed(() => resumeEntries.value.filter((item) => ['WORK', 'LEGACY'].includes(resumeEntryType(item))))
const projects = computed(() => resumeEntries.value.filter((item) => resumeEntryType(item) === 'PROJECT'))
const educationEntries = computed(() => resumeEntries.value.filter((item) => resumeEntryType(item) === 'EDUCATION'))
const highlightEntries = computed(() => resumeEntries.value.filter((item) => ['CERTIFICATE', 'AWARD', 'LANGUAGE', 'PORTFOLIO'].includes(resumeEntryType(item))))
const profileSummary = computed(() => resumeEntries.value.find((item) => resumeEntryType(item) === 'SUMMARY')?.summary || '')
const statusValue = computed(() => (latestDocument.value?.status || selectedResume.value?.parseStatus || '').toUpperCase())
const hasResumeProfile = computed(() => Boolean(selectedResume.value?.resumeId || selectedResume.value?.documentId || selectedResume.value?.name || skills.value.length || experiences.value.length))
const hasParsedResume = computed(() => hasResumeProfile.value || statusValue.value === 'PARSED')
const latestDocumentId = computed(() => latestDocument.value?.documentId || selectedResume.value?.documentId)
const backendProgress = computed(() => normalizeProgress(latestDocument.value?.parseProgress))
const backendParseMessage = computed(() => latestDocument.value?.parseMessage || '')
const canCancelParsing = computed(() => Boolean(latestDocumentId.value) && !uploading.value && (parsing.value || statusValue.value === 'PARSING'))
const parseDisabledMessage = '请先在个人中心开启简历结构化解析授权'
const parsedFieldCount = computed(() => {
  if (!selectedResume.value) return 0
  const filledFields = [
    selectedResume.value.name,
    selectedResume.value.phone,
    selectedResume.value.email,
    selectedResume.value.currentCity,
    selectedResume.value.expectedCity || selectedResume.value.targetCity,
    selectedResume.value.educationLevel,
    selectedResume.value.major,
    selectedResume.value.expectedPosition || selectedResume.value.targetRole
  ].filter(Boolean).length
  return filledFields + skills.value.length + resumeEntries.value.length
})

const statusText = computed(() => {
  if (loadingDocuments.value) return '加载中'
  if (cancelling.value) return '正在取消解析'
  if (documentError.value || actionError.value || statusValue.value === 'FAILED') return '请求失败'
  if (parsing.value) return 'AI 正在解析简历'
  if (!latestDocument.value && !resume.value) return '未上传'
  if (statusValue.value === 'PARSING') return 'AI 正在解析简历'
  if (statusValue.value === 'UPLOADED') return '已上传，等待解析'
  if (statusValue.value === 'PARSED' || resume.value) return '简历解析已完成'
  return latestDocument.value?.status || '等待解析'
})

const statusProgress = computed(() => {
  if (statusValue.value === 'FAILED' || actionError.value) return 100
  if (uploading.value) return Math.max(parseProgress.value, 8)
  if (cancelling.value) return Math.max(parseProgress.value, backendProgress.value ?? 12)
  if (parsing.value || statusValue.value === 'PARSING') return Math.max(parseProgress.value, backendProgress.value ?? 12)
  if (statusValue.value === 'UPLOADED') return 0
  if (statusValue.value === 'PARSED' || resume.value) return 100
  return backendProgress.value ?? 0
})

const showParseProgress = computed(() => {
  return busy.value || parseProgress.value > 0 || statusValue.value === 'PARSING' || statusValue.value === 'FAILED'
})

const progressTitle = computed(() => {
  if (uploading.value) return '正在上传简历'
  if (cancelling.value) return '正在取消解析'
  if (parsing.value || statusValue.value === 'PARSING') return 'AI 正在解析简历'
  if (actionError.value || statusValue.value === 'FAILED') return '解析失败'
  if (statusValue.value === 'UPLOADED') return '已上传，等待解析'
  if (statusProgress.value === 100 && (statusValue.value === 'PARSED' || resume.value)) return '解析完成'
  return '解析进度'
})

const progressHint = computed(() => {
  if (uploading.value) return '文件正在上传到后端，请保持页面打开'
  if (cancelling.value) return '正在取消解析任务'
  if (backendParseMessage.value && !actionError.value && statusValue.value !== 'FAILED') return backendParseMessage.value
  if (parsing.value) return '正在调用 AI 模块抽取信息，通常需要 20-60 秒'
  if (actionError.value) return actionError.value
  if (statusValue.value === 'FAILED') return '请求失败'
  if (statusProgress.value === 100 && (statusValue.value === 'PARSED' || resume.value)) return '已生成能力档案'
  return '等待 AI 解析服务返回结果'
})

const statusToneClass = computed(() => {
  if (documentError.value || actionError.value || statusValue.value === 'FAILED') return 'border-[#ffdad6] bg-[#fff8f7] text-[#ba1a1a]'
  if (statusValue.value === 'UPLOADED' || statusValue.value === 'PARSING' || cancelling.value) return 'border-[#c4c5d7]/50 bg-[#f8f9ff] text-[#0037b0]'
  if (statusValue.value === 'PARSED' || resume.value) return 'border-[#b8e6ca] bg-[#f0fff4] text-[#16A34A]'
  return 'border-[#c4c5d7]/50 bg-[#f8f9ff] text-[#0037b0]'
})

const recentParseTime = computed(() => {
  if (documentError.value) return '请求失败'
  const value = latestDocument.value?.parsedAt || latestDocument.value?.createdAt || selectedResume.value?.updatedAt
  return formatDateTime(value)
})

const profileDisplayName = computed(() => auth.user?.displayName?.trim() || '')
const displayName = computed(() => profileDisplayName.value || selectedResume.value?.name || auth.user?.username || '未解析姓名')
const avatarText = computed(() => displayName.value.slice(0, 1))
const resumeAvatarUrl = computed(() => auth.user?.avatarUrl || '')
const targetRole = computed(() => selectedResume.value?.expectedPosition || selectedResume.value?.targetRole || '未填写意向岗位')
const targetCity = computed(() => selectedResume.value?.expectedCity || selectedResume.value?.targetCity || selectedResume.value?.currentCity || '-')
const educationText = computed(() => [selectedResume.value?.educationLevel, selectedResume.value?.major].filter(Boolean).join(' / '))
const profileCompletion = computed(() => {
  const current = selectedResume.value
  if (!current) return 0

  const types = new Set(resumeEntries.value.map(resumeEntryType))
  let score = 0
  if (current.name || profileDisplayName.value) score += 6
  if (current.phone) score += 5
  if (current.email) score += 5
  if (current.currentCity) score += 4
  if (current.expectedPosition || current.targetRole) score += 6
  if (current.expectedCity || current.targetCity) score += 4
  if (types.has('PREFERENCE')) score += 5
  if (current.educationLevel || current.major || types.has('EDUCATION')) score += 12
  if (current.workYears != null || current.workMonths != null || types.has('WORK') || types.has('LEGACY')) score += 12
  if (types.has('PROJECT')) score += 12
  if (skills.value.length) score += 12
  if (types.has('SUMMARY')) score += 7
  if (types.has('CERTIFICATE') || types.has('AWARD')) score += 5
  if (types.has('LANGUAGE') || types.has('PORTFOLIO')) score += 5
  return Math.min(100, score)
})

async function loadResume() {
  loadingResume.value = true
  resumeError.value = ''
  try {
    resumes.value = await resumeApi.getMyResumes()
    const selected = selectedResumeId.value ? resumes.value.find((item) => String(item.resumeId) === selectedResumeId.value) : null
    resume.value = selected || resumes.value.find((item) => item.isDefault) || resumes.value[0] || null
    selectedResumeId.value = resume.value?.resumeId ? String(resume.value.resumeId) : ''
  } catch (error) {
    resumes.value = []
    resume.value = null
    selectedResumeId.value = ''
    if (!isNoParsedResume(error)) {
      resumeError.value = '请求失败'
    }
  } finally {
    loadingResume.value = false
  }
}

async function loadDocuments() {
  loadingDocuments.value = true
  documentError.value = ''
  try {
    const page = await resumeApi.getMyDocuments({ pageNum: 1, pageSize: 10 })
    latestDocument.value = page.records.find((item) => item.documentType === 'RESUME') || page.records[0] || null
  } catch {
    latestDocument.value = null
    documentError.value = '请求失败'
  } finally {
    loadingDocuments.value = false
  }
}

async function refreshAll() {
  await Promise.all([loadResume(), loadDocuments(), loadParsePermission()])
  if (latestDocument.value) syncProgressFromDocument(latestDocument.value)
  if (statusValue.value === 'PARSING' && latestDocumentId.value) {
    void continueParsePolling(latestDocumentId.value)
    return
  }
  if (!resume.value && latestDocument.value?.status === 'PARSED') {
    await loadResume()
  }
  if (hasParsedResume.value) {
    actionError.value = ''
    documentError.value = ''
    completeParseProgress()
  }
}

function openFilePicker() {
  if (!canUploadResume.value) {
    actionError.value = resumeLimitMessage
    return
  }
  if (!parseEnabled.value) {
    actionError.value = parseDisabledMessage
    return
  }
  if (!busy.value) fileInput.value?.click()
}

async function handleSelectedFile(event: Event) {
  const target = event.target as HTMLInputElement
  await uploadFile(target.files?.[0])
  target.value = ''
}

async function handleDrop(event: DragEvent) {
  await uploadFile(event.dataTransfer?.files?.[0])
}

async function uploadFile(file?: File) {
  actionError.value = ''
  actionMessage.value = ''
  resetParseProgress()
  if (!canUploadResume.value) {
    actionError.value = resumeLimitMessage
    return
  }
  if (!parseEnabled.value) {
    actionError.value = parseDisabledMessage
    return
  }
  if (!file) return
  if (!isAllowedFile(file)) {
    actionError.value = '仅支持 PDF、DOCX 文件'
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    actionError.value = '文件不能超过 10MB'
    return
  }

  uploading.value = true
  advanceParseProgress(8)
  let uploaded: ResumeDocument
  try {
    uploaded = await resumeApi.uploadResume(file)
    notifyResumeUpdated('UPLOADED')
    syncProgressFromDocument(uploaded, 18)
    actionMessage.value = '上传成功，正在解析'
  } catch (error) {
    actionError.value = resumeActionErrorMessage(error)
    failParseProgress()
    return
  } finally {
    uploading.value = false
  }

  await parseDocumentById(uploaded.documentId)
}

async function parseLatestDocument() {
  if (!latestDocumentId.value || busy.value) return
  actionError.value = ''
  actionMessage.value = ''
  await parseDocumentById(latestDocumentId.value)
}

async function parseDocumentById(documentId: number | string) {
  if (!parseEnabled.value) {
    actionError.value = parseDisabledMessage
    return
  }
  resetParseProgress()
  cancelRequestedDocumentId = null
  parsing.value = true
  advanceParseProgress(Math.max(parseProgress.value, 18))
  try {
    const started = await resumeApi.parseDocument(documentId)
    notifyResumeUpdated('PARSING')
    if (cancelRequestedDocumentId === String(documentId)) throw new Error(POLL_CANCELLED)
    syncProgressFromDocument(started, 18)
    actionMessage.value = '解析任务已启动'
    actionError.value = ''
    const completed = await pollParseUntilDone(documentId)
    if ((completed.status || '').toUpperCase() !== 'PARSED') throw new Error('请求失败')
    actionMessage.value = '解析完成'
    actionError.value = ''
    completeParseProgress()
    await Promise.all([loadResume(), loadDocuments()])
  } catch (error) {
    if (isPollCancelled(error)) {
      actionError.value = ''
      actionMessage.value = ''
      return
    }
    actionError.value = resumeActionErrorMessage(error)
    failParseProgress()
  } finally {
    parsing.value = false
  }
}

async function continueParsePolling(documentId: number | string) {
  if (parsing.value) return
  parsing.value = true
  notifyResumeUpdated('PARSING')
  actionError.value = ''
  try {
    const completed = await pollParseUntilDone(documentId)
    if ((completed.status || '').toUpperCase() !== 'PARSED') throw new Error('请求失败')
    actionMessage.value = '解析完成'
    completeParseProgress()
    await Promise.all([loadResume(), loadDocuments()])
  } catch (error) {
    if (isPollCancelled(error)) {
      actionError.value = ''
      actionMessage.value = ''
      return
    }
    actionError.value = resumeActionErrorMessage(error)
    failParseProgress()
  } finally {
    parsing.value = false
  }
}

async function pollParseUntilDone(documentId: number | string) {
  const token = ++parsePollToken
  const startedAt = Date.now()
  while (token === parsePollToken) {
    if (cancelRequestedDocumentId === String(documentId)) throw new Error(POLL_CANCELLED)
    const current = await resumeApi.getDocumentStatus(documentId)
    syncProgressFromDocument(current)
    const status = (current.status || '').toUpperCase()
    if (status === 'PARSED') {
      notifyResumeUpdated('PARSED')
      return current
    }
    if (status === 'FAILED') {
      notifyResumeUpdated('FAILED')
      throw new Error(current.parseError || '请求失败')
    }
    if (status === 'UPLOADED') throw new Error(POLL_CANCELLED)
    if (Date.now() - startedAt > PARSE_POLL_TIMEOUT_MS) throw new Error('请求失败')
    await delay(PARSE_POLL_INTERVAL_MS)
  }
  throw new Error(POLL_CANCELLED)
}

async function cancelParsing() {
  if (!latestDocumentId.value || cancelling.value) return
  const documentId = latestDocumentId.value
  cancelling.value = true
  actionError.value = ''
  actionMessage.value = ''
  try {
    resetParseProgress()
    const cancelled = await resumeApi.cancelParseDocument(documentId)
    cancelRequestedDocumentId = String(documentId)
    parsePollToken += 1
    syncProgressFromDocument(cancelled, 0)
    notifyResumeUpdated('UPLOADED')
    resetParseProgress()
    actionMessage.value = ''
    parsing.value = false
  } catch (error) {
    actionError.value = resumeActionErrorMessage(error)
    failParseProgress()
  } finally {
    cancelling.value = false
  }
}

async function viewGraph(item: ResumeProfile) {
  if (!item.resumeId) return
  await router.push({ path: '/personal/competencies', query: { resumeId: String(item.resumeId) } })
}

async function setDefaultResume(item: ResumeProfile) {
  if (!item.resumeId || item.isDefault || isSampleResume(item)) return
  actionError.value = ''
  try {
    await resumeApi.setDefaultResume(item.resumeId)
    await loadResume()
    actionMessage.value = '已设为默认简历'
  } catch (error) {
    actionError.value = resumeActionErrorMessage(error)
  }
}

async function setResumeOwnerType(item: ResumeProfile, ownerType: ResumeOwnerType) {
  if (!item.resumeId || resumeOwnerType(item) === ownerType || ownerUpdatingId.value) return
  ownerUpdatingId.value = String(item.resumeId)
  ownerUpdatingType.value = ownerType
  actionError.value = ''
  actionMessage.value = ''
  try {
    await resumeApi.updateResumeOwnerType(item.resumeId, ownerType)
    await loadResume()
    actionMessage.value = ownerType === 'SELF' ? '已标记为我的简历，并同步个人信息' : '已标记为样例简历'
  } catch (error) {
    actionError.value = resumeActionErrorMessage(error)
  } finally {
    ownerUpdatingId.value = ''
    ownerUpdatingType.value = ''
  }
}

function openDeleteDialog(item: ResumeProfile) {
  if (!item.resumeId) return
  resumePendingDelete.value = item
  deleteError.value = ''
  deleteDialogOpen.value = true
}

function closeDeleteDialog() {
  if (deletingResume.value) return
  deleteDialogOpen.value = false
  resumePendingDelete.value = null
  deleteError.value = ''
}

async function confirmDeleteResume() {
  const item = resumePendingDelete.value
  if (!item?.resumeId || deletingResume.value) return
  deletingResume.value = true
  actionError.value = ''
  actionMessage.value = ''
  deleteError.value = ''
  try {
    await resumeApi.deleteResume(item.resumeId)
    await loadResume()
    actionMessage.value = '删除成功'
    deleteDialogOpen.value = false
    resumePendingDelete.value = null
    deleteError.value = ''
  } catch {
    actionError.value = '请求失败'
    deleteError.value = '请求失败'
  } finally {
    deletingResume.value = false
  }
}

function selectResume(item: ResumeProfile) {
  resume.value = item
  selectedResumeId.value = item.resumeId ? String(item.resumeId) : ''
}

function resumeOwnerType(item?: ResumeProfile | null) {
  return String(item?.resumeOwnerType || item?.ownerType || item?.sourceType || 'SELF').toUpperCase()
}

function isSampleResume(item?: ResumeProfile | null) {
  return resumeOwnerType(item) === 'SAMPLE'
}

function resumeOwnerOptionClass(item: ResumeProfile, ownerType: ResumeOwnerType) {
  const active = resumeOwnerType(item) === ownerType
  if (!active) return 'text-[#747686] hover:bg-[#f3f6ff] hover:text-[#121c2a]'
  return ownerType === 'SAMPLE' ? 'bg-[#fff7ed] text-[#c2410c] shadow-sm' : 'bg-[#e6eeff] text-[#1d4ed8] shadow-sm'
}

function isOwnerUpdating(item: ResumeProfile, ownerType?: ResumeOwnerType) {
  const updating = ownerUpdatingId.value === String(item.resumeId)
  return ownerType ? updating && ownerUpdatingType.value === ownerType : updating
}

function resumeTitle(item?: ResumeProfile | null) {
  if (!item) return '未命名简历'
  return item.title || item.name || `我的简历-版本${item.versionNo || ''}`
}

async function parseResume(item: ResumeProfile) {
  if (item.documentId) await parseDocumentById(item.documentId)
}

function delay(ms: number) {
  return new Promise((resolve) => window.setTimeout(resolve, ms))
}

function syncProgressFromDocument(document: ResumeDocument, fallback = 0) {
  latestDocument.value = { ...(latestDocument.value || {}), ...document }
  const nextProgress = normalizeProgress(document.parseProgress) ?? fallback
  if ((document.status || '').toUpperCase() === 'UPLOADED') {
    parseProgress.value = clampProgress(nextProgress)
    return
  }
  advanceParseProgress(nextProgress)
}

function advanceParseProgress(value: number) {
  parseProgress.value = Math.max(parseProgress.value, clampProgress(value))
}

function completeParseProgress() {
  parseProgress.value = 100
}

function failParseProgress() {
  parseProgress.value = 100
}

function resetParseProgress() {
  parseProgress.value = 0
}

function isPollCancelled(error: unknown) {
  return error instanceof Error && error.message === POLL_CANCELLED
}

async function refreshStatus() {
  actionError.value = ''
  if (!latestDocumentId.value) {
    await refreshAll()
    return
  }
  loadingDocuments.value = true
  documentError.value = ''
  try {
    const current = await resumeApi.getDocumentStatus(latestDocumentId.value)
    syncProgressFromDocument(current)
    if (current.status === 'PARSED') {
      await loadResume()
      completeParseProgress()
    }
    if (current.status === 'PARSING') {
      void continueParsePolling(latestDocumentId.value)
    }
  } catch {
    documentError.value = '请求失败'
  } finally {
    loadingDocuments.value = false
  }
}

async function loadParsePermission() {
  try {
    const profile = await profileApi.getPersonalProfile()
    parseEnabled.value = profile.settings?.parseEnabled ?? true
    if (!parseEnabled.value) actionError.value = parseDisabledMessage
    else if (actionError.value === parseDisabledMessage) actionError.value = ''
  } catch {
    parseEnabled.value = true
  }
}

function resumeActionErrorMessage(error: unknown) {
  const message = error instanceof Error ? error.message : ''
  if (message.includes('简历结构化解析授权')) return parseDisabledMessage
  if (message.includes('最多') && message.includes('3')) return message
  if (message.includes('样例简历')) return message
  return '请求失败'
}

function isNoParsedResume(error: unknown) {
  const candidate = error as { status?: number; message?: string }
  return candidate?.status === 404 || Boolean(candidate?.message?.includes('请先上传并解析简历'))
}

function isAllowedFile(file: File) {
  const name = file.name.toLowerCase()
  return name.endsWith('.pdf') || name.endsWith('.docx')
}

function normalizeProgress(value?: number) {
  if (typeof value !== 'number' || Number.isNaN(value)) return null
  return clampProgress(value)
}

function clampProgress(value: number) {
  return Math.max(0, Math.min(100, Math.round(value)))
}

function skillName(skill: string | ResumeSkill) {
  return typeof skill === 'string' ? skill : skill.skillName || skill.name || '未命名技能'
}

function skillTags(skill: string | ResumeSkill) {
  if (typeof skill === 'string') return []
  return [skill.skillType].filter(Boolean)
}

function skillEvidence(skill: string | ResumeSkill) {
  return typeof skill === 'string' ? '' : String(skill.evidence || '').trim()
}

function skillEvidenceLabel(skill: string | ResumeSkill) {
  return skillEvidence(skill) ? '有简历依据' : '待补充依据'
}

function experienceTitle(item: ResumeExperience) {
  return item.position || item.title || '未命名经历'
}

function experienceCompany(item: ResumeExperience) {
  return item.companyName || item.company || '未填写公司'
}

function experienceTime(item: ResumeExperience) {
  if (item.time) return item.time
  return [item.startDate, item.endDate].filter(Boolean).join(' - ') || '-'
}

function experiencePoints(item: ResumeExperience) {
  if (item.points?.length) return item.points
  return item.description ? [item.description] : []
}

function resumeEntryType(item: ResumeExperience) {
  const explicit = String(item.experienceType || item.type || '').trim().toUpperCase()
  if (explicit) return explicit
  if (item.projectName) return 'PROJECT'
  if (item.schoolName || item.educationLevel || item.degree) return 'EDUCATION'
  if (item.certificateName) return 'CERTIFICATE'
  if (item.awardName) return 'AWARD'
  if (item.languageName) return 'LANGUAGE'
  if (item.linkName || item.url && !item.companyName) return 'PORTFOLIO'
  if (item.summary) return 'SUMMARY'
  if (item.currentStatus || item.employmentType || item.expectedSalary) return 'PREFERENCE'
  return 'LEGACY'
}

function entryTitle(item: ResumeExperience) {
  return item.projectName || item.schoolName || item.certificateName || item.awardName || item.languageName || item.linkName || item.title || '未命名内容'
}

function entrySubtitle(item: ResumeExperience) {
  return item.role || item.major || item.issuer || item.proficiency || item.url || ''
}

function entryIcon(type: string) {
  if (type === 'CERTIFICATE') return BadgeCheck
  if (type === 'AWARD') return Award
  if (type === 'LANGUAGE') return Languages
  if (type === 'PORTFOLIO') return Link2
  return FileText
}

function resumeProjectCount(item: ResumeProfile) {
  const entries = item.experiences || []
  const hasStructured = entries.some((entry) => Boolean(entry.experienceType || entry.type))
  return hasStructured ? entries.filter((entry) => resumeEntryType(entry) === 'PROJECT').length : entries.length
}

function formatFileSize(value?: number) {
  if (!value) return '-'
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`
  return `${(value / 1024 / 1024).toFixed(1)} MB`
}

function formatDateTime(value?: string) {
  return value ? value.replace('T', ' ').slice(0, 16) : '-'
}

onMounted(refreshAll)
onBeforeUnmount(() => {
  parsePollToken += 1
})
</script>

<template>
  <div v-if="initialLoading" class="grid min-h-[calc(100vh-64px-48px)] place-items-center bg-[#f8f9ff] text-[#0037b0]">
    <div class="flex items-center gap-3 text-[14px] font-semibold">
      <LoaderCircle class="h-5 w-5 animate-spin" />
      加载中
    </div>
  </div>

  <div v-else-if="resumeError" class="grid min-h-[calc(100vh-64px-48px)] place-items-center bg-[#f8f9ff] text-[#121c2a]">
    <section class="rounded-xl border border-[#ffdad6] bg-white px-10 py-8 text-center shadow-sm">
      <AlertCircle class="mx-auto mb-3 h-8 w-8 text-[#ba1a1a]" />
      <p class="text-[16px] font-bold text-[#ba1a1a]">请求失败</p>
    </section>
  </div>

  <div v-else-if="!hasParsedResume" class="flex min-h-[calc(100vh-64px-48px)] flex-col bg-[#f8f9ff] text-[#121c2a]">
    <div class="flex flex-1 items-center justify-center px-2 py-2">
      <section class="flex w-full max-w-4xl flex-col items-center rounded-xl border border-[#c4c5d7] bg-white p-12 text-center shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)] transition-all hover:shadow-lg">
        <div class="relative mb-8 flex items-center justify-center">
          <div class="flex h-32 w-32 items-center justify-center rounded-full bg-[#eff4ff]">
            <FileText class="h-16 w-16 text-[#0037b0] stroke-[1.5]" />
          </div>
          <div class="absolute -right-2 -top-2 animate-[resume-float_3s_ease-in-out_infinite] text-[#0037b0]">
            <Sparkles class="h-7 w-7 fill-[#0037b0]/20" />
          </div>
        </div>

        <h2 class="mb-4 text-[24px] font-bold leading-8 text-[#121c2a]">您还未建立专属的 AI 能力档案</h2>
        <p class="mb-10 max-w-2xl text-[16px] leading-6 text-[#434655]">
          ✨ 上传 PDF/Word 简历，让底层大模型为您自动提取核心特征，开启智能双向匹配
        </p>

        <div
          class="group flex w-full flex-col items-center justify-center rounded-lg border-2 border-dashed p-16 transition-all"
          :class="canUploadResume ? 'cursor-pointer border-[#0037b0] bg-[#eff4ff] hover:bg-[#e6eeff]' : 'cursor-not-allowed border-[#c4c5d7] bg-[#f8f9ff] opacity-70'"
          role="button"
          tabindex="0"
          :aria-disabled="!canUploadResume"
          @click="openFilePicker"
          @dragover.prevent
          @drop.prevent="handleDrop"
        >
          <input ref="fileInput" accept=".pdf,.docx" class="hidden" type="file" :disabled="!canUploadResume" @change="handleSelectedFile" />
          <span class="mb-6 flex h-16 w-16 items-center justify-center rounded-full bg-[#1d4ed8] text-white shadow-md transition-transform group-hover:scale-110">
            <LoaderCircle v-if="busy" class="h-8 w-8 animate-spin" />
            <UploadCloud v-else class="h-8 w-8" />
          </span>
          <span class="mb-2 text-[20px] font-semibold leading-7 text-[#0037b0]">
            {{ !canUploadResume ? '已达到 3 份简历上限' : !parseEnabled ? '请先开启简历解析授权' : uploading ? '上传中' : parsing ? 'AI 正在解析简历' : '点击选择文件，或将简历拖拽到此处' }}
          </span>
          <span class="text-[12px] leading-[18px] text-[#747686]">{{ canUploadResume ? '支持 PDF、DOCX 格式，文件大小不超过 10MB' : '请先删除一份简历后再上传' }}</span>
          <span v-if="latestDocument?.fileName" class="mt-4 max-w-full truncate text-[12px] leading-[18px] text-[#434655]">
            最近文件：{{ latestDocument.fileName }}
          </span>
        </div>

        <div v-if="showParseProgress" class="mt-6 w-full max-w-2xl text-left">
          <div class="mb-2 flex items-center justify-between gap-3">
            <span class="min-w-0 truncate text-[13px] font-semibold leading-5 text-[#121c2a]">{{ progressTitle }}</span>
            <span class="shrink-0 font-mono text-[13px] font-bold leading-5 text-[#0037b0]">{{ statusProgress }}%</span>
          </div>
          <div class="h-2 w-full overflow-hidden rounded-full bg-[#d9e3f6]">
            <div
              class="relative h-2 overflow-hidden rounded-full transition-all duration-500"
              :class="documentError || actionError || statusValue === 'FAILED' ? 'bg-[#ba1a1a]' : 'bg-[#0037b0]'"
              :style="{ width: `${statusProgress}%` }"
            >
              <div v-if="parsing" class="absolute inset-0 -translate-x-full animate-[resume-shimmer_2s_infinite] bg-gradient-to-r from-transparent via-white/30 to-transparent" />
            </div>
          </div>
          <p class="mt-2 text-[12px] leading-[18px]" :class="documentError || actionError || statusValue === 'FAILED' ? 'text-[#ba1a1a]' : 'text-[#434655]'">
            {{ actionError || documentError || (statusValue === 'FAILED' ? '请求失败' : progressHint) }}
          </p>
        </div>

        <p v-if="actionError || documentError || statusValue === 'FAILED'" class="mt-5 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-2 text-[13px] font-semibold text-[#ba1a1a]">
          {{ actionError || documentError || '请求失败' }}
        </p>
        <p v-else-if="actionMessage" class="mt-5 rounded-lg border border-[#b8e6ca] bg-[#f0fff4] px-4 py-2 text-[13px] font-semibold text-[#16A34A]">
          {{ actionMessage }}
        </p>

        <button
          v-if="canCancelParsing"
          class="mt-5 inline-flex items-center justify-center gap-2 rounded-lg border border-[#ffdad6] bg-white px-5 py-2.5 text-[14px] font-semibold text-[#ba1a1a] shadow-sm transition-colors hover:bg-[#fff8f7] disabled:cursor-not-allowed disabled:opacity-60"
          :disabled="cancelling"
          @click="cancelParsing"
        >
          <LoaderCircle v-if="cancelling" class="h-[18px] w-[18px] animate-spin" />
          <X v-else class="h-[18px] w-[18px]" />
          取消
        </button>
        <button
          v-else-if="latestDocumentId && !busy && statusValue !== 'PARSED'"
          class="mt-5 inline-flex items-center justify-center gap-2 rounded-lg bg-[#1d4ed8] px-5 py-2.5 text-[14px] font-semibold text-white shadow-sm transition-colors hover:bg-[#0037b0]"
          @click="parseLatestDocument"
        >
          <RefreshCw class="h-[18px] w-[18px]" />
          重新解析
        </button>

        <div class="mt-12 flex flex-wrap items-center justify-center gap-x-8 gap-y-3 text-[#747686]/80">
          <span class="flex items-center text-[12px] leading-[18px]">
            <ShieldCheck class="mr-2 h-[18px] w-[18px]" />
            隐私加密保护
          </span>
          <span class="flex items-center text-[12px] leading-[18px]">
            <Zap class="mr-2 h-[18px] w-[18px]" />
            AI 秒级解析
          </span>
          <span class="flex items-center text-[12px] leading-[18px]">
            <Rocket class="mr-2 h-[18px] w-[18px]" />
            全平台匹配
          </span>
        </div>
      </section>
    </div>

    <FooterInfoLinks :links="[
      { label: '隐私政策', type: 'privacy' },
      { label: '服务条款', type: 'terms' },
      { label: '系统状态', type: 'help' }
    ]" />
  </div>

  <div v-else class="flex min-h-[calc(100vh-64px-48px)] flex-col bg-[#f8f9ff] text-[#121c2a]">
    <div class="mx-auto w-full max-w-[1600px] flex-1">
      <div class="mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h2 class="font-headline text-[24px] font-semibold leading-8 text-[#121c2a]">简历中心</h2>
          <p class="mt-1 text-[14px] leading-[22px] text-[#434655]">管理您的电子简历，利用 AI 提取核心能力数据。</p>
        </div>
        <button
          class="inline-flex items-center justify-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] font-medium text-[#121c2a] shadow-sm transition-colors hover:bg-[#eff4ff] disabled:cursor-not-allowed disabled:opacity-60"
          :disabled="loadingResume || loadingDocuments"
          @click="refreshAll"
        >
          <RefreshCw class="h-[18px] w-[18px]" :class="{ 'animate-spin': loadingResume || loadingDocuments }" />
          刷新
        </button>
      </div>

      <div class="flex flex-col gap-6 lg:flex-row">
        <div class="flex w-full flex-col gap-6 lg:w-[35%]">
          <section class="relative flex flex-col overflow-hidden rounded-lg border border-[#c4c5d7] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
            <h3 class="mb-4 text-[16px] font-semibold leading-6 text-[#121c2a]">上传更新简历</h3>
            <div
              class="group flex min-h-[248px] flex-col items-center justify-center rounded-lg border-2 border-dashed px-8 py-16 text-center transition-all"
              :class="canUploadResume ? 'cursor-pointer border-[#c4c5d7] bg-[#f8f9ff] hover:border-[#1d4ed8] hover:bg-[#eff4ff]' : 'cursor-not-allowed border-[#c4c5d7] bg-[#f8f9ff] opacity-70'"
              role="button"
              tabindex="0"
              :aria-disabled="!canUploadResume"
              @click="openFilePicker"
              @dragover.prevent
              @drop.prevent="handleDrop"
            >
              <input ref="fileInput" accept=".pdf,.docx" class="hidden" type="file" :disabled="!canUploadResume" @change="handleSelectedFile" />
              <div class="mb-4 flex h-12 w-12 items-center justify-center rounded-full bg-[#1d4ed8]/10 transition-colors group-hover:bg-[#1d4ed8]/20">
                <LoaderCircle v-if="uploading" class="h-7 w-7 animate-spin text-[#1d4ed8]" />
                <UploadCloud v-else class="h-7 w-7 text-[#1d4ed8]" />
              </div>
              <p class="text-[14px] font-medium leading-[22px] text-[#121c2a]">{{ !canUploadResume ? '已达到 3 份简历上限' : !parseEnabled ? '请先开启简历解析授权' : uploading ? '上传中' : '点击或拖拽上传简历' }}</p>
              <p class="mt-2 text-[12px] leading-[18px] text-[#434655]">{{ canUploadResume ? '支持 PDF、DOCX 格式' : '请先删除一份简历后再上传' }}</p>
              <p class="mt-1 text-[12px] leading-[18px] text-[#747686]">{{ resumes.length }} / {{ RESUME_LIMIT }} 份 · 最大支持 10MB</p>
            </div>
          </section>

          <section class="rounded-lg border border-[#c4c5d7] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
            <div class="mb-4 flex items-center justify-between">
              <h3 class="text-[16px] font-semibold leading-6 text-[#121c2a]">简历列表</h3>
              <span class="text-[12px] text-[#747686]">{{ resumes.length }} / {{ RESUME_LIMIT }} 份</span>
            </div>
            <div v-if="!resumes.length" class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-4 text-[13px] text-[#434655]">暂无已解析简历</div>
            <div v-else class="space-y-3">
              <article
                v-for="item in resumes"
                :key="String(item.resumeId)"
                class="rounded-lg border p-4 transition hover:border-[#1d4ed8]/50"
                :class="String(item.resumeId) === selectedResumeId ? 'border-[#1d4ed8] bg-[#eff4ff]' : 'border-[#c4c5d7]/50 bg-white'"
              >
                <div
                  class="w-full text-left"
                  role="button"
                  tabindex="0"
                  @click="selectResume(item)"
                  @keydown.enter.prevent="selectResume(item)"
                  @keydown.space.prevent="selectResume(item)"
                >
                  <div class="mb-2 flex items-start justify-between gap-3">
                    <h4 class="min-w-0 flex-1 truncate text-[15px] font-semibold text-[#121c2a]">{{ resumeTitle(item) }}</h4>
                    <div class="flex shrink-0 items-center gap-2" @click.stop>
                      <div class="inline-flex items-center rounded-lg border border-[#c4c5d7]/70 bg-white p-0.5 text-[11px] font-bold shadow-sm">
                        <button
                          type="button"
                          class="inline-flex h-6 min-w-10 items-center justify-center rounded-md px-2 transition disabled:cursor-not-allowed disabled:opacity-60"
                          :class="resumeOwnerOptionClass(item, 'SELF')"
                          :disabled="isOwnerUpdating(item)"
                          title="标记为我的简历"
                          @click="setResumeOwnerType(item, 'SELF')"
                        >
                          <LoaderCircle v-if="isOwnerUpdating(item, 'SELF')" class="h-3.5 w-3.5 animate-spin" />
                          <span v-else>我的</span>
                        </button>
                        <button
                          type="button"
                          class="inline-flex h-6 min-w-10 items-center justify-center rounded-md px-2 transition disabled:cursor-not-allowed disabled:opacity-60"
                          :class="resumeOwnerOptionClass(item, 'SAMPLE')"
                          :disabled="isOwnerUpdating(item)"
                          title="标记为样例简历"
                          @click="setResumeOwnerType(item, 'SAMPLE')"
                        >
                          <LoaderCircle v-if="isOwnerUpdating(item, 'SAMPLE')" class="h-3.5 w-3.5 animate-spin" />
                          <span v-else>样例</span>
                        </button>
                      </div>
                      <span v-if="item.isDefault" class="rounded bg-[#0f766e]/10 px-2 py-0.5 text-[11px] font-bold text-[#0f766e]">默认</span>
                    </div>
                  </div>
                  <div class="grid grid-cols-2 gap-2 text-[12px] text-[#434655]">
                    <span>状态：{{ item.parseStatus || 'PARSED' }}</span>
                    <span>技能：{{ item.skills?.length || 0 }}</span>
                    <span>项目：{{ resumeProjectCount(item) }}</span>
                    <span>更新：{{ formatDateTime(item.updatedAt) }}</span>
                  </div>
                </div>
                <div class="mt-3 grid grid-cols-4 gap-2">
                  <button type="button" class="rounded border border-[#c4c5d7] px-2 py-1 text-[12px] hover:bg-[#f8f9ff]" @click="selectResume(item)">查看详情</button>
                  <button type="button" class="rounded border border-[#c4c5d7] px-2 py-1 text-[12px] hover:bg-[#f8f9ff]" @click="viewGraph(item)">查看图谱</button>
                  <button type="button" class="rounded border border-[#c4c5d7] px-2 py-1 text-[12px] hover:bg-[#f8f9ff] disabled:opacity-50" :disabled="item.isDefault || isSampleResume(item)" :title="isSampleResume(item) ? '样例简历不能设为默认简历' : ''" @click="setDefaultResume(item)">设为默认</button>
                  <button type="button" class="rounded border border-[#ffdad6] px-2 py-1 text-[12px] text-[#ba1a1a] hover:bg-[#fff8f7]" @click="openDeleteDialog(item)">删除</button>
                </div>
              </article>
            </div>
          </section>

          <section class="rounded-lg border border-[#c4c5d7] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
            <div class="mb-3 flex items-center justify-between">
              <h3 class="text-[16px] font-semibold leading-6 text-[#121c2a]">当前简历操作</h3>
            </div>
            <div class="grid grid-cols-2 gap-3">
              <button type="button" class="rounded-lg border border-[#c4c5d7] px-4 py-2 text-[14px] hover:bg-[#f8f9ff] disabled:opacity-50" :disabled="!selectedResume?.documentId || busy" @click="selectedResume && parseResume(selectedResume)">重新解析</button>
              <button type="button" class="rounded-lg bg-[#1d4ed8] px-4 py-2 text-[14px] font-semibold text-white hover:bg-[#0037b0] disabled:opacity-50" :disabled="!selectedResume?.resumeId" @click="selectedResume && viewGraph(selectedResume)">查看图谱</button>
            </div>
          </section>

          <section class="rounded-lg border border-[#c4c5d7] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
            <div class="mb-4 flex items-start justify-between">
              <div>
                <h3 class="text-[16px] font-semibold leading-6 text-[#121c2a]">AI 解析状态</h3>
                <p class="mt-1 text-[12px] leading-[18px] text-[#434655]">最近解析时间: {{ recentParseTime }}</p>
              </div>
              <AlertCircle v-if="documentError || actionError || statusValue === 'FAILED'" class="h-6 w-6 text-[#ba1a1a]" />
              <CheckCircle2 v-else-if="statusValue === 'PARSED' || (!statusValue && resume)" class="h-6 w-6 fill-[#10B981] text-[#10B981]" />
              <Cpu v-else class="h-6 w-6 text-[#0037b0]" />
            </div>

            <div :class="['mb-6 flex items-center gap-3 rounded-lg border p-4', statusToneClass]">
              <LoaderCircle v-if="loadingDocuments || parsing" class="h-5 w-5 animate-spin" />
              <Cpu v-else class="h-5 w-5" />
              <span class="text-[14px] font-medium leading-[22px]">{{ statusText }}</span>
            </div>

            <div class="mb-6">
              <div class="mb-2 flex items-end justify-between">
                <span class="min-w-0 truncate pr-3 text-[12px] leading-[18px] text-[#434655]">{{ latestDocument?.fileName || '最近解析文件' }}</span>
                <span class="shrink-0 font-mono text-[14px] font-bold leading-5 text-[#0037b0]">{{ formatFileSize(latestDocument?.fileSize) }}</span>
              </div>
              <div class="h-2 w-full overflow-hidden rounded-full bg-[#d9e3f6]">
                <div
                  class="relative h-2 overflow-hidden rounded-full"
                  :class="documentError || actionError || statusValue === 'FAILED' ? 'bg-[#ba1a1a]' : 'bg-[#0037b0]'"
                  :style="{ width: `${statusProgress}%` }"
                >
                  <div v-if="parsing" class="absolute inset-0 -translate-x-full animate-[resume-shimmer_2s_infinite] bg-gradient-to-r from-transparent via-white/30 to-transparent" />
                </div>
              </div>
              <p class="mt-2 text-right text-[12px] leading-[18px]" :class="documentError || actionError ? 'text-[#ba1a1a]' : 'text-[#434655]'">
                {{ actionError || documentError || (statusValue === 'FAILED' ? '请求失败' : statusValue === 'UPLOADED' ? '等待解析 · 0%' : statusValue === 'PARSING' ? `${progressHint} · ${statusProgress}%` : `已提取 ${parsedFieldCount} 项关键能力指标`) }}
              </p>
            </div>

            <p v-if="actionError" class="mb-3 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-3 py-2 text-[13px] font-semibold text-[#ba1a1a]">{{ actionError }}</p>
            <p v-else-if="actionMessage" class="mb-3 rounded-lg border border-[#b8e6ca] bg-[#f0fff4] px-3 py-2 text-[13px] font-semibold text-[#16A34A]">{{ actionMessage }}</p>

            <div class="grid grid-cols-2 gap-3">
              <button
                class="flex items-center justify-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-4 py-2.5 text-[14px] font-medium leading-[22px] text-[#121c2a] shadow-sm transition-colors hover:bg-[#eff4ff] disabled:cursor-not-allowed disabled:opacity-60"
                :disabled="busy"
                @click="refreshStatus"
              >
                <RefreshCw class="h-[18px] w-[18px]" :class="{ 'animate-spin': loadingDocuments }" />
                刷新状态
              </button>
              <button
                v-if="canCancelParsing"
                class="flex items-center justify-center gap-2 rounded-lg border border-[#ffdad6] bg-white px-4 py-2.5 text-[14px] font-medium leading-[22px] text-[#ba1a1a] shadow-sm transition-colors hover:bg-[#fff8f7] disabled:cursor-not-allowed disabled:opacity-60"
                :disabled="cancelling"
                @click="cancelParsing"
              >
                <LoaderCircle v-if="cancelling" class="h-[18px] w-[18px] animate-spin" />
                <X v-else class="h-[18px] w-[18px]" />
                取消
              </button>
              <button
                v-else
                class="flex items-center justify-center gap-2 rounded-lg bg-[#1d4ed8] px-4 py-2.5 text-[14px] font-medium leading-[22px] text-white shadow-sm transition-colors hover:bg-[#0037b0] disabled:cursor-not-allowed disabled:bg-[#9aa7c7]"
                :disabled="busy || !latestDocumentId"
                @click="parseLatestDocument"
              >
                <LoaderCircle v-if="parsing" class="h-[18px] w-[18px] animate-spin" />
                <RefreshCw v-else class="h-[18px] w-[18px]" />
                重新解析
              </button>
            </div>
          </section>
        </div>

        <div class="w-full lg:w-[65%]">
          <section class="relative overflow-hidden rounded-lg border border-[#c4c5d7] bg-white shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
            <div class="h-2 w-full bg-[#1d4ed8]" />
            <div class="p-8">
              <div class="flex flex-col items-start gap-6 border-b border-[#c4c5d7]/30 pb-6 sm:flex-row sm:items-center">
                <div class="relative grid h-20 w-20 shrink-0 place-items-center overflow-hidden rounded-full border-2 border-[#d9e3f6] bg-gradient-to-br from-[#dce1ff] to-[#1d4ed8] text-[28px] font-bold text-white shadow-sm">
                  <img v-if="resumeAvatarUrl" :src="resumeAvatarUrl" alt="" class="h-full w-full object-cover" />
                  <span v-else>{{ avatarText }}</span>
                  <div class="absolute inset-0 rounded-full ring-1 ring-inset ring-black/10" />
                </div>

                <div class="min-w-0 flex-1">
                  <div class="mb-2 flex flex-wrap items-end gap-3">
                    <h2 class="max-w-full truncate text-[28px] font-bold leading-tight text-[#121c2a]">{{ displayName }}</h2>
                    <span class="rounded bg-[#0037b0]/10 px-2.5 py-0.5 text-sm font-medium text-[#0037b0]">{{ targetRole }}</span>
                  </div>
                  <div class="flex flex-wrap items-center gap-x-6 gap-y-2 text-[14px] leading-[22px] text-[#434655]">
                    <div class="flex items-center gap-1.5">
                      <Smartphone class="h-[18px] w-[18px]" />
                      <span>{{ selectedResume?.phone || '-' }}</span>
                    </div>
                    <div class="flex items-center gap-1.5">
                      <Mail class="h-[18px] w-[18px]" />
                      <span>{{ selectedResume?.email || '-' }}</span>
                    </div>
                    <div class="flex items-center gap-1.5">
                      <MapPin class="h-[18px] w-[18px]" />
                      <span>求职：{{ targetCity }}</span>
                    </div>
                  </div>
                  <p v-if="educationText || selectedResume?.workYears" class="mt-3 text-[13px] leading-5 text-[#747686]">
                    {{ educationText || '学历未填写' }}<span v-if="selectedResume?.workYears"> · {{ selectedResume.workYears }} 年经验</span>
                  </p>
                </div>
                <div class="w-full shrink-0 sm:w-44">
                  <div class="flex items-center justify-between gap-3 text-[12px] leading-[18px]">
                    <span class="font-bold text-[#434655]">完善度</span>
                    <span class="font-mono font-bold text-[#0037b0]">{{ profileCompletion }}%</span>
                  </div>
                  <div class="mt-2 h-2 overflow-hidden rounded-full bg-[#d9e3f6]">
                    <div class="h-full rounded-full bg-[#0037b0] transition-all duration-300" :style="{ width: `${profileCompletion}%` }" />
                  </div>
                  <p class="mt-2 text-[11px] leading-4 text-[#747686]">补充经历与成果可提升岗位匹配质量</p>
                </div>
              </div>

              <div class="border-b border-[#c4c5d7]/30 py-8">
                <h3 class="mb-6 flex items-center gap-2 text-[20px] font-semibold leading-7 text-[#121c2a]">
                  <Zap class="h-5 w-5 fill-[#0037b0] text-[#0037b0]" />
                  核心技能与证据 (AI 提取)
                </h3>

                <div v-if="!skills.length" class="rounded-lg border border-[#c4c5d7]/40 bg-[#f8f9ff] p-6 text-center text-[14px] font-semibold text-[#434655]">暂无核心技能</div>
                <div v-else class="grid grid-cols-1 gap-6 md:grid-cols-2">
                  <div
                    v-for="skill in skills"
                    :key="skillName(skill)"
                    class="rounded-lg border border-[#c4c5d7]/30 bg-[#f8f9ff] p-4 transition-colors hover:border-[#c4c5d7]"
                  >
                    <div class="flex items-center justify-between gap-3">
                      <span class="min-w-0 truncate text-[14px] font-medium leading-[22px] text-[#121c2a]">{{ skillName(skill) }}</span>
                      <span
                        class="shrink-0 rounded px-2 py-1 text-[11px] font-semibold"
                        :class="skillEvidence(skill) ? 'bg-[#dcfce7] text-[#15803d]' : 'bg-[#fef3c7] text-[#a16207]'"
                      >
                        {{ skillEvidenceLabel(skill) }}
                      </span>
                    </div>
                    <p v-if="skillEvidence(skill)" class="mt-3 line-clamp-2 text-[12px] leading-5 text-[#434655]">{{ skillEvidence(skill) }}</p>
                    <p v-else class="mt-3 text-[12px] leading-5 text-[#747686]">当前只有技能名称，尚未关联可定位的项目、职责或成果描述。</p>
                    <div class="mt-3 flex flex-wrap gap-2">
                      <span
                        v-for="tag in skillTags(skill)"
                        :key="tag"
                        class="max-w-full truncate rounded border border-[#c4c5d7]/50 bg-white px-2 py-1 text-xs text-[#434655]"
                      >
                        {{ tag }}
                      </span>
                    </div>
                  </div>
                </div>
              </div>

              <div class="pt-8">
                <h3 class="mb-6 flex items-center gap-2 text-[20px] font-semibold leading-7 text-[#121c2a]">
                  <History class="h-5 w-5 text-[#0037b0]" />
                  工作经历
                </h3>

                <div v-if="!experiences.length" class="rounded-lg border border-[#c4c5d7]/40 bg-[#f8f9ff] p-6 text-center text-[14px] font-semibold text-[#434655]">暂无工作经历</div>
                <div v-else class="relative ml-3 space-y-8 border-l border-[#c4c5d7]/50 pb-4">
                  <div v-for="item in experiences" :key="`${experienceCompany(item)}-${experienceTitle(item)}`" class="group relative pl-6">
                    <div class="absolute -left-1.5 top-1.5 h-3 w-3 rounded-full border-2 border-[#0037b0] bg-[#f8f9ff] transition-colors group-hover:bg-[#0037b0]" />
                    <div class="mb-2 flex flex-col sm:flex-row sm:items-start sm:justify-between">
                      <div class="min-w-0">
                        <h4 class="truncate text-[16px] font-bold leading-6 text-[#121c2a]">{{ experienceTitle(item) }}</h4>
                        <p class="mt-0.5 text-[14px] leading-[22px] text-[#434655]">{{ experienceCompany(item) }}</p>
                      </div>
                      <span class="mt-2 whitespace-nowrap font-mono text-[14px] font-medium leading-5 text-[#747686] sm:mt-0">{{ experienceTime(item) }}</span>
                    </div>
                    <div class="mt-3 space-y-2 text-[14px] leading-[22px] text-[#434655]">
                      <p v-for="point in experiencePoints(item)" :key="point">• {{ point }}</p>
                    </div>
                  </div>
                </div>
              </div>

              <div v-if="profileSummary" class="mt-8 border-t border-[#c4c5d7]/30 pt-8">
                <h3 class="mb-4 flex items-center gap-2 text-[20px] font-semibold leading-7 text-[#121c2a]"><Sparkles class="h-5 w-5 text-[#0037b0]" />职业摘要</h3>
                <p class="rounded-lg bg-[#f8f9ff] px-5 py-4 text-[14px] leading-7 text-[#434655]">{{ profileSummary }}</p>
              </div>

              <div v-if="projects.length" class="mt-8 border-t border-[#c4c5d7]/30 pt-8">
                <h3 class="mb-6 flex items-center gap-2 text-[20px] font-semibold leading-7 text-[#121c2a]"><FolderKanban class="h-5 w-5 text-[#0037b0]" />项目经历</h3>
                <div class="grid gap-4 md:grid-cols-2">
                  <article v-for="item in projects" :key="`${entryTitle(item)}-${experienceTime(item)}`" class="rounded-lg border border-[#c4c5d7]/40 bg-[#f8f9ff] p-5">
                    <div class="flex items-start justify-between gap-3"><div class="min-w-0"><h4 class="truncate text-[16px] font-bold text-[#121c2a]">{{ entryTitle(item) }}</h4><p v-if="entrySubtitle(item)" class="mt-1 text-[13px] font-medium text-[#0037b0]">{{ entrySubtitle(item) }}</p></div><span class="shrink-0 text-[12px] text-[#747686]">{{ experienceTime(item) }}</span></div>
                    <div v-if="item.technologies?.length || item.technologyStack?.length" class="mt-3 flex flex-wrap gap-2"><span v-for="technology in item.technologies || item.technologyStack" :key="technology" class="rounded bg-white px-2 py-1 text-xs text-[#434655]">{{ technology }}</span></div>
                    <p v-if="item.description" class="mt-3 text-[14px] leading-6 text-[#434655]">{{ item.description }}</p>
                  </article>
                </div>
              </div>

              <div v-if="educationEntries.length || highlightEntries.length" class="mt-8 border-t border-[#c4c5d7]/30 pt-8">
                <h3 class="mb-6 flex items-center gap-2 text-[20px] font-semibold leading-7 text-[#121c2a]"><GraduationCap class="h-5 w-5 text-[#0037b0]" />教育与职业亮点</h3>
                <div class="grid gap-4 md:grid-cols-2">
                  <article v-for="item in educationEntries" :key="`${entryTitle(item)}-${experienceTime(item)}`" class="flex gap-3 rounded-lg border border-[#c4c5d7]/40 p-4"><span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-[#eff4ff] text-[#0037b0]"><GraduationCap class="h-5 w-5" /></span><div class="min-w-0"><h4 class="truncate text-[15px] font-bold text-[#121c2a]">{{ entryTitle(item) }}</h4><p class="mt-1 text-[13px] text-[#434655]">{{ [item.educationLevel || item.degree, item.major].filter(Boolean).join(' · ') || '教育经历' }}</p><p v-if="item.description" class="mt-2 text-[13px] leading-5 text-[#747686]">{{ item.description }}</p></div></article>
                  <article v-for="item in highlightEntries" :key="`${resumeEntryType(item)}-${entryTitle(item)}`" class="flex gap-3 rounded-lg border border-[#c4c5d7]/40 p-4"><span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-[#eff4ff] text-[#0037b0]"><component :is="entryIcon(resumeEntryType(item))" class="h-5 w-5" /></span><div class="min-w-0"><h4 class="truncate text-[15px] font-bold text-[#121c2a]">{{ entryTitle(item) }}</h4><p v-if="entrySubtitle(item)" class="mt-1 break-all text-[13px] text-[#434655]">{{ entrySubtitle(item) }}</p><p v-if="item.description" class="mt-2 text-[13px] leading-5 text-[#747686]">{{ item.description }}</p></div></article>
                </div>
              </div>
            </div>
          </section>
        </div>
      </div>
    </div>

    <div
      v-if="deleteDialogOpen"
      class="fixed inset-0 z-50 flex items-center justify-center bg-[#121c2a]/45 px-4 py-8 backdrop-blur-[2px]"
      role="dialog"
      aria-modal="true"
      aria-labelledby="delete-resume-title"
      @click.self="closeDeleteDialog"
    >
      <section class="w-full max-w-[460px] overflow-hidden rounded-lg border border-[#ffdad6] bg-white shadow-2xl">
        <div class="flex items-start gap-4 border-b border-[#ffdad6] bg-[#fff8f7] px-6 py-5">
          <div class="grid h-11 w-11 shrink-0 place-items-center rounded-lg bg-[#ffdad6] text-[#ba1a1a]">
            <AlertCircle class="h-6 w-6" />
          </div>
          <div class="min-w-0 flex-1">
            <h3 id="delete-resume-title" class="text-[18px] font-bold leading-7 text-[#121c2a]">删除简历</h3>
            <p class="mt-1 text-[13px] leading-5 text-[#434655]">确认删除后，简历列表和对应能力图谱都会移除。</p>
          </div>
          <button
            type="button"
            class="grid h-8 w-8 shrink-0 place-items-center rounded text-[#747686] transition hover:bg-white hover:text-[#121c2a] disabled:opacity-50"
            :disabled="deletingResume"
            title="关闭"
            @click="closeDeleteDialog"
          >
            <X class="h-5 w-5" />
          </button>
        </div>

        <div class="space-y-4 px-6 py-5">
          <div class="rounded-lg border border-[#c4c5d7]/60 bg-[#f8f9ff] p-4">
            <p class="text-[12px] font-semibold leading-5 text-[#747686]">将删除</p>
            <p class="mt-1 truncate text-[15px] font-bold leading-6 text-[#121c2a]">{{ resumeTitle(resumePendingDelete) }}</p>
            <div class="mt-3 flex flex-wrap gap-2 text-[12px] leading-5 text-[#434655]">
              <span class="rounded bg-white px-2 py-0.5">技能 {{ resumePendingDelete?.skills?.length || 0 }}</span>
              <span class="rounded bg-white px-2 py-0.5">项目 {{ resumePendingDelete?.experiences?.length || 0 }}</span>
              <span v-if="resumePendingDelete?.isDefault" class="rounded bg-[#0f766e]/10 px-2 py-0.5 font-semibold text-[#0f766e]">默认简历</span>
              <span v-if="isSampleResume(resumePendingDelete)" class="rounded bg-[#fff7ed] px-2 py-0.5 font-semibold text-[#c2410c]">样例简历</span>
            </div>
          </div>

          <p v-if="deleteError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-2 text-[13px] font-semibold text-[#ba1a1a]">{{ deleteError }}</p>
        </div>

        <div class="flex justify-end gap-3 border-t border-[#c4c5d7]/50 bg-[#f9fafb] px-6 py-4">
          <button
            type="button"
            class="rounded-lg border border-[#c4c5d7] bg-white px-4 py-2 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff] disabled:opacity-50"
            :disabled="deletingResume"
            @click="closeDeleteDialog"
          >
            取消
          </button>
          <button
            type="button"
            class="inline-flex min-w-[108px] items-center justify-center gap-2 rounded-lg bg-[#ba1a1a] px-4 py-2 text-[14px] font-semibold text-white transition hover:bg-[#8f1010] disabled:cursor-not-allowed disabled:opacity-70"
            :disabled="deletingResume"
            @click="confirmDeleteResume"
          >
            <LoaderCircle v-if="deletingResume" class="h-4 w-4 animate-spin" />
            <span>{{ deletingResume ? '删除中' : '确认删除' }}</span>
          </button>
        </div>
      </section>
    </div>

    <FooterInfoLinks />
  </div>
</template>

<style scoped>
@keyframes resume-shimmer {
  100% {
    transform: translateX(100%);
  }
}

@keyframes resume-float {
  0%,
  100% {
    transform: translateY(0);
  }
  50% {
    transform: translateY(-10px);
  }
}
</style>

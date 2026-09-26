<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Building2, Check, ChevronDown, Filter, MapPin, RotateCcw, Search, Sparkles, TriangleAlert, UploadCloud, Wallet, X } from 'lucide-vue-next'
import { applicationApi } from '@/services/api/applicationApi'
import { isResumeRequiredError } from '@/services/adapters/resume-state.adapter'
import { jobApi } from '@/services/api/jobApi'
import { resumeApi } from '@/services/api/resumeApi'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'
import MatchReasoningChain from '@/components/match/MatchReasoningChain.vue'
import MatchV2Breakdown from '@/components/match/MatchV2Breakdown.vue'
import CareerGrowthRoadmap from '@/components/personal/CareerGrowthRoadmap.vue'
import { buildMatchReasoningFallback } from '@/services/matchReasoningFallback'
import type { JobItem, MatchEvidence, MatchGap, MatchRequirementResultV2 } from '@/types/job'
import type { ResumeGraph, ResumeProfile } from '@/types/resume'
import { useJobRecommendationsStore } from '@/stores/jobRecommendations'

interface RecommendationJob extends JobItem {
  id: number | string
  title: string
  company: string
  salary: string
  city: string
  match: number
  level: string
  levelClass: string
  stroke: string
  reason: string
  missing: string
  matchedSkills: string[]
  missingSkills: string[]
  projectEvidence: string[]
  recommendationReasons: string[]
  pathEvidences: MatchEvidence[]
  gapAnalysis: MatchGap[]
  weaknessAnalysis: MatchGap[]
  skillCoverageText: string
  scoreFactors?: Record<string, unknown>
  matchPathGraph?: ResumeGraph
  detailLoading?: boolean
  detailLoaded?: boolean
  detailError?: string
  tags: string[]
  applied: boolean
  applyError: string
}

interface CoverageOpportunity {
  skill: string
  jobCount: number
  jobNames: string[]
}

const selectedCity = ref('全国')
const minScore = ref('0')
const salaryExpectation = ref(0)
const loading = ref(false)
const recommendationStore = useJobRecommendationsStore()
const recommendationRunning = computed(() => recommendationStore.running)
const recommendationProgress = computed(() => recommendationStore.progress || (loading.value ? 3 : 0))
const recommendationStage = computed(() => recommendationStore.message
  || (loading.value && !recommendationStore.taskId ? '正在创建推荐任务' : recommendationStageLabel(recommendationStore.stage)))
const recommendationTaskId = computed(() => recommendationStore.taskId)
const listError = ref('')
const needsResume = ref(false)
const recommendationDisabled = ref(false)
const recommendableResumes = ref<ResumeProfile[]>([])
const selectedResumeId = ref<string>('')
const resumeLoading = ref(false)
const resumeMenuOpen = ref(false)
const resumePicker = ref<HTMLElement | null>(null)
const manualRefreshStatus = ref<'idle' | 'running' | 'success' | 'error'>('idle')
const manualRefreshCompletedAt = ref('')
const jobs = ref<RecommendationJob[]>([])
const diagnosticJobs = ref<RecommendationJob[]>([])
const applyingJobIds = ref<Set<string>>(new Set())
const withdrawingJobIds = ref<Set<string>>(new Set())
const confirmingApplyId = ref('')
const selectedEnterpriseJob = ref<RecommendationJob | null>(null)
const pathEvidenceExpanded = ref(false)
const cityOptions = ['全国', '北京', '上海', '广州', '深圳', '杭州', '南京', '苏州', '成都', '重庆', '武汉', '西安', '长沙', '郑州', '天津', '青岛', '厦门', '合肥', '佛山', '东莞']
const withdrawableStatuses = new Set(['INVITED', 'SUBMITTED', 'VIEWED', 'INTERESTED', 'INTERVIEW'])
let recommendationRequestSeq = 0
let pageScrollLocked = false
let previousHtmlOverflow = ''
let previousBodyOverflow = ''
let previousBodyPaddingRight = ''

function restoredFilterValue(key: string) {
  return recommendationStore.activePayload?.[key]
}

const visibleJobs = computed(() => jobs.value)
const visibleDiagnosticJobs = computed(() => diagnosticJobs.value)
const hasVisibleResults = computed(() => visibleJobs.value.length > 0 || visibleDiagnosticJobs.value.length > 0)
const selectedEnterprise = computed(() => selectedEnterpriseJob.value?.enterprise)
const selectedResume = computed(() => recommendableResumes.value.find((resume) => String(resume.resumeId) === selectedResumeId.value))
const selectedResumeTitle = computed(() => selectedResume.value ? resumeTitle(selectedResume.value) : '')
const selectedResumeName = computed(() => selectedResume.value?.parsedName || selectedResume.value?.name || '')
const sortedPathEvidences = computed(() => [...(selectedEnterpriseJob.value?.graphPathEvidences || [])].sort((left, right) => evidenceRank(right) - evidenceRank(left)))
const visiblePathEvidences = computed(() => pathEvidenceExpanded.value ? sortedPathEvidences.value : sortedPathEvidences.value.slice(0, 5))
const hiddenPathEvidenceCount = computed(() => Math.max(0, sortedPathEvidences.value.length - visiblePathEvidences.value.length))
const coverageOpportunities = computed<CoverageOpportunity[]>(() => {
  const selectedJob = selectedEnterpriseJob.value
  if (!selectedJob) return []

  const alreadyMatched = new Set(selectedJob.matchedSkills.map(skillKey))
  const opportunities = new Map<string, { skill: string; jobNames: Set<string> }>()
  for (const job of jobs.value) {
    if (String(job.id) === String(selectedJob.id)) continue
    const jobSkills = new Set<string>()
    for (const skill of job.missingSkills) {
      const key = skillKey(skill)
      if (!key || alreadyMatched.has(key) || jobSkills.has(key)) continue
      jobSkills.add(key)
      const current = opportunities.get(key) || { skill, jobNames: new Set<string>() }
      current.jobNames.add(job.title)
      opportunities.set(key, current)
    }
  }

  return [...opportunities.values()]
    .map((item) => ({
      skill: item.skill,
      jobCount: item.jobNames.size,
      jobNames: [...item.jobNames]
    }))
    .sort((left, right) => right.jobCount - left.jobCount || left.skill.localeCompare(right.skill, 'zh-CN'))
    .slice(0, 3)
})

watch([jobs, selectedResumeName], ([items, candidateName]) => {
  for (const job of items) {
    if (job.reasoningChain) continue
    job.reasoningChain = buildMatchReasoningFallback(job, candidateName || '候选人', job.title)
  }
}, { immediate: true })

watch(() => recommendationStore.result, (nextResult) => {
  if (!nextResult) return
  jobs.value = nextResult.items.map(normalizeRecommendation).filter(matchesCurrentFilters)
  diagnosticJobs.value = nextResult.diagnosticItems.map(normalizeRecommendation)
}, { immediate: true })

watch(recommendationRunning, (running, wasRunning) => {
  if (running) {
    manualRefreshStatus.value = 'running'
    return
  }
  if (!wasRunning || manualRefreshStatus.value !== 'running') return
  if (recommendationStore.task?.status === 'COMPLETED') {
    manualRefreshCompletedAt.value = new Date().toLocaleTimeString('zh-CN', {
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit'
    })
    manualRefreshStatus.value = 'success'
  } else if (recommendationStore.task?.status === 'FAILED') {
    manualRefreshStatus.value = 'error'
  }
})

watch(() => Boolean(selectedEnterpriseJob.value), (open) => {
  if (open) lockPageScroll()
  else unlockPageScroll()
})

function resumeTitle(resume: ResumeProfile) {
  return resume.title || (resume.name ? `${resume.name}的简历` : `简历 ${resume.resumeId || ''}`)
}

function formatResumeTime(value?: string) {
  if (!value) return '更新时间待同步'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

function levelStyle(score: number) {
  if (score >= 90) {
    return { level: '强推荐', levelClass: 'bg-[#10B981]/10 text-[#10B981] border-[#10B981]/20', stroke: '#10B981' }
  }
  if (score >= 80) {
    return { level: '高匹配', levelClass: 'bg-[#0037b0]/10 text-[#0037b0] border-[#0037b0]/20', stroke: '#0037b0' }
  }
  if (score >= 70) {
    return { level: '良好匹配', levelClass: 'bg-[#0037b0]/10 text-[#0037b0] border-[#0037b0]/20', stroke: '#0037b0' }
  }
  return { level: '可尝试', levelClass: 'bg-[#F59E0B]/10 text-[#F59E0B] border-[#F59E0B]/20', stroke: '#F59E0B' }
}

function normalizeRecommendation(job: JobItem): RecommendationJob {
  const recommendation = job as Partial<RecommendationJob>
  const score = Math.max(0, Math.min(100, Math.round(job.matchRate ?? job.matchScore ?? 0)))
  const style = levelStyle(score)
  const city = job.city || '城市待定'
  const matchedSkills = dedupeSkills(job.matchedSkills || [])
  const matchedKeys = new Set(matchedSkills.map(skillKey))
  const missingSkills = dedupeSkills(job.missingSkills || job.gaps || []).filter((skill) => !matchedKeys.has(skillKey(skill)))
  const missingKeys = new Set(missingSkills.map(skillKey))
  const gapAnalysis = (job.gapAnalysis || []).filter((gap) => !matchedKeys.has(skillKey(gapTitle(gap))))
  const weaknessAnalysis = buildWeaknessAnalysis(job, gapAnalysis, missingSkills)
  const skillCoverageText = skillCoverageSummary(matchedSkills, missingSkills, gapAnalysis)
  const recommendationReasons = normalizeRecommendationReasons(job.recommendationReasons || [], gapAnalysis.length)
  const tags = dedupeSkills(job.tags || [])
    .filter((tag) => !isLocationTag(tag, city))
    .filter((tag) => {
      const key = skillKey(tag)
      return !matchedKeys.has(key) && !missingKeys.has(key)
    })
    .slice(0, 5)
  const applicationStatus = normalizeApplicationStatus(job.applicationStatus)
  const applied = Boolean(job.applied ?? (job.applicationId && applicationStatus !== 'WITHDRAWN'))
  const title = job.title || job.jobName || '未命名职位'
  const reasoningChain = job.reasoningChain || buildMatchReasoningFallback(
    job,
    selectedResumeName.value || '候选人',
    title
  )
  return {
    ...job,
    id: job.jobId ?? job.id,
    jobId: job.jobId ?? job.id,
    title,
    company: job.company || job.enterpriseName || '企业信息待完善',
    salary: job.salary || '薪资面议',
    city,
    match: score,
    level: job.matchLevelText || style.level,
    levelClass: style.levelClass,
    stroke: style.stroke,
    reason: job.reason || job.suggestions?.[0] || '推荐理由暂未生成',
    missing: missingSkills[0] || '',
    matchedSkills,
    missingSkills,
    projectEvidence: job.projectEvidence || [],
    recommendationReasons,
    pathEvidences: job.pathEvidences || [],
    gapAnalysis,
    weaknessAnalysis,
    skillCoverageText,
    scoreFactors: { ...(job.scoreFactors || {}), gapCount: gapAnalysis.length },
    matchPathGraph: job.matchPathGraph,
    reasoningChain,
    detailLoaded: recommendation.detailLoaded,
    detailError: recommendation.detailError || '',
    tags,
    applicationStatus: applicationStatus || job.applicationStatus,
    applicationStatusText: job.applicationStatusText,
    applied: applied && applicationStatus !== 'WITHDRAWN',
    applyError: ''
  }
}

function normalizeRecommendationReasons(reasons: string[], gapCount: number) {
  const result = reasons
    .map((reason) => String(reason || '').trim())
    .filter(Boolean)
    .filter((reason) => !/^仍需补齐\s*\d+\s*项岗位技能缺口$/.test(reason))
  if (gapCount > 0) result.push(`仍需补齐 ${gapCount} 项岗位技能缺口`)
  return [...new Set(result)]
}

function buildWeaknessAnalysis(job: JobItem, gapAnalysis: MatchGap[], missingSkills: string[]) {
  const result: MatchGap[] = []
  const seen = new Set<string>()
  const pushGap = (gap: MatchGap) => {
    const title = gapTitle(gap)
    const key = skillKey(title)
    if (!title || seen.has(key)) return
    seen.add(key)
    result.push(gap)
  }

  gapAnalysis.forEach(pushGap)
  missingSkills.forEach((skill) => pushGap({
    skillName: skill,
    name: skill,
    importance: '技能缺口',
    reason: '岗位要求尚未在简历技能或项目经历中稳定命中'
  }))

  const graphScore = Number(job.graphScore)
  if (Number.isFinite(graphScore) && graphScore > 0 && graphScore < 45) {
    pushGap({
      name: '图谱支撑不足',
      importance: '项目证据和能力方向覆盖偏低',
      reason: `当前匹配路径较少，项目经历、能力方向或加分技能形成的有效支撑还不够充分，图谱命中分为 ${Math.round(graphScore)}。`
    })
  }

  ;(job.weaknesses || []).forEach((weakness) => pushGap({
    name: weakness,
    importance: '规则短板',
    reason: weakness
  }))

  dimensionWeaknesses(job).forEach(pushGap)
  return result.slice(0, 6)
}

function skillCoverageSummary(matchedSkills: string[], missingSkills: string[], gapAnalysis: MatchGap[]) {
  if (missingSkills.length || gapAnalysis.length) {
    const count = missingSkills.length || gapAnalysis.length
    return `仍有 ${count} 项岗位技能需要补强`
  }
  if (matchedSkills.length) return '核心技能基本满足'
  return '技能覆盖信息不足'
}

function dimensionWeaknesses(job: JobItem) {
  return dimensionEntries(job.dimensionScores)
    .map(([key, value]) => {
      const record = asRecord(value)
      const name = textValue(record.name) || dimensionLabel(key)
      const score = Number(record.score)
      if (!Number.isFinite(score) || score >= 75) return null
      return {
        name: `${name}偏低`,
        importance: `${Math.round(score)}分`,
        reason: `${name}维度得分 ${Math.round(score)}，会拉低综合匹配度`
      } as MatchGap
    })
    .filter((item): item is MatchGap => Boolean(item))
}

function dimensionEntries(value: JobItem['dimensionScores']): Array<[string, unknown]> {
  if (!Array.isArray(value)) return Object.entries(value || {})
  return value.map((item) => [dimensionKey(item.category), {
    ...item,
    weightedScore: item.contribution
  }])
}

function dimensionKey(category?: string) {
  const keys: Record<string, string> = {
    SKILL: 'skill',
    PRACTICE: 'project',
    EXPERIENCE: 'experience',
    EDUCATION: 'education',
    CITY: 'city',
    QUALIFICATION: 'certificate'
  }
  return keys[String(category || '').toUpperCase()] || String(category || '').toLowerCase()
}

function isV2Result(item?: JobItem | null) {
  return String(item?.engineVersion || '').toUpperCase().startsWith('V2')
}

function eligibilityLabel(status?: string) {
  const labels: Record<string, string> = { PASS: '准入通过', REVIEW: '需要确认', FAIL: '准入失败', LEGACY: 'V1结果' }
  return labels[String(status || '').toUpperCase()] || '待判断'
}

function eligibilityClass(status?: string) {
  const normalized = String(status || '').toUpperCase()
  if (normalized === 'FAIL') return 'border-[#dc2626]/30 bg-[#fef2f2] text-[#b91c1c]'
  if (normalized === 'REVIEW') return 'border-[#f59e0b]/30 bg-[#fffbeb] text-[#b45309]'
  return 'border-[#10b981]/30 bg-[#ecfdf5] text-[#047857]'
}

function diagnosticStrengths(job: RecommendationJob) {
  const scored = (job.requirementResults || [])
    .filter((item) => String(item.category || '').toUpperCase() === 'SKILL')
    .filter((item) => String(item.fitStatus || '').toUpperCase() === 'SATISFIED' && Number(item.fitScore || 0) >= 70)
    .sort((left, right) => Number(right.fitScore || 0) - Number(left.fitScore || 0))
    .slice(0, 4)
    .map((item) => ({ name: requirementShortName(item), score: Math.round(Number(item.fitScore || 0)) }))
  if (scored.length) return scored
  return job.matchedSkills.slice(0, 4).map((name) => ({ name, score: 0 }))
}

function diagnosticHardBlockers(job: RecommendationJob) {
  return dedupeRequirementTexts((job.missingRequirements || []).filter((item) =>
    String(item.importance || '').toUpperCase() === 'HARD'
      && String(item.fitStatus || '').toUpperCase() === 'FAIL'))
}

function diagnosticReviewGaps(job: RecommendationJob) {
  return dedupeRequirementTexts([...(job.reviewItems || []), ...(job.missingRequirements || [])].filter((item) =>
    String(item.fitStatus || '').toUpperCase() === 'REVIEW'))
}

function dedupeRequirementTexts(items: MatchRequirementResultV2[]) {
  return [...new Set(items.map((item) => item.requirementText || item.canonicalTarget || '').filter(Boolean))].slice(0, 4)
}

function requirementShortName(item: MatchRequirementResultV2) {
  if (item.canonicalTarget) return item.canonicalTarget
  const text = String(item.requirementText || '').trim()
  const knownSkill = ['Java', 'Spring Boot', 'MySQL', 'Redis', 'Vue3', 'Python'].find((skill) => text.toLowerCase().includes(skill.toLowerCase()))
  return knownSkill || text || '已证明能力'
}

function dimensionLabel(key: string) {
  const labels: Record<string, string> = {
    skill: '技能匹配',
    project: '项目经验',
    education: '学历匹配',
    experience: '工作年限',
    city: '城市匹配',
    certificate: '证书加分'
  }
  return labels[key] || key
}

async function loadRecommendableResumes() {
  resumeLoading.value = true
  try {
    recommendableResumes.value = await resumeApi.getRecommendableResumes()
    const defaultResume = recommendableResumes.value.find((resume) => resume.isDefault) || recommendableResumes.value[0]
    const restoredResumeId = String(restoredFilterValue('resumeId') || '')
    selectedResumeId.value = recommendableResumes.value.some((resume) => String(resume.resumeId) === restoredResumeId)
      ? restoredResumeId
      : defaultResume?.resumeId ? String(defaultResume.resumeId) : ''
    needsResume.value = !recommendableResumes.value.length
  } catch (error) {
    recommendableResumes.value = []
    selectedResumeId.value = ''
    if (isResumeRequiredError(error)) needsResume.value = true
    else listError.value = '请求失败'
  } finally {
    resumeLoading.value = false
  }
}

async function initializeRecommendations() {
  recommendationStore.resumeRunningTasks()
  await loadRecommendableResumes()
  if (selectedResumeId.value) await loadRecommendations()
}

async function loadRecommendations(forceRefresh = false) {
  const requestSeq = ++recommendationRequestSeq
  if (!selectedResumeId.value) {
    jobs.value = []
    diagnosticJobs.value = []
    needsResume.value = true
    return
  }
  loading.value = true
  listError.value = ''
  needsResume.value = false
  recommendationDisabled.value = false
  try {
    const payload = {
      resumeId: selectedResumeId.value,
      city: selectedCity.value === '全国' ? '' : selectedCity.value,
      minScore: Number(minScore.value),
      expectedSalaryK: salaryFilterValue(),
      limit: 20
    }
    const result = forceRefresh
      ? await recommendationStore.refreshRecommendations(payload)
      : await recommendationStore.ensureRecommendations(payload)
    if (requestSeq !== recommendationRequestSeq) return
    jobs.value = result.items.map(normalizeRecommendation).filter(matchesCurrentFilters)
    diagnosticJobs.value = result.diagnosticItems.map(normalizeRecommendation)
  } catch (error) {
    if (requestSeq !== recommendationRequestSeq) return
    jobs.value = []
    if (isRecommendationDisabledError(error)) {
      recommendationDisabled.value = true
    } else if (isResumeRequiredError(error)) {
      needsResume.value = true
    } else {
      listError.value = error instanceof Error && error.message ? error.message : '请求失败'
    }
  } finally {
    if (requestSeq === recommendationRequestSeq) loading.value = false
  }
}

async function applyFilters() {
  if (loading.value || !selectedResumeId.value) return
  resumeMenuOpen.value = false
  manualRefreshStatus.value = 'running'
  await loadRecommendations(true)
  if (listError.value || needsResume.value || recommendationDisabled.value) {
    manualRefreshStatus.value = 'error'
    return
  }
  manualRefreshCompletedAt.value = new Date().toLocaleTimeString('zh-CN', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit'
  })
  manualRefreshStatus.value = 'success'
}

function recommendationStageLabel(stage?: string) {
  const labels: Record<string, string> = {
    QUEUED: '推荐任务排队中',
    CHECKING_SAVED_RESULTS: '正在检查最近生成的推荐结果',
    STARTED: '推荐任务已启动',
    RESOLVING_RESUME: '正在读取简历画像与技能标签',
    LOADING_JOBS: '正在读取开放岗位',
    MATCHING_JOBS: '正在计算岗位匹配与图谱链路',
    SORTING_RESULTS: '正在排序筛选推荐结果',
    BUILDING_RESPONSE: '正在整理推荐理由与路径证据',
    COMPLETED: '推荐结果已生成',
    FAILED: '请求失败'
  }
  return labels[String(stage || '')] || '正在生成岗位推荐'
}

function isRecommendationDisabledError(error: unknown) {
  return error instanceof Error && error.message.includes('高优岗位双向推荐授权')
}

function salaryExpectationLabel() {
  return salaryExpectation.value > 0 ? `${salaryExpectation.value}k/月` : '不限'
}

function salaryFilterValue() {
  return salaryExpectation.value > 0 ? salaryExpectation.value : undefined
}

function skillKey(value: unknown) {
  const normalized = String(value || '')
    .trim()
    .toLowerCase()
    .replace(/[\s_\-./\\]+/g, '')
    .replace(/(?<=[a-z\u4e00-\u9fa5])v?\d+$/g, '')
  const aliases: Record<string, string> = {
    springboot: 'springboot',
    spring: 'spring',
    springmvc: 'springmvc',
    mybatisplus: 'mybatisplus',
    elementplus: 'elementplus',
    elementui: 'elementplus',
    vuejs: 'vue',
    vue: 'vue',
    javascript: 'javascript',
    js: 'javascript',
    typescript: 'typescript',
    ts: 'typescript'
  }
  return aliases[normalized] || normalized
}

function dedupeSkills(values: string[]) {
  const seen = new Set<string>()
  const result: string[] = []
  values.forEach((value) => {
    const text = String(value || '').trim()
    const key = skillKey(text)
    if (!text || !key || seen.has(key)) return
    seen.add(key)
    result.push(text)
  })
  return result
}

function resetFilters() {
  selectedCity.value = '全国'
  minScore.value = '0'
  salaryExpectation.value = 0
  manualRefreshStatus.value = 'idle'
  void loadRecommendations()
}

function selectResumeOption(resumeId?: number | string) {
  const nextId = resumeId == null ? '' : String(resumeId)
  const changed = selectedResumeId.value !== nextId
  selectedResumeId.value = nextId
  resumeMenuOpen.value = false
  if (changed) {
    manualRefreshStatus.value = 'idle'
    manualRefreshCompletedAt.value = ''
    jobs.value = []
    diagnosticJobs.value = []
    listError.value = ''
    void loadRecommendations()
  }
}

function closeResumeMenuOnOutsideClick(event: MouseEvent) {
  if (!resumeMenuOpen.value) return
  const target = event.target
  if (target instanceof Node && resumePicker.value?.contains(target)) return
  resumeMenuOpen.value = false
}

function applyingKey(job: RecommendationJob) {
  return String(job.jobId ?? job.id)
}

function normalizeApplicationStatus(status?: string) {
  return String(status || '').trim().toUpperCase()
}

function normalizeLocationText(value?: string) {
  return String(value || '')
    .trim()
    .replace(/\s/g, '')
    .replace(/特别行政区|自治州|地区|省|市|区|县/g, '')
}

function isLocationTag(tag: string, city: string) {
  const normalizedTag = normalizeLocationText(tag)
  const normalizedCity = normalizeLocationText(city)
  if (!normalizedTag) return false
  if (normalizedCity && (normalizedTag === normalizedCity || normalizedTag.includes(normalizedCity) || normalizedCity.includes(normalizedTag))) return true
  return /省|市|区|县|自治州|地区|镇|街道/.test(tag)
}

function matchesSelectedCity(job: RecommendationJob) {
  if (selectedCity.value === '全国') return true
  const selected = normalizeLocationText(selectedCity.value)
  const actual = normalizeLocationText(job.city)
  return Boolean(selected && actual && (selected === actual || actual.includes(selected) || selected.includes(actual)))
}

function salaryToK(value: unknown) {
  const numberValue = Number(value)
  if (!Number.isFinite(numberValue) || numberValue <= 0) return 0
  return numberValue >= 1000 ? numberValue / 1000 : numberValue
}

function parseSalaryTextMaxK(value?: string) {
  const numbers = String(value || '')
    .match(/\d+(?:\.\d+)?/g)
    ?.map((item) => Number(item))
    .filter((item) => Number.isFinite(item) && item > 0) || []
  if (!numbers.length) return 0
  return Math.max(...numbers.map((item) => (item >= 1000 ? item / 1000 : item)))
}

function matchesSalaryExpectation(job: RecommendationJob) {
  const expected = Number(salaryExpectation.value)
  if (!Number.isFinite(expected) || expected <= 0) return true
  const max = salaryToK(job.salaryMax) || parseSalaryTextMaxK(job.salary)
  const min = salaryToK(job.salaryMin)
  if (max > 0) return max >= expected
  if (min > 0) return min >= expected
  return false
}

function matchesCurrentFilters(job: RecommendationJob) {
  return matchesSelectedCity(job) && matchesSalaryExpectation(job)
}

function isApplying(job: RecommendationJob) {
  return applyingJobIds.value.has(applyingKey(job))
}

function isWithdrawing(job: RecommendationJob) {
  return withdrawingJobIds.value.has(applyingKey(job))
}

function setApplying(job: RecommendationJob, value: boolean) {
  const next = new Set(applyingJobIds.value)
  if (value) next.add(applyingKey(job))
  else next.delete(applyingKey(job))
  applyingJobIds.value = next
}

function setWithdrawing(job: RecommendationJob, value: boolean) {
  const next = new Set(withdrawingJobIds.value)
  if (value) next.add(applyingKey(job))
  else next.delete(applyingKey(job))
  withdrawingJobIds.value = next
}

function hasVisibleApplication(job: RecommendationJob) {
  return Boolean(job.applicationId && normalizeApplicationStatus(job.applicationStatus) !== 'WITHDRAWN' && job.applied)
}

function canWithdraw(job: RecommendationJob) {
  return Boolean(job.applicationId && withdrawableStatuses.has(normalizeApplicationStatus(job.applicationStatus)))
}

function applicationLabel(job: RecommendationJob) {
  return job.applicationStatusText || '已投递'
}

async function apply(job: RecommendationJob) {
  if (job.diagnosticOnly || String(job.eligibilityStatus || '').toUpperCase() === 'FAIL') return
  job.applyError = ''
  setApplying(job, true)
  try {
    const application = await applicationApi.apply(job.jobId ?? job.id)
    job.applicationId = application.applicationId
    job.applicationStatus = application.status
    job.applicationStatusText = application.statusText ?? application.statusLabel
    job.applied = normalizeApplicationStatus(application.status) !== 'WITHDRAWN'
    confirmingApplyId.value = ''
  } catch {
    job.applyError = '请求失败'
  } finally {
    setApplying(job, false)
  }
}

function requestApply(job: RecommendationJob) {
  if (job.diagnosticOnly || String(job.eligibilityStatus || '').toUpperCase() === 'FAIL') return
  job.applyError = ''
  confirmingApplyId.value = applyingKey(job)
}

function cancelApply() {
  confirmingApplyId.value = ''
}

async function cancelApplied(job: RecommendationJob) {
  job.applyError = ''
  if (!job.applicationId || !canWithdraw(job) || isWithdrawing(job)) {
    job.applyError = '请求失败'
    return
  }
  setWithdrawing(job, true)
  try {
    const application = await applicationApi.withdraw(job.applicationId)
    job.applicationStatus = application.status || 'WITHDRAWN'
    job.applicationStatusText = application.statusText || application.statusLabel || '已撤销'
    job.applied = false
    confirmingApplyId.value = ''
  } catch {
    job.applyError = '请求失败'
  } finally {
    setWithdrawing(job, false)
  }
}

function isConfirmingApply(job: RecommendationJob) {
  return confirmingApplyId.value === applyingKey(job)
}

function lockPageScroll() {
  if (pageScrollLocked) return
  const scrollbarWidth = Math.max(0, window.innerWidth - document.documentElement.clientWidth)
  previousHtmlOverflow = document.documentElement.style.overflow
  previousBodyOverflow = document.body.style.overflow
  previousBodyPaddingRight = document.body.style.paddingRight
  document.documentElement.style.overflow = 'hidden'
  document.body.style.overflow = 'hidden'
  if (scrollbarWidth > 0) document.body.style.paddingRight = `${scrollbarWidth}px`
  pageScrollLocked = true
}

function unlockPageScroll() {
  if (!pageScrollLocked) return
  document.documentElement.style.overflow = previousHtmlOverflow
  document.body.style.overflow = previousBodyOverflow
  document.body.style.paddingRight = previousBodyPaddingRight
  pageScrollLocked = false
}

async function openEnterprise(job: RecommendationJob) {
  selectedEnterpriseJob.value = job
  pathEvidenceExpanded.value = false
  if (!job.resumeId || !job.jobId || job.detailLoaded || job.detailLoading) return
  job.detailLoading = true
  job.detailError = ''
  try {
    Object.assign(job, normalizeRecommendation(await jobApi.matchDetail(job.resumeId, job.jobId)), { detailLoaded: true })
  } catch {
    job.detailError = '请求失败'
  } finally {
    job.detailLoading = false
  }
}

function closeEnterprise() {
  selectedEnterpriseJob.value = null
  pathEvidenceExpanded.value = false
}

function evidenceText(evidence: MatchEvidence) {
  return evidence.snippet || evidence.field || '路径证据'
}

function evidenceRank(evidence: MatchEvidence) {
  const typeRank: Record<string, number> = {
    skill: 40,
    project: 34,
    ability: 28,
    city: 20,
    GRAPH: 18,
    RULE: 12
  }
  const weight = Number(evidence.weight)
  return (Number.isFinite(weight) ? weight * 100 : 0) + (typeRank[String(evidence.field || evidence.type || '')] || 0)
}

function gapTitle(gap: MatchGap) {
  return gap.skillName || gap.name || '能力缺口'
}

function numberFactor(job: RecommendationJob | null | undefined, key: string) {
  const value = job?.scoreFactors?.[key]
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric : 0
}

function matchPathCount(job: RecommendationJob | null | undefined) {
  const explicit = numberFactor(job, 'pathCount')
  if (explicit) return explicit
  return numberFactor(job, 'skillPathCount') + numberFactor(job, 'projectPathCount') + numberFactor(job, 'cityPathCount') + numberFactor(job, 'abilityPathCount')
}

function matchEvidenceCount(job: RecommendationJob | null | undefined) {
  return numberFactor(job, 'evidenceCount') || job?.graphPathEvidences?.length || 0
}

function textValue(value: unknown) {
  return String(value || '').trim()
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {}
}

onMounted(() => {
  document.addEventListener('click', closeResumeMenuOnOutsideClick)
  const restoredCity = String(restoredFilterValue('city') || '')
  selectedCity.value = restoredCity && cityOptions.includes(restoredCity) ? restoredCity : '全国'
  minScore.value = String(restoredFilterValue('minScore') ?? '0')
  salaryExpectation.value = Number(restoredFilterValue('expectedSalaryK') || 0)
  if (recommendationStore.running) manualRefreshStatus.value = 'running'
  void initializeRecommendations()
})

onBeforeUnmount(() => {
  document.removeEventListener('click', closeResumeMenuOnOutsideClick)
  recommendationRequestSeq += 1
  unlockPageScroll()
})
</script>

<template>
  <div class="flex min-h-[calc(100vh-64px-48px)] flex-col bg-[#f8f9ff] text-[#121c2a]">
    <div class="mb-6">
      <h2 class="text-[24px] font-semibold leading-8 text-[#121c2a]">AI 岗位推荐</h2>
      <p class="mt-1 text-[14px] leading-[22px] text-[#434655]">基于候选人画像为您智能匹配最适合的岗位</p>
    </div>

    <div v-if="needsResume" class="grid flex-1 place-items-center px-6 py-10">
      <section class="w-full max-w-xl rounded-lg border border-[#c4c5d7] bg-white px-8 py-10 text-center shadow-sm">
        <div class="mx-auto grid h-20 w-20 place-items-center rounded-full bg-[#eff4ff] text-[#0037b0]">
          <UploadCloud class="h-10 w-10" />
        </div>
        <h2 class="mt-6 text-[24px] font-semibold leading-8 text-[#121c2a]">请先上传并解析一份我的简历</h2>
        <p class="mx-auto mt-3 max-w-md text-[14px] leading-[22px] text-[#434655]">AI 岗位推荐只使用“我的简历”进行匹配，请先到简历中心上传并解析本人简历。</p>
        <RouterLink class="mt-6 inline-flex items-center justify-center rounded-lg bg-[#1d4ed8] px-5 py-2.5 text-[14px] font-semibold leading-[22px] text-white transition hover:bg-[#0037b0]" to="/personal/resume">
          前往简历中心
        </RouterLink>
      </section>
    </div>

    <div v-else-if="recommendationDisabled" class="grid flex-1 place-items-center px-6 py-10">
      <section class="w-full max-w-xl rounded-lg border border-[#c4c5d7] bg-white px-8 py-10 text-center shadow-sm">
        <div class="mx-auto grid h-20 w-20 place-items-center rounded-full bg-[#eff4ff] text-[#0037b0]">
          <Sparkles class="h-10 w-10" />
        </div>
        <h2 class="mt-6 text-[24px] font-semibold leading-8 text-[#121c2a]">推荐授权已关闭</h2>
        <p class="mx-auto mt-3 max-w-md text-[14px] leading-[22px] text-[#434655]">开启“高优岗位双向推荐授权”后，系统才能根据您的能力画像生成岗位推荐。</p>
        <RouterLink class="mt-6 inline-flex items-center justify-center rounded-lg bg-[#1d4ed8] px-5 py-2.5 text-[14px] font-semibold leading-[22px] text-white transition hover:bg-[#0037b0]" to="/personal/profile">
          前往个人中心
        </RouterLink>
      </section>
    </div>

    <div v-else class="flex flex-1 items-start gap-6">
      <aside class="sticky top-[88px] w-80 shrink-0 rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
        <h3 class="mb-6 flex items-center gap-2 text-[20px] font-semibold leading-7 text-[#121c2a]"><Filter class="h-5 w-5 text-[#0037b0]" />筛选条件</h3>
        <div class="space-y-6">
          <div class="block">
            <span class="mb-2 block text-[14px] font-semibold leading-[22px] text-[#121c2a]">用于匹配的简历</span>
            <div ref="resumePicker" class="relative">
              <button class="flex w-full items-center justify-between gap-3 rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] px-4 py-2 text-left text-[14px] leading-[22px] text-[#121c2a] outline-none transition hover:border-[#0037b0] focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15 disabled:cursor-not-allowed disabled:opacity-60" type="button" :disabled="resumeLoading || loading" :aria-expanded="resumeMenuOpen" @click="resumeMenuOpen = !resumeMenuOpen">
                <span class="min-w-0 flex-1 truncate">{{ selectedResume ? `${resumeTitle(selectedResume)}${selectedResume.isDefault ? '（默认）' : ''}` : '请选择简历' }}</span>
                <ChevronDown :class="['h-4 w-4 shrink-0 text-[#747686] transition-transform', resumeMenuOpen && 'rotate-180']" />
              </button>
              <div v-if="resumeMenuOpen" class="absolute left-0 right-0 top-[calc(100%+4px)] z-30 overflow-hidden rounded-lg border border-[#c4c5d7] bg-white py-1 shadow-xl">
                <button v-for="resume in recommendableResumes" :key="resume.resumeId" class="flex w-full items-center justify-between gap-3 px-4 py-2 text-left text-[14px] leading-[22px] text-[#121c2a] transition hover:bg-[#eff4ff]" type="button" :class="selectedResumeId === String(resume.resumeId) && 'bg-[#e6eeff] font-semibold text-[#0037b0]'" @click="selectResumeOption(resume.resumeId)">
                  <span class="min-w-0 flex-1 truncate">{{ resumeTitle(resume) }}{{ resume.isDefault ? '（默认）' : '' }}</span>
                  <Check v-if="selectedResumeId === String(resume.resumeId)" class="h-4 w-4 shrink-0" />
                </button>
              </div>
            </div>
            <span v-if="selectedResume" class="mt-2 block text-[12px] leading-[18px] text-[#434655]">当前基于：{{ selectedResumeTitle }} · {{ formatResumeTime(selectedResume.updatedAt) }}</span>
          </div>

          <label class="block">
            <span class="mb-2 block text-[14px] font-semibold leading-[22px] text-[#121c2a]">工作城市</span>
            <span class="relative block">
              <MapPin class="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[#434655]" />
              <select v-model="selectedCity" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] py-2 pl-10 pr-4 text-[14px] leading-[22px] text-[#121c2a] outline-none focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15">
                <option v-for="city in cityOptions" :key="city">{{ city }}</option>
              </select>
            </span>
          </label>

          <div>
            <div class="mb-2 flex items-center justify-between gap-3"><span class="text-[14px] font-semibold leading-[22px] text-[#121c2a]">薪资期待</span><span class="shrink-0 font-mono text-[14px] font-medium leading-5 text-[#0037b0]">当前期望 {{ salaryExpectationLabel() }}</span></div>
            <input v-model.number="salaryExpectation" class="h-2 w-full cursor-pointer accent-[#0037b0]" max="100" min="0" step="5" type="range" />
            <div class="mt-1 flex justify-between text-[12px] leading-[18px] text-[#434655]"><span>不限</span><span>100k+</span></div>
          </div>

          <label class="block">
            <span class="mb-2 block text-[14px] font-semibold leading-[22px] text-[#121c2a]">最低匹配分数</span>
            <select v-model="minScore" class="w-full rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] px-4 py-2 text-[14px] leading-[22px] text-[#121c2a] outline-none focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15">
              <option value="0">全部推荐岗位</option>
              <option value="90">90% 及以上 (极高匹配)</option>
              <option value="80">80% 及以上 (高匹配)</option>
              <option value="70">70% 及以上 (一般匹配)</option>
            </select>
          </label>

          <div class="border-t border-[#c4c5d7] pt-4">
            <button class="flex w-full items-center justify-center gap-2 rounded-lg bg-[#0037b0] py-2 text-[14px] leading-[22px] text-white transition hover:bg-[#0039b5] disabled:cursor-wait disabled:bg-[#8aa3d8]" type="button" :disabled="loading || recommendationRunning || !selectedResumeId" title="忽略缓存并按当前条件重新匹配" @click="applyFilters"><Search class="h-4 w-4" />{{ manualRefreshStatus === 'running' ? `重新匹配中${recommendationRunning ? ` ${recommendationProgress}%` : ''}` : '应用筛选' }}</button>
            <p v-if="manualRefreshStatus === 'running'" class="mt-2 text-center text-[12px] leading-[18px] text-[#0037b0]">{{ recommendationRunning ? recommendationStage : '正在创建推荐任务' }}，切换页面后仍会继续</p>
            <p v-else-if="manualRefreshStatus === 'success'" class="mt-2 text-center text-[12px] leading-[18px] text-[#15803d]">已于 {{ manualRefreshCompletedAt }} 重新匹配</p>
            <p v-else-if="manualRefreshStatus === 'error'" class="mt-2 text-center text-[12px] leading-[18px] text-[#ba1a1a]">重新匹配失败，请再次尝试</p>
            <button class="mt-3 flex w-full items-center justify-center gap-2 rounded-lg border border-[#0037b0] py-2 text-[14px] leading-[22px] text-[#0037b0] transition hover:bg-[#eff4ff] disabled:cursor-wait disabled:border-[#8aa3d8] disabled:text-[#8aa3d8]" :disabled="loading" @click="resetFilters"><RotateCcw class="h-4 w-4" />重置</button>
          </div>
        </div>
      </aside>

      <section class="grid flex-1 grid-cols-1 gap-6 xl:grid-cols-2">
        <div v-if="selectedResume" class="col-span-full rounded-xl border border-[#d9e3f6] bg-white px-5 py-4 shadow-sm">
          <p class="text-[13px] font-semibold text-[#0037b0]">当前匹配简历</p>
          <h3 class="mt-1 text-[18px] font-semibold text-[#121c2a]">{{ selectedResumeTitle }}</h3>
          <p class="mt-1 text-[13px] text-[#434655]">推荐结果会根据所选简历重新计算，样例简历不会参与岗位推荐。</p>
        </div>
        <div v-if="loading && hasVisibleResults" class="col-span-full flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[#bfdbfe] bg-[#eff6ff] px-4 py-3 text-[#1d4ed8]">
          <div>
            <p class="text-[13px] font-semibold">正在后台更新推荐结果</p>
            <p class="mt-0.5 text-[11px] leading-4 text-[#64748b]">当前先展示最近一次成功结果，离开本页面不会中断匹配任务。</p>
          </div>
          <span class="font-mono text-[13px] font-semibold">{{ recommendationProgress }}%</span>
        </div>

        <div v-if="listError && hasVisibleResults" class="col-span-full rounded-lg border border-[#fde68a] bg-[#fffbeb] px-4 py-3 text-[12px] leading-5 text-[#92400e]">后台更新暂时失败，当前继续展示最近一次成功结果。</div>

        <div v-if="listError && !hasVisibleResults" class="col-span-full rounded-xl border border-[#ffdad6] bg-[#fff8f7] p-8 text-center shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
          <p class="text-[18px] font-bold text-[#ba1a1a]">请求失败</p>
        </div>

        <div v-else-if="loading && !hasVisibleResults" class="col-span-full rounded-xl border border-[#c4c5d7] bg-white px-8 py-7 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
          <div class="mx-auto max-w-xl">
            <div class="mb-3 flex items-center justify-between gap-4">
              <div>
                <p class="text-[16px] font-semibold leading-6 text-[#121c2a]">正在生成岗位推荐</p>
                <p class="mt-1 text-[13px] leading-5 text-[#434655]">{{ recommendationStage }}</p>
                <p v-if="recommendationTaskId" class="mt-1 font-mono text-[11px] leading-4 text-[#747686]">任务 {{ recommendationTaskId.slice(0, 8) }}</p>
              </div>
              <span class="font-mono text-[18px] font-semibold leading-7 text-[#0037b0]">{{ recommendationProgress }}%</span>
            </div>
            <div class="h-2.5 overflow-hidden rounded-full bg-[#d9e3f6]">
              <div class="h-full rounded-full bg-[#1d4ed8] transition-all duration-500 ease-out" :style="{ width: `${recommendationProgress}%` }" />
            </div>
            <p class="mt-3 text-[12px] leading-[18px] text-[#747686]">任务创建后会按已处理岗位数量和 Neo4j 图谱链路生成阶段实时更新。</p>
          </div>
        </div>

        <div v-else-if="!hasVisibleResults" class="col-span-full rounded-xl border border-[#c4c5d7] bg-white p-8 text-center shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)]">
          <p class="text-[16px] font-semibold text-[#434655]">暂无推荐岗位</p>
        </div>

        <template v-else>
          <article v-for="job in visibleJobs" :key="job.id" class="group flex cursor-pointer flex-col justify-between rounded-xl border border-[#c4c5d7] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.1)] transition-all duration-200 hover:-translate-y-1 hover:shadow-lg" @click="openEnterprise(job)">
            <div>
              <div class="mb-4 flex items-start justify-between gap-4">
                <div>
                  <h4 class="text-[20px] font-semibold leading-7 text-[#121c2a] transition-colors group-hover:text-[#0037b0]">{{ job.title }}</h4>
                  <div class="mt-2 flex flex-wrap items-center gap-2 text-[14px] leading-[22px] text-[#434655]">
                    <span class="font-mono font-medium text-[#F59E0B]">{{ job.salary }}</span>
                    <span class="text-[#c4c5d7]">|</span>
                    <span class="inline-flex items-center gap-1 text-[#434655]"><MapPin class="h-4 w-4" />{{ job.city }}</span>
                    <span class="text-[#c4c5d7]">|</span>
                    <button type="button" class="inline-flex items-center gap-1 rounded px-1 text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0]" @click.stop="openEnterprise(job)"><Building2 class="h-4 w-4" />{{ job.company }}</button>
                  </div>
                </div>
                <div class="flex flex-col items-center">
                  <svg class="h-16 w-16" viewBox="0 0 36 36">
                    <path d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831" fill="none" stroke="#d9e3f6" stroke-width="3.8" />
                    <path d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831" fill="none" :stroke="job.stroke" stroke-width="3.8" stroke-linecap="round" :stroke-dasharray="`${job.match}, 100`" />
                    <text x="18" y="20.35" text-anchor="middle" class="fill-[#121c2a] text-[5px] font-bold">{{ job.match }}%</text>
                  </svg>
                  <span :class="['mt-1 rounded border px-2 py-0.5 text-[10px] font-medium', job.levelClass]">{{ job.level }}</span>
                  <span v-if="isV2Result(job)" :class="['mt-1 rounded border px-2 py-0.5 text-[10px] font-medium', eligibilityClass(job.eligibilityStatus)]">{{ eligibilityLabel(job.eligibilityStatus) }}</span>
                </div>
              </div>

              <div class="mb-3 rounded-lg border border-[#d9e3f6] bg-[#eff4ff] p-3">
                <p class="flex items-start gap-2 text-[12px] leading-[18px] text-[#434655]"><Sparkles class="mt-0.5 h-4 w-4 shrink-0 text-[#0037b0]" />{{ job.recommendationReasons[0] || job.reason }}</p>
                <p v-if="job.ruleScore !== undefined || job.graphScore !== undefined" class="mt-2 text-[11px] leading-4 text-[#747686]">综合 {{ job.match }}% · 规则分 {{ Math.round(job.ruleScore || 0) }} · 图谱命中分 {{ Math.round(job.graphScore || 0) }}</p>
              </div>
              <div v-if="job.graphPathEvidences?.length" class="mb-3 rounded-lg border border-[#d9e3f6] bg-white p-3">
                <p class="mb-2 text-[12px] font-semibold text-[#121c2a]">Neo4j 关系链路证据</p>
                <ul class="space-y-1 text-[12px] leading-[18px] text-[#434655]">
                  <li v-for="evidence in job.graphPathEvidences.slice(0, 2)" :key="evidenceText(evidence)">{{ evidenceText(evidence) }}</li>
                </ul>
              </div>
              <div v-if="job.projectEvidence.length" class="mb-3 rounded-lg border border-[#d9e3f6] bg-white p-3">
                <p class="mb-2 text-[12px] font-semibold text-[#121c2a]">项目支撑依据</p>
                <ul class="space-y-1 text-[12px] leading-[18px] text-[#434655]">
                  <li v-for="evidence in job.projectEvidence" :key="evidence">{{ evidence }}</li>
                </ul>
              </div>
            </div>

            <div class="mt-auto border-t border-[#c4c5d7]/50 pt-3">
              <div class="mb-4 flex flex-wrap gap-2">
                <span v-if="job.missing" class="inline-flex items-center gap-1 rounded-full border border-[#ba1a1a]/20 bg-[#ffdad6] px-2.5 py-1 text-[11px] text-[#93000a]"><TriangleAlert class="h-3 w-3" />缺失：{{ job.missing }}</span>
                <span v-for="skill in job.matchedSkills.slice(0, 4)" :key="`hit-${skill}`" class="rounded-full border border-[#10B981]/20 bg-[#10B981]/10 px-2.5 py-1 text-[11px] text-[#047857]">命中：{{ skill }}</span>
                <span v-for="skill in job.missingSkills.slice(0, 3)" :key="`miss-${skill}`" class="rounded-full border border-[#ba1a1a]/20 bg-[#ffdad6] px-2.5 py-1 text-[11px] text-[#93000a]">缺失：{{ skill }}</span>
                <span class="rounded-full border border-[#c4c5d7]/30 bg-[#d9e3f6] px-2.5 py-1 text-[11px] text-[#434655]">{{ job.city }}</span>
                <span v-for="tag in job.tags" :key="tag" class="rounded-full border border-[#c4c5d7]/30 bg-[#d9e3f6] px-2.5 py-1 text-[11px] text-[#434655]">{{ tag }}</span>
              </div>
              <div v-if="hasVisibleApplication(job)" class="flex gap-3">
                <button disabled class="flex flex-1 items-center justify-center gap-2 rounded-lg bg-[#dce2f3] py-2 text-[14px] font-semibold leading-[22px] text-[#5e6572]">
                  <Wallet class="h-4 w-4" />{{ isWithdrawing(job) ? '撤销中' : applicationLabel(job) }}
                </button>
                <button v-if="canWithdraw(job)" class="flex items-center justify-center gap-2 rounded-lg border border-[#c4c5d7] px-4 py-2 text-[14px] font-semibold leading-[22px] text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0] disabled:cursor-wait disabled:text-[#8a93a4]" :disabled="isWithdrawing(job)" @click.stop="cancelApplied(job)">
                  <X class="h-4 w-4" />{{ isWithdrawing(job) ? '取消中' : '取消' }}
                </button>
              </div>
              <div v-else-if="isConfirmingApply(job)" class="grid grid-cols-[1fr_auto] gap-3">
                <button :disabled="isApplying(job)" class="flex items-center justify-center gap-2 rounded-lg bg-[#1d4ed8] py-2 text-[14px] font-semibold leading-[22px] text-white transition hover:bg-[#0037b0] disabled:cursor-wait disabled:bg-[#8aa3d8]" @click.stop="apply(job)">
                  <Check class="h-4 w-4" />{{ isApplying(job) ? '投递中' : '确认投递' }}
                </button>
                <button :disabled="isApplying(job)" class="flex items-center justify-center gap-2 rounded-lg border border-[#c4c5d7] px-4 py-2 text-[14px] font-semibold leading-[22px] text-[#434655] transition hover:bg-[#eff4ff] disabled:cursor-wait disabled:text-[#8a93a4]" @click.stop="cancelApply">
                  <X class="h-4 w-4" />取消
                </button>
              </div>
              <button v-else :disabled="isApplying(job)" class="flex w-full items-center justify-center gap-2 rounded-lg bg-[#1d4ed8] py-2 text-[14px] font-semibold leading-[22px] text-white transition hover:bg-[#0037b0] disabled:cursor-wait disabled:bg-[#8aa3d8]" @click.stop="requestApply(job)">
                <Wallet class="h-4 w-4" />{{ isApplying(job) ? '投递中' : '立即投递' }}
              </button>
              <p v-if="job.applyError" class="mt-2 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-3 py-2 text-center text-[13px] font-semibold text-[#ba1a1a]">请求失败</p>
            </div>
          </article>

          <div v-if="visibleDiagnosticJobs.length" class="col-span-full mt-2 border-t border-[#c4c5d7] pt-6">
            <div class="flex flex-wrap items-end justify-between gap-3">
              <div>
                <p class="text-[13px] font-semibold text-[#b91c1c]">能力诊断</p>
                <h3 class="mt-1 text-[20px] font-semibold leading-7 text-[#121c2a]">能力有匹配，但未通过岗位准入</h3>
                <p class="mt-1 text-[13px] leading-5 text-[#434655]">这些结果不进入正常推荐排序，也不能投递；保留它们是为了说明能力得分和硬门槛判断是两套独立结论。</p>
              </div>
              <span class="rounded-md border border-[#fecaca] bg-[#fef2f2] px-3 py-1.5 text-[12px] font-semibold text-[#b91c1c]">仅供诊断</span>
            </div>
          </div>

          <article v-for="job in visibleDiagnosticJobs" :key="`diagnostic-${job.id}`" class="group flex cursor-pointer flex-col justify-between rounded-xl border border-[#f1b8b8] bg-white p-6 shadow-[0_4px_6px_-1px_rgb(0,0,0,0.08)] transition hover:border-[#dc2626]/50 hover:shadow-md" @click="openEnterprise(job)">
            <div>
              <div class="flex items-start justify-between gap-4">
                <div class="min-w-0">
                  <div class="flex flex-wrap items-center gap-2">
                    <h4 class="text-[20px] font-semibold leading-7 text-[#121c2a] group-hover:text-[#0037b0]">{{ job.title }}</h4>
                    <span class="rounded border border-[#dc2626]/30 bg-[#fef2f2] px-2 py-0.5 text-[10px] font-semibold text-[#b91c1c]">准入失败</span>
                  </div>
                  <div class="mt-2 flex flex-wrap items-center gap-2 text-[14px] leading-[22px] text-[#434655]">
                    <span class="font-mono font-medium text-[#f59e0b]">{{ job.salary }}</span>
                    <span class="text-[#c4c5d7]">|</span>
                    <span class="inline-flex items-center gap-1"><MapPin class="h-4 w-4" />{{ job.city }}</span>
                    <span class="text-[#c4c5d7]">|</span>
                    <span class="inline-flex items-center gap-1"><Building2 class="h-4 w-4" />{{ job.company }}</span>
                  </div>
                </div>
                <div class="shrink-0 text-right">
                  <p class="font-mono text-[28px] font-semibold leading-8 text-[#121c2a]">{{ job.match }}</p>
                  <p class="text-[11px] leading-4 text-[#747686]">诊断综合分</p>
                </div>
              </div>

              <div v-if="diagnosticStrengths(job).length" class="mt-4 rounded-lg border border-[#bbf7d0] bg-[#f0fdf4] p-3">
                <p class="text-[12px] font-semibold text-[#166534]">已证明的能力</p>
                <div class="mt-2 flex flex-wrap gap-2">
                  <span v-for="strength in diagnosticStrengths(job)" :key="`${job.id}-${strength.name}`" class="rounded-full border border-[#86efac] bg-white px-2.5 py-1 text-[11px] font-semibold text-[#166534]">
                    {{ strength.name }}{{ strength.score ? ` ${strength.score}分` : '' }}
                  </span>
                </div>
              </div>

              <div v-if="diagnosticHardBlockers(job).length" class="mt-3 rounded-lg border border-[#fecaca] bg-[#fef2f2] p-3">
                <p class="flex items-center gap-1.5 text-[12px] font-semibold text-[#b91c1c]"><TriangleAlert class="h-4 w-4" />硬门槛未通过</p>
                <ul class="mt-2 space-y-1 text-[12px] leading-[18px] text-[#7f1d1d]">
                  <li v-for="item in diagnosticHardBlockers(job)" :key="`${job.id}-hard-${item}`">{{ item }}</li>
                </ul>
              </div>

              <div v-if="diagnosticReviewGaps(job).length" class="mt-3 rounded-lg border border-[#fde68a] bg-[#fffbeb] p-3">
                <p class="text-[12px] font-semibold text-[#92400e]">证据不足或明确缺失</p>
                <div class="mt-2 flex flex-wrap gap-2">
                  <span v-for="item in diagnosticReviewGaps(job)" :key="`${job.id}-review-${item}`" class="rounded-full border border-[#fcd34d] bg-white px-2.5 py-1 text-[11px] text-[#92400e]">{{ item }}</span>
                </div>
              </div>
            </div>

            <div class="mt-4 border-t border-[#f1b8b8] pt-3">
              <button type="button" disabled class="flex w-full cursor-not-allowed items-center justify-center gap-2 rounded-lg bg-[#e5e7eb] py-2 text-[14px] font-semibold leading-[22px] text-[#6b7280]">
                <TriangleAlert class="h-4 w-4" />仅供能力诊断，暂不可投递
              </button>
              <p class="mt-2 text-center text-[11px] leading-4 text-[#747686]">点击卡片可查看完整评分、证据链与准入失败原因</p>
            </div>
          </article>
        </template>
      </section>
    </div>

    <div v-if="selectedEnterpriseJob" class="fixed inset-0 z-50 flex items-center justify-center bg-[#0f172a]/45 px-4 py-6" @wheel.self.prevent>
      <section class="flex max-h-[calc(100vh-48px)] w-full max-w-2xl flex-col overflow-hidden rounded-xl border border-[#c4c5d7] bg-white shadow-2xl">
        <header class="shrink-0 flex items-start justify-between gap-4 border-b border-[#d9e3f6] px-6 py-5">
          <div>
            <p class="text-[13px] font-semibold leading-5 text-[#0037b0]">企业信息</p>
            <h3 class="mt-1 text-[22px] font-semibold leading-8 text-[#121c2a]">{{ selectedEnterprise?.enterpriseName || selectedEnterpriseJob.company }}</h3>
          </div>
          <button class="rounded-lg p-2 text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0]" type="button" @click="closeEnterprise">
            <X class="h-5 w-5" />
          </button>
        </header>

        <div class="modal-scroll grid flex-1 gap-4 overflow-y-auto px-6 py-5 sm:grid-cols-2">
          <div v-if="selectedEnterpriseJob.detailError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-semibold leading-[22px] text-[#ba1a1a] sm:col-span-2">请求失败</div>
          <div v-if="selectedEnterpriseJob.diagnosticOnly" class="rounded-lg border border-[#fecaca] bg-[#fef2f2] px-4 py-3 sm:col-span-2">
            <p class="flex items-center gap-2 text-[14px] font-semibold leading-[22px] text-[#b91c1c]"><TriangleAlert class="h-4 w-4" />该岗位仅用于能力诊断，不进入推荐排序，也不能投递</p>
            <p class="mt-1 text-[12px] leading-[18px] text-[#7f1d1d]">综合得分仍会如实保留，但任一硬门槛失败都会维持准入失败。</p>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">综合匹配度</p>
            <p class="mt-1 text-[20px] font-semibold leading-7 text-[#121c2a]">{{ selectedEnterpriseJob.match }}%</p>
          </div>
          <div v-if="isV2Result(selectedEnterpriseJob)" class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">准入与证据</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">{{ eligibilityLabel(selectedEnterpriseJob.eligibilityStatus) }}</p>
            <p class="text-[12px] leading-[18px] text-[#434655]">可信度 {{ Math.round(selectedEnterpriseJob.confidenceScore || 0) }} · 完整度 {{ Math.round(selectedEnterpriseJob.completenessScore || 0) }}</p>
          </div>
          <div v-else class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">分项得分</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">规则分 {{ Math.round(selectedEnterpriseJob.ruleScore || 0) }} · 图谱命中分 {{ Math.round(selectedEnterpriseJob.graphScore || 0) }}</p>
          </div>
          <div v-if="isV2Result(selectedEnterpriseJob)" class="min-w-0 sm:col-span-2">
            <MatchV2Breakdown class="h-auto w-full" :result="selectedEnterpriseJob" />
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4 sm:col-span-2">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">Neo4j 链路证据</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">发现 {{ matchPathCount(selectedEnterpriseJob) }} 条有效匹配链路，生成 {{ matchEvidenceCount(selectedEnterpriseJob) }} 条解释证据</p>
          </div>
          <div v-if="selectedEnterpriseJob.reasoningChain" class="min-w-0 sm:col-span-2">
            <MatchReasoningChain
              class="w-full"
              :chain="selectedEnterpriseJob.reasoningChain"
              :candidate-label="selectedResumeName || selectedEnterpriseJob.reasoningChain.candidateName || '候选人'"
              :job-label="selectedEnterpriseJob.title"
              :match-path-graph="selectedEnterpriseJob.matchPathGraph"
              :loading="selectedEnterpriseJob.detailLoading"
            />
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#eff4ff] p-4 sm:col-span-2">
            <p class="text-[12px] font-semibold leading-[18px] text-[#0037b0]">智能推荐理由</p>
            <ul class="mt-2 space-y-1 text-[14px] leading-[22px] text-[#434655]">
              <li v-for="reason in selectedEnterpriseJob.recommendationReasons" :key="reason">{{ reason }}</li>
              <li v-if="!selectedEnterpriseJob.recommendationReasons.length">{{ selectedEnterpriseJob.reason || '暂无推荐理由' }}</li>
            </ul>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-white p-4 sm:col-span-2">
            <div class="flex items-center justify-between gap-3">
              <p class="text-[12px] font-semibold leading-[18px] text-[#0037b0]">匹配路径证据</p>
              <button
                v-if="sortedPathEvidences.length > 5"
                type="button"
                class="shrink-0 rounded-md border border-[#d9e3f6] px-2.5 py-1 text-[12px] font-semibold leading-4 text-[#0037b0] transition hover:bg-[#eff4ff]"
                @click="pathEvidenceExpanded = !pathEvidenceExpanded"
              >
                {{ pathEvidenceExpanded ? '收起' : `展开全部 ${sortedPathEvidences.length} 条` }}
              </button>
            </div>
            <ul class="mt-2 space-y-1 text-[14px] leading-[22px] text-[#434655]">
              <li v-for="evidence in visiblePathEvidences" :key="evidenceText(evidence)">{{ evidenceText(evidence) }}</li>
              <li v-if="!sortedPathEvidences.length">暂无路径证据</li>
            </ul>
            <p v-if="hiddenPathEvidenceCount" class="mt-2 text-[12px] leading-[18px] text-[#747686]">已默认展示最重要的 5 条，还有 {{ hiddenPathEvidenceCount }} 条可展开查看。</p>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-white p-4 sm:col-span-2">
            <p class="text-[12px] font-semibold leading-[18px] text-[#0037b0]">匹配短板分析</p>
            <div class="mt-3 grid gap-3 sm:grid-cols-[180px_1fr]">
              <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] px-3 py-2">
                <p class="text-[11px] font-semibold leading-4 text-[#6b7280]">技能覆盖</p>
                <p class="mt-1 text-[13px] font-semibold leading-5 text-[#047857]">{{ selectedEnterpriseJob.skillCoverageText }}</p>
              </div>
              <div class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-3 py-2">
                <p class="text-[11px] font-semibold leading-4 text-[#93000a]">待提升</p>
                <ul v-if="selectedEnterpriseJob.weaknessAnalysis.length" class="mt-1 space-y-1 text-[13px] leading-5 text-[#7f1d1d]">
                  <li v-for="gap in selectedEnterpriseJob.weaknessAnalysis" :key="gapTitle(gap)">
                    <span class="font-semibold">{{ gapTitle(gap) }}</span>
                    <span v-if="gap.importance">：{{ gap.importance }}</span>
                    <span v-if="gap.reason">，{{ gap.reason }}</span>
                  </li>
                </ul>
                <p v-else class="mt-1 text-[13px] leading-5 text-[#747686]">暂无明显匹配短板</p>
              </div>
            </div>
          </div>
          <div class="min-w-0 sm:col-span-2">
            <CareerGrowthRoadmap
              class="w-full"
              :job-name="selectedEnterpriseJob.title"
              :current-score="selectedEnterpriseJob.reasoningChain?.summary.finalScore ?? selectedEnterpriseJob.match"
              :matched-skills="selectedEnterpriseJob.matchedSkills"
              :missing-skills="selectedEnterpriseJob.missingSkills"
              :gap-analysis="selectedEnterpriseJob.weaknessAnalysis"
              :reasoning-chain="selectedEnterpriseJob.reasoningChain"
              :coverage-opportunities="coverageOpportunities"
            />
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">所属行业</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">{{ selectedEnterprise?.industry || '待完善' }}</p>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">所在城市</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">{{ selectedEnterprise?.city || '待完善' }}</p>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">联系人</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">{{ selectedEnterprise?.contactName || '待完善' }}</p>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">联系电话</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">{{ selectedEnterprise?.contactPhone || '待完善' }}</p>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4 sm:col-span-2">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">企业地址</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">{{ selectedEnterprise?.address || '待完善' }}</p>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4 sm:col-span-2">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">统一社会信用代码</p>
            <p class="mt-1 text-[15px] font-semibold leading-6 text-[#121c2a]">{{ selectedEnterprise?.creditCode || '待完善' }}</p>
          </div>
          <div class="rounded-lg border border-[#d9e3f6] bg-[#eff4ff] p-4 sm:col-span-2">
            <p class="text-[12px] font-semibold leading-[18px] text-[#6b7280]">企业简介</p>
            <p class="mt-1 text-[14px] leading-[22px] text-[#434655]">{{ selectedEnterprise?.description || '企业资料暂未补充，后续与企业端资料完善后同步展示。' }}</p>
          </div>
        </div>

        <footer class="shrink-0 flex justify-end border-t border-[#d9e3f6] px-6 py-4">
          <button class="rounded-lg bg-[#0037b0] px-5 py-2 text-[14px] font-semibold leading-[22px] text-white transition hover:bg-[#0039b5]" type="button" @click="closeEnterprise">关闭</button>
        </footer>
      </section>
    </div>

    <FooterInfoLinks />
  </div>
</template>

<style scoped>
.modal-scroll {
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}

.modal-scroll::-webkit-scrollbar {
  width: 10px;
}

.modal-scroll::-webkit-scrollbar-thumb {
  background: #c4c5d7;
  border: 3px solid #ffffff;
  border-radius: 999px;
}
</style>

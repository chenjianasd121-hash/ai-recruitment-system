<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import VChart from 'vue-echarts'
import { use } from 'echarts/core'
import { PieChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'
import { LegendComponent, TooltipComponent } from 'echarts/components'
import { useRoute } from 'vue-router'
import {
  AlertCircle,
  BriefcaseBusiness,
  Check,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Filter,
  LoaderCircle,
  Mail,
  MapPin,
  MessageSquare,
  Phone,
  RefreshCw,
  Send,
  UserX,
  X
} from 'lucide-vue-next'
import { applicationApi } from '@/services/api/applicationApi'
import { enterpriseApi } from '@/services/api/enterpriseApi'
import MatchReasoningChain from '@/components/match/MatchReasoningChain.vue'
import MatchV2Breakdown from '@/components/match/MatchV2Breakdown.vue'
import { buildMatchReasoningFallback } from '@/services/matchReasoningFallback'
import { useCandidateRecommendationsStore } from '@/stores/candidateRecommendations'
import type { JobItem, MatchEvidence, MatchGap, MatchReasoningChain as MatchReasoningChainData } from '@/types/job'
import type { ResumeGraph } from '@/types/resume'

use([PieChart, TooltipComponent, LegendComponent, CanvasRenderer])

const route = useRoute()

interface CandidateJob extends JobItem {
  id: number | string
  title: string
}

interface CandidateRecommendation {
  id: number | string
  applicationId?: number | string
  resumeId?: number | string
  name: string
  experience: string
  current: string
  city: string
  expectedSalary: string
  match: number
  finalScore?: number
  baseScore?: number
  bonus?: number
  matchScore?: number
  matchRate?: number
  level: string
  ruleScore?: number
  graphScore?: number
  engineVersion?: string
  runId?: string
  matchRunId?: string
  weightVersion?: number
  algorithmVersion?: string
  graphVersion?: string
  recommendationTier?: string
  coreGapCount?: number
  audienceStatus?: string
  diagnosticOnly?: boolean
  eligibilityStatus?: string
  requiresReview?: boolean
  confidenceScore?: number
  completenessScore?: number
  requirementResults?: JobItem['requirementResults']
  missingRequirements?: JobItem['missingRequirements']
  reviewItems?: JobItem['reviewItems']
  tags: string[]
  reason?: string
  risk?: string
  status?: string
  statusText?: string
  phone?: string
  email?: string
  workYears?: number
  advantages: string[]
  weaknesses: string[]
  matchedSkills: string[]
  missingSkills: string[]
  projectEvidence: string[]
  recommendationReasons: string[]
  pathEvidences: MatchEvidence[]
  graphPathEvidences: MatchEvidence[]
  graphReasoningAvailable?: boolean
  gapAnalysis: MatchGap[]
  weaknessAnalysis: MatchGap[]
  skillCoverageText: string
  scoreFactors?: Record<string, unknown>
  dimensionScores?: JobItem['dimensionScores']
  scoreBreakdown?: Record<string, unknown>
  matchPathGraph?: ResumeGraph
  reasoningChain?: MatchReasoningChainData
  detailLoading?: boolean
  detailError?: string
}

type DistributionSegment = 'all' | 'qualified' | 'borderline' | 'below'

interface WeightDimension {
  key: string
  label: string
  weight: number
  score: number
  contribution: number
  color: string
}

interface CandidateWeightVisual {
  dimensions: WeightDimension[]
  contributionTotal: number
  option: Record<string, unknown>
}

const jobs = ref<CandidateJob[]>([])
const candidates = ref<CandidateRecommendation[]>([])
const recommendationStore = useCandidateRecommendationsStore()
const selectedJobId = ref<number | string | null>(null)
const experienceOptions = ['低于5年', '5-10年', '10年以上', '不限']
const experience = ref('不限')
const minMatch = ref(80)
const qualificationThreshold = ref(80)
const candidatePageNum = ref(1)
const candidatePageSize = 10
const jobsLoading = ref(false)
const jobsFailed = ref(false)
const candidatesLoading = ref(false)
const candidatesFailed = ref(false)
const recommendationProgress = computed(() => recommendationStore.progress)
const recommendationStage = computed(() => recommendationStore.message || recommendationStageLabel(recommendationStore.stage))
const recommendationTaskId = computed(() => recommendationStore.taskId)
const jobPickerOpen = ref(false)
const dismissed = ref<string[]>([])
const actionLoading = ref<Record<string, boolean>>({})
const actionFailed = ref<Record<string, boolean>>({})
const detailCandidate = ref<CandidateRecommendation | null>(null)
const pathEvidenceExpanded = ref(false)
const selectedDistributionSegment = ref<DistributionSegment>('all')
let recommendationRequestSeq = 0

const defaultWeightDimensions: WeightDimension[] = [
  { key: 'skill', label: '技能匹配', weight: 45, score: 100, contribution: 45, color: '#246bfd' },
  { key: 'project', label: '项目经验', weight: 20, score: 100, contribution: 20, color: '#00b89c' },
  { key: 'education', label: '学历匹配', weight: 10, score: 100, contribution: 10, color: '#8b5cf6' },
  { key: 'experience', label: '工作年限', weight: 10, score: 100, contribution: 10, color: '#ff9f0a' },
  { key: 'city', label: '城市匹配', weight: 10, score: 100, contribution: 10, color: '#00a8d6' },
  { key: 'certificate', label: '证书资质', weight: 5, score: 100, contribution: 5, color: '#f43f5e' }
]

const selectedJob = computed(() => {
  if (selectedJobId.value == null) return null
  return jobs.value.find((job) => String(job.id) === String(selectedJobId.value)) || null
})

const selectedJobTitle = computed(() => {
  if (jobsLoading.value) return '加载中'
  if (jobsFailed.value) return '请求失败'
  if (!jobs.value.length) return '暂无职位'
  return selectedJob.value?.title || '请选择岗位'
})

const headerText = computed(() => {
  if (jobsFailed.value) return '请求失败'
  if (jobsLoading.value) return '正在加载企业职位...'
  if (!jobs.value.length) return '暂无可推荐岗位'
  return `基于“${selectedJob.value?.title || '当前岗位'}”匹配的真实候选人推荐`
})

const activeCandidates = computed(() => candidates.value.filter((candidate) => !dismissed.value.includes(candidateKey(candidate))))
const rankedCandidates = computed(() => [...activeCandidates.value].sort((left, right) => {
  const scoreDifference = Number(right.match || 0) - Number(left.match || 0)
  if (scoreDifference !== 0) return scoreDifference
  return left.name.localeCompare(right.name, 'zh-CN')
}))
const filteredCandidates = computed(() => selectedDistributionSegment.value === 'all'
  ? rankedCandidates.value
  : rankedCandidates.value.filter((candidate) => candidateDistributionSegment(candidate) === selectedDistributionSegment.value))
const candidatePages = computed(() => Math.max(1, Math.ceil(filteredCandidates.value.length / candidatePageSize)))
const visibleCandidates = computed(() => {
  const start = (candidatePageNum.value - 1) * candidatePageSize
  return filteredCandidates.value.slice(start, start + candidatePageSize)
})
const detailReasoningChain = computed(() => {
  const candidate = detailCandidate.value
  if (!candidate) return undefined
  return candidate.reasoningChain || buildMatchReasoningFallback(candidate, candidate.name, selectedJobTitle.value)
})
const candidateDistribution = computed(() => {
  const qualified = activeCandidates.value.filter((candidate) => candidate.match >= qualificationThreshold.value).length
  const borderlineFloor = Math.max(0, qualificationThreshold.value - 10)
  const borderline = activeCandidates.value.filter((candidate) => candidate.match >= borderlineFloor && candidate.match < qualificationThreshold.value).length
  const below = Math.max(0, activeCandidates.value.length - qualified - borderline)
  const average = activeCandidates.value.length
    ? Math.round(activeCandidates.value.reduce((total, candidate) => total + candidate.match, 0) / activeCandidates.value.length)
    : 0
  const highest = activeCandidates.value.length ? Math.max(...activeCandidates.value.map((candidate) => candidate.match)) : 0
  return {
    total: activeCandidates.value.length,
    qualified,
    borderline,
    below,
    average,
    highest,
    qualifiedRate: activeCandidates.value.length ? Math.round(qualified * 100 / activeCandidates.value.length) : 0
  }
})
const distributionLegend = computed<Array<{ key: DistributionSegment; label: string; description: string; count: number; color: string }>>(() => [
  { key: 'qualified', label: '达标候选', description: `${qualificationThreshold.value} 分及以上`, count: candidateDistribution.value.qualified, color: '#246bfd' },
  { key: 'borderline', label: '临界候选', description: `${Math.max(0, qualificationThreshold.value - 10)}-${qualificationThreshold.value - 1} 分`, count: candidateDistribution.value.borderline, color: '#ff9f0a' },
  { key: 'below', label: '其他候选', description: `${Math.max(0, qualificationThreshold.value - 10)} 分以下`, count: candidateDistribution.value.below, color: '#f43f5e' }
])
const distributionFilterItems = computed<Array<{ key: DistributionSegment; label: string; description: string; count: number; color: string }>>(() => [
  { key: 'all', label: '全部候选', description: '按匹配度从高到低', count: candidateDistribution.value.total, color: '#53657d' },
  ...distributionLegend.value
])
const distributionChartOption = computed(() => ({
  animationDuration: 350,
  animationDurationUpdate: 220,
  tooltip: {
    trigger: 'item',
    appendTo: 'body',
    confine: false,
    extraCssText: 'z-index: 10000; pointer-events: none; white-space: nowrap;',
    formatter: (params: any) => `${params.name}<br/>${params.value} 人 · ${params.percent}%`
  },
  series: [{
    type: 'pie',
    radius: ['62%', '84%'],
    center: ['50%', '50%'],
    minAngle: 4,
    avoidLabelOverlap: true,
    label: { show: false },
    labelLine: { show: false },
    emphasis: { scaleSize: 5 },
    data: distributionLegend.value.map((item) => ({
      name: item.label,
      value: item.count,
      itemStyle: {
        color: item.color,
        borderColor: selectedDistributionSegment.value === item.key ? '#121c2a' : '#ffffff',
        borderWidth: selectedDistributionSegment.value === item.key ? 3 : 2
      }
    }))
  }]
}))
const matchRequirementText = computed(() => selectedDistributionSegment.value === 'all' ? '不限' : `${minMatch.value} 分`)
const selectedDistributionLabel = computed(() => distributionFilterItems.value.find((item) => item.key === selectedDistributionSegment.value)?.label || '全部候选')
const selectedDistributionItem = computed(() => distributionFilterItems.value.find((item) => item.key === selectedDistributionSegment.value) || distributionFilterItems.value[0])
const weightDimensions = computed<WeightDimension[]>(() => resolveWeightDimensions(activeCandidates.value[0]))
const weightChartOption = computed(() => createWeightChartOption(weightDimensions.value, false))
const candidateWeightVisuals = computed<Record<string, CandidateWeightVisual>>(() => {
  const visuals: Record<string, CandidateWeightVisual> = {}
  visibleCandidates.value.forEach((candidate) => {
    const dimensions = resolveWeightDimensions(candidate)
    visuals[candidateKey(candidate)] = {
      dimensions,
      contributionTotal: Math.round(dimensions.reduce((total, item) => total + item.contribution, 0) * 10) / 10,
      option: createWeightChartOption(dimensions, true)
    }
  })
  return visuals
})

function resolveWeightDimensions(source?: CandidateRecommendation): WeightDimension[] {
  const dimensions = dimensionRecord(source?.dimensionScores)
  return defaultWeightDimensions.map((fallback) => {
    const record = asRecord(dimensions[fallback.key])
    const rawWeight = Number(record.weight)
    const weight = Number.isFinite(rawWeight) ? (rawWeight <= 1 ? rawWeight * 100 : rawWeight) : fallback.weight
    const rawScore = Number(record.score)
    const score = Number.isFinite(rawScore) ? rawScore : fallback.score
    const rawContribution = Number(record.weightedScore)
    const contribution = Number.isFinite(rawContribution) ? rawContribution : score * weight / 100
    return {
      ...fallback,
      label: textValue(record.name) || fallback.label,
      weight: Math.round(weight * 10) / 10,
      score: Math.round(score * 10) / 10,
      contribution: Math.round(contribution * 10) / 10
    }
  })
}

function dimensionRecord(value: JobItem['dimensionScores']): Record<string, unknown> {
  if (!Array.isArray(value)) return asRecord(value)
  const result: Record<string, unknown> = {}
  value.forEach((item) => {
    const key = dimensionKey(item.category)
    result[key] = { ...item, weightedScore: item.contribution }
  })
  return result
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

function isV2Result(candidate?: CandidateRecommendation | null) {
  return String(candidate?.engineVersion || '').toUpperCase().startsWith('V2')
}

function eligibilityLabel(status?: string) {
  const labels: Record<string, string> = { PASS: '准入通过', REVIEW: '需要确认', FAIL: '准入失败', LEGACY: 'V1结果' }
  return labels[String(status || '').toUpperCase()] || '待判断'
}

function eligibilityClass(status?: string) {
  return String(status || '').toUpperCase() === 'REVIEW'
    ? 'bg-[#fffbeb] text-[#b45309]'
    : 'bg-[#ecfdf5] text-[#047857]'
}

function createWeightChartOption(dimensions: WeightDimension[], contributionMode: boolean): Record<string, unknown> {
  return {
    animationDuration: 350,
    animationDurationUpdate: 220,
    tooltip: {
      trigger: 'item',
      appendTo: 'body',
      confine: false,
      position: contributionMode ? 'right' : undefined,
      extraCssText: 'z-index: 10000; pointer-events: none; white-space: nowrap;',
      formatter: (params: any) => contributionMode
        ? `${params.name}<br/>贡献 ${params.data.contribution}/${params.data.weight} 分<br/>维度得分 ${params.data.score}`
        : `${params.name}<br/>权重占比 ${params.data.weight}%`
    },
    series: [{
      type: 'pie',
      radius: '82%',
      center: ['50%', '50%'],
      minAngle: 3,
      label: {
        show: true,
        position: 'inside',
        color: '#ffffff',
        fontSize: 10,
        fontWeight: 700,
        formatter: (params: any) => params.data.displayValue
      },
      labelLine: { show: false },
      emphasis: { scaleSize: 5 },
      data: dimensions.map((item) => ({
        name: item.label,
        value: contributionMode ? Math.max(item.contribution, 0.01) : item.weight,
        weight: item.weight,
        score: item.score,
        contribution: item.contribution,
        displayValue: contributionMode ? `${item.contribution}` : `${item.weight}%`,
        itemStyle: {
          color: item.color,
          borderColor: '#ffffff',
          borderWidth: 3,
          shadowBlur: 5,
          shadowColor: 'rgba(18, 28, 42, 0.10)'
        }
      }))
    }]
  }
}
const sortedPathEvidences = computed(() => [...(detailCandidate.value?.graphPathEvidences || [])].sort((left, right) => evidenceRank(right) - evidenceRank(left)))
const visiblePathEvidences = computed(() => pathEvidenceExpanded.value ? sortedPathEvidences.value : sortedPathEvidences.value.slice(0, 5))
const hiddenPathEvidenceCount = computed(() => Math.max(0, sortedPathEvidences.value.length - visiblePathEvidences.value.length))

const pageButtons = computed(() => {
  const total = Math.max(1, candidatePages.value)
  const current = candidatePageNum.value
  const start = Math.max(1, Math.min(current - 2, total - 4))
  const end = Math.min(total, start + 4)
  return Array.from({ length: end - start + 1 }, (_, index) => start + index)
})

watch(selectedJobId, () => {
  candidatePageNum.value = 1
  dismissed.value = []
  selectedDistributionSegment.value = 'all'
  minMatch.value = qualificationThreshold.value
  void loadCandidates()
})

watch(() => recommendationStore.result, (nextResult) => {
  if (!nextResult) return
  candidates.value = (nextResult.items || []).map((record) => normalizeCandidate(record))
  candidatesFailed.value = false
}, { immediate: true })

watch(minMatch, () => {
  candidatePageNum.value = 1
})

watch(candidatePages, (pages) => {
  if (candidatePageNum.value > pages) candidatePageNum.value = pages
})

onMounted(() => loadJobs(typeof route.query.jobId === 'string' ? route.query.jobId : undefined))
onBeforeUnmount(() => {
  recommendationRequestSeq += 1
})

async function loadJobs(preferredJobId?: number | string) {
  jobsLoading.value = true
  jobsFailed.value = false
  try {
    const page = await enterpriseApi.recommendableJobs()
    jobs.value = page.map((record) => normalizeJob(record as JobItem)).filter((job) => job.id != null)
    if (!jobs.value.some((job) => String(job.id) === String(preferredJobId ?? selectedJobId.value))) {
      selectedJobId.value = preferredJobId && jobs.value.some((job) => String(job.id) === String(preferredJobId)) ? preferredJobId : jobs.value[0]?.id ?? null
    } else {
      await loadCandidates()
    }
    if (!jobs.value.length) resetCandidates()
  } catch {
    jobs.value = []
    selectedJobId.value = null
    jobsFailed.value = true
    resetCandidates()
  } finally {
    jobsLoading.value = false
  }
}

async function loadCandidates(forceRefresh = false) {
  const requestSeq = ++recommendationRequestSeq
  if (selectedJobId.value == null || jobsFailed.value) {
    resetCandidates()
    return
  }
  candidatesLoading.value = true
  candidatesFailed.value = false
  try {
    const payload = {
      jobId: selectedJobId.value,
      minScore: 0,
      ...experienceQuery(),
      limit: 100
    }
    const result = await recommendationStore.ensureRecommendations(payload, forceRefresh)
    if (requestSeq !== recommendationRequestSeq) return
    const items = result.items || []
    candidates.value = items.map((record) => normalizeCandidate(record))
  } catch {
    if (requestSeq !== recommendationRequestSeq) return
    resetCandidates()
    candidatesFailed.value = true
  } finally {
    if (requestSeq === recommendationRequestSeq) candidatesLoading.value = false
  }
}

function recommendationStageLabel(stage?: string) {
  const labels: Record<string, string> = {
    QUEUED: '推荐任务排队中',
    STARTED: '推荐任务已启动',
    RESOLVING_JOB: '正在读取岗位画像与技能要求',
    LOADING_RESUMES: '正在读取可推荐简历',
    MATCHING_CANDIDATES: '正在计算候选人匹配与图谱链路',
    SORTING_RESULTS: '正在排序筛选推荐候选人',
    BUILDING_RESPONSE: '正在整理推荐理由与路径证据',
    COMPLETED: '推荐结果已生成',
    FAILED: '请求失败'
  }
  return labels[String(stage || '')] || '正在生成候选人推荐'
}

function resetCandidates() {
  candidates.value = []
  selectedDistributionSegment.value = 'all'
}

function applyFilters() {
  candidatePageNum.value = 1
  dismissed.value = []
  qualificationThreshold.value = minMatch.value
  selectedDistributionSegment.value = 'all'
  void loadCandidates()
}

async function refreshRecommendations() {
  if (jobsLoading.value || candidatesLoading.value) return
  if (jobsFailed.value || !jobs.value.length || selectedJobId.value == null) {
    await loadJobs(selectedJobId.value || undefined)
    return
  }
  candidatePageNum.value = 1
  dismissed.value = []
  selectedDistributionSegment.value = 'all'
  minMatch.value = qualificationThreshold.value
  await loadCandidates(true)
}

function candidateDistributionSegment(candidate: CandidateRecommendation): DistributionSegment {
  if (candidate.match >= qualificationThreshold.value) return 'qualified'
  if (candidate.match >= Math.max(0, qualificationThreshold.value - 10)) return 'borderline'
  return 'below'
}

function selectDistributionSegment(segment: DistributionSegment) {
  selectedDistributionSegment.value = segment
  if (segment === 'all') minMatch.value = 70
  if (segment === 'qualified') minMatch.value = qualificationThreshold.value
  if (segment === 'borderline') minMatch.value = Math.max(70, qualificationThreshold.value - 10)
  if (segment === 'below') minMatch.value = Math.max(70, qualificationThreshold.value - 20)
  candidatePageNum.value = 1
}

function updateMatchRequirement(event: Event) {
  const value = Number((event.target as HTMLInputElement).value)
  minMatch.value = Math.max(70, Math.min(100, Math.round(value)))
  qualificationThreshold.value = minMatch.value
  selectedDistributionSegment.value = 'qualified'
  candidatePageNum.value = 1
}

function handleDistributionChartClick(params: any) {
  const segment = distributionLegend.value.find((item) => item.label === params?.name)
  if (segment) selectDistributionSegment(segment.key)
}

function selectJob(job: CandidateJob) {
  selectedJobId.value = job.id
  jobPickerOpen.value = false
}

function changePage(page: number) {
  if (page < 1 || page > candidatePages.value || page === candidatePageNum.value || candidatesLoading.value) return
  candidatePageNum.value = page
  dismissed.value = []
}

async function dismiss(candidate: CandidateRecommendation) {
  const key = candidateKey(candidate)
  if (!candidate.applicationId) {
    dismissed.value.push(key)
    return
  }
  setActionState(actionLoading, key, true)
  setActionState(actionFailed, key, false)
  try {
    await applicationApi.updateStatus(candidate.applicationId, 'REJECTED')
    markCandidateStatus(candidate, 'REJECTED', '不合适')
    dismissed.value.push(key)
  } catch {
    setActionState(actionFailed, key, true)
  } finally {
    setActionState(actionLoading, key, false)
  }
}

async function inviteCandidate(candidate: CandidateRecommendation) {
  const key = candidateKey(candidate)
  if (!candidate.resumeId || selectedJobId.value == null) {
    setActionState(actionFailed, key, true)
    return
  }
  setActionState(actionLoading, key, true)
  setActionState(actionFailed, key, false)
  try {
    if (candidate.applicationId) {
      await applicationApi.updateStatus(candidate.applicationId, 'INTERVIEW')
      markCandidateStatus(candidate, 'INTERVIEW', '邀面试')
    } else {
      const result = await applicationApi.invite(candidate.resumeId, selectedJobId.value) as { applicationId?: number | string }
      markCandidateStatus(candidate, 'INVITED', '已邀面试', result?.applicationId)
    }
  } catch {
    setActionState(actionFailed, key, true)
  } finally {
    setActionState(actionLoading, key, false)
  }
}

function markCandidateStatus(candidate: CandidateRecommendation, status: string, statusText: string, applicationId?: number | string) {
  if (applicationId != null) candidate.applicationId = applicationId
  candidate.status = status
  candidate.statusText = statusText
}

function isInvited(candidate: CandidateRecommendation) {
  const status = String(candidate.status || '').toUpperCase()
  return status === 'INVITED' || status === 'INTERVIEW'
}

async function openDetail(candidate: CandidateRecommendation) {
  detailCandidate.value = candidate
  pathEvidenceExpanded.value = false
  if (!candidate.resumeId || selectedJobId.value == null || candidate.reasoningChain || candidate.detailLoading) return
  candidate.detailLoading = true
  candidate.detailError = ''
  try {
    const detail = asRecord(await enterpriseApi.matchDetail(candidate.resumeId, selectedJobId.value))
    const merged: Record<string, unknown> = { ...candidate }
    Object.entries(detail).forEach(([key, value]) => {
      if (value == null || (typeof value === 'string' && !value.trim())) return
      merged[key] = value
    })
    Object.assign(candidate, normalizeCandidate(merged))
  } catch {
    candidate.detailError = '请求失败'
  } finally {
    candidate.detailLoading = false
  }
}

function closeDetail() {
  detailCandidate.value = null
  pathEvidenceExpanded.value = false
}

function normalizeJob(job: JobItem): CandidateJob {
  const id = job.jobId ?? job.id
  return {
    ...job,
    id,
    jobId: id,
    title: job.title || job.jobName || '未命名职位'
  }
}

function normalizeCandidate(input: any): CandidateRecommendation {
  const rawMatchScore = numberValue(input?.finalScore ?? input?.matchScore ?? input?.matchRate ?? input?.score ?? input?.match)
  const match = Math.max(0, Math.min(100, Math.round(rawMatchScore)))
  const workYears = finiteNumber(input?.workYears)
  const matchedSkills = dedupeSkills(normalizeStringList(input?.matchedSkills ?? input?.tags))
  const matchedKeys = new Set(matchedSkills.map(skillKey))
  const missingSkills = dedupeSkills(normalizeStringList(input?.missingSkills ?? input?.gaps)).filter((skill) => !matchedKeys.has(skillKey(skill)))
  const missingKeys = new Set(missingSkills.map(skillKey))
  const projectEvidence = normalizeStringList(input?.projectEvidence)
  const advantages = normalizeStringList(input?.advantages)
  const weaknesses = normalizeStringList(input?.weaknesses)
  const recommendationReasons = normalizeStringList(input?.recommendationReasons)
  const suggestions = normalizeStringList(input?.suggestions)
  const gapAnalysis = mergeGapLists(normalizeGapList(input?.gapAnalysis), normalizeGapList(input?.missingSkillDetails))
    .filter((gap) => !matchedKeys.has(skillKey(gapTitle(gap))))
  const weaknessAnalysis = buildWeaknessAnalysis(input, gapAnalysis, missingSkills)
  const skillCoverageText = skillCoverageSummary(matchedSkills, missingSkills, gapAnalysis)
  const recommendation = input as Partial<CandidateRecommendation>
  const tags = dedupeSkills(normalizeStringList(input?.tags ?? input?.matchedSkills))
    .filter((tag) => {
      const key = skillKey(tag)
      return !matchedKeys.has(key) && !missingKeys.has(key)
    })
    .slice(0, 5)
  return {
    id: input?.candidateId ?? input?.resumeId ?? input?.id ?? input?.name ?? `${Date.now()}`,
    applicationId: input?.applicationId,
    resumeId: input?.resumeId,
    name: input?.candidateName ?? input?.parsedName ?? input?.name ?? '候选人',
    experience: input?.experience ?? formatExperience(workYears, input?.educationLevel),
    current: textValue(input?.current)
      || textValue(input?.expectedPosition)
      || textValue(input?.position)
      || textValue(input?.intendedPosition)
      || textValue(input?.jobIntention)
      || textValue(input?.jobTitle)
      || selectedJobTitle.value
      || '未填写职位方向',
    city: input?.city ?? input?.currentCity ?? input?.expectedCity ?? '未填写',
    expectedSalary: input?.expectedSalary ?? '面议',
    match,
    finalScore: finiteScore(input?.finalScore ?? input?.matchScore ?? input?.matchRate ?? input?.score ?? input?.match),
    baseScore: finiteScore(input?.baseScore),
    bonus: finiteScore(input?.bonus),
    matchScore: finiteScore(input?.matchScore ?? input?.finalScore ?? input?.matchRate ?? input?.score ?? input?.match),
    matchRate: finiteScore(input?.matchRate ?? input?.matchScore ?? input?.finalScore ?? input?.score ?? input?.match),
    level: input?.level ?? input?.matchLevelText ?? levelText(match),
    ruleScore: Number.isFinite(Number(input?.ruleScore)) ? Number(input.ruleScore) : undefined,
    graphScore: Number.isFinite(Number(input?.graphScore)) ? Number(input.graphScore) : undefined,
    engineVersion: input?.engineVersion,
    runId: input?.runId,
    matchRunId: input?.matchRunId,
    weightVersion: input?.weightVersion,
    algorithmVersion: input?.algorithmVersion,
    graphVersion: input?.graphVersion,
    recommendationTier: input?.recommendationTier,
    coreGapCount: input?.coreGapCount,
    audienceStatus: input?.audienceStatus,
    diagnosticOnly: Boolean(input?.diagnosticOnly),
    eligibilityStatus: input?.eligibilityStatus,
    requiresReview: Boolean(input?.requiresReview),
    confidenceScore: finiteNumber(input?.confidenceScore),
    completenessScore: finiteNumber(input?.completenessScore),
    requirementResults: Array.isArray(input?.requirementResults) ? input.requirementResults : [],
    missingRequirements: Array.isArray(input?.missingRequirements) ? input.missingRequirements : [],
    reviewItems: Array.isArray(input?.reviewItems) ? input.reviewItems : [],
    tags,
    reason: input?.reason ?? recommendationReasons[0] ?? suggestions[0] ?? normalizeStringList(input?.rationales)[0],
    risk: input?.risk ?? weaknesses[0],
    status: input?.status,
    statusText: input?.statusText,
    phone: input?.phone,
    email: input?.email,
    workYears,
    advantages,
    weaknesses,
    matchedSkills,
    missingSkills,
    projectEvidence,
    recommendationReasons,
    pathEvidences: normalizeEvidenceList(input?.pathEvidences),
    graphPathEvidences: normalizeEvidenceList(input?.graphPathEvidences),
    graphReasoningAvailable: input?.graphReasoningAvailable === true,
    gapAnalysis,
    weaknessAnalysis,
    skillCoverageText,
    scoreFactors: input?.scoreFactors,
    dimensionScores: input?.dimensionScores,
    scoreBreakdown: input?.scoreBreakdown,
    matchPathGraph: input?.matchPathGraph,
    reasoningChain: input?.reasoningChain,
    detailLoading: recommendation.detailLoading,
    detailError: recommendation.detailError || ''
  }
}

function candidateKey(candidate: CandidateRecommendation) {
  return String(candidate.applicationId ?? candidate.resumeId ?? candidate.id ?? candidate.name)
}

function setActionState(target: typeof actionLoading, key: string, value: boolean) {
  target.value = { ...target.value, [key]: value }
}

function experienceQuery() {
  if (experience.value === '低于5年') return { maxWorkYears: 4 }
  if (experience.value === '5-10年') return { minWorkYears: 5, maxWorkYears: 10 }
  if (experience.value === '10年以上') return { minWorkYears: 10 }
  return {}
}

function normalizeStringList(input: any): string[] {
  if (!input) return []
  const source = Array.isArray(input) ? input : String(input).split(/[,，、]/)
  return source
    .map((item) => {
      if (typeof item === 'string') return item
      return item?.skillName ?? item?.name ?? item?.title ?? item?.label ?? item?.snippet ?? ''
    })
    .map((item) => String(item).trim())
    .filter(Boolean)
}

function skillKey(value: unknown) {
  const normalized = String(value || '')
    .trim()
    .toLowerCase()
    .replace(/[\s_\-./\\]+/g, '')
    .replace(/(?<=[a-z一-龥])v?\d+$/g, '')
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

function normalizeEvidenceList(input: any): MatchEvidence[] {
  if (!Array.isArray(input)) return []
  const result: MatchEvidence[] = []
  for (const item of input) {
    if (typeof item === 'string') {
      if (item.trim()) result.push({ snippet: item.trim() })
      continue
    }
    if (!item || typeof item !== 'object') continue
    const snippet = String(item.snippet ?? item.reason ?? '').trim()
    if (!snippet) continue
    result.push({ type: item.type, field: item.field, snippet, weight: Number.isFinite(Number(item.weight)) ? Number(item.weight) : undefined, properties: item.properties })
  }
  return result
}

function normalizeGapList(input: any): MatchGap[] {
  if (!Array.isArray(input)) return []
  const result: MatchGap[] = []
  for (const item of input) {
    if (typeof item === 'string') {
      if (item.trim()) result.push({ skillName: item.trim(), name: item.trim() })
      continue
    }
    if (!item || typeof item !== 'object') continue
    const skillName = String(item.skillName ?? item.name ?? '').trim()
    if (!skillName) continue
    result.push({ skillName, name: item.name ?? skillName, importance: item.importance, relationType: item.relationType, reason: item.reason, suggestion: item.suggestion })
  }
  return result
}

function mergeGapLists(...sources: MatchGap[][]) {
  const seen = new Set<string>()
  const result: MatchGap[] = []
  sources.flat().forEach((gap) => {
    const title = gapTitle(gap)
    const key = skillKey(title)
    if (!title || seen.has(key)) return
    seen.add(key)
    result.push(gap)
  })
  return result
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

function buildWeaknessAnalysis(input: any, gapAnalysis: MatchGap[], missingSkills: string[]) {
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
    reason: '岗位要求尚未在候选人简历技能或项目经历中稳定命中'
  }))

  const graphScore = Number(input?.graphScore)
  if (Number.isFinite(graphScore) && graphScore > 0 && graphScore < 45) {
    pushGap({
      name: '图谱支撑不足',
      importance: '项目证据和能力方向覆盖偏低',
      reason: `当前匹配路径较少，项目经历、能力方向或加分技能形成的有效支撑还不够充分，图谱命中分为 ${Math.round(graphScore)}。`
    })
  }

  normalizeStringList(input?.weaknesses).forEach((weakness) => pushGap({
    name: weakness,
    importance: '规则短板',
    reason: weakness
  }))

  dimensionWeaknesses(input).forEach(pushGap)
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

function dimensionWeaknesses(input: any) {
  const dimensions = asRecord(input?.dimensionScores || input?.scoreBreakdown)
  return Object.entries(dimensions)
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

function numberFactor(candidate: CandidateRecommendation | null | undefined, key: string) {
  const value = candidate?.scoreFactors?.[key]
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric : 0
}

function matchPathCount(candidate: CandidateRecommendation | null | undefined) {
  const explicit = numberFactor(candidate, 'pathCount')
  if (explicit) return explicit
  return numberFactor(candidate, 'skillPathCount') + numberFactor(candidate, 'projectPathCount') + numberFactor(candidate, 'cityPathCount') + numberFactor(candidate, 'abilityPathCount')
}

function matchEvidenceCount(candidate: CandidateRecommendation | null | undefined) {
  return numberFactor(candidate, 'evidenceCount') || candidate?.graphPathEvidences.length || 0
}

function textValue(value: unknown) {
  return String(value || '').trim()
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {}
}

function numberValue(value: unknown) {
  const number = Number(value)
  return Number.isFinite(number) ? number : 0
}

function finiteNumber(value: unknown) {
  const number = Number(value)
  return Number.isFinite(number) && number > 0 ? number : undefined
}

function finiteScore(value: unknown) {
  const number = Number(value)
  return Number.isFinite(number) ? number : undefined
}

function formatExperience(workYears: number | undefined, educationLevel?: string) {
  const parts = []
  if (workYears) parts.push(`${workYears}年经验`)
  if (educationLevel) parts.push(String(educationLevel))
  return parts.length ? parts.join(' · ') : '经验未填写'
}

function levelText(match: number) {
  if (match >= 90) return '极高匹配'
  if (match >= 80) return '高度匹配'
  if (match >= 70) return '可考虑'
  return '低匹配'
}
</script>

<template>
  <div class="min-h-[calc(100vh-64px-48px)] bg-[#f8f9ff] text-[#121c2a]">
    <header class="mb-6 flex items-start justify-between gap-4">
      <div>
        <h2 class="text-[30px] font-semibold leading-10">智能候选人推荐</h2>
        <p class="mt-1 text-[14px] leading-[22px]" :class="jobsFailed ? 'text-[#ba1a1a]' : 'text-[#434655]'">{{ headerText }}</p>
      </div>
      <button class="inline-flex h-10 items-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-4 text-[14px] font-medium text-[#121c2a] shadow-sm transition hover:border-[#8aa4dc] hover:bg-[#f8faff] disabled:cursor-wait disabled:text-[#747686]" :disabled="jobsLoading || candidatesLoading" title="忽略缓存并重新生成候选人推荐" @click="refreshRecommendations">
        <RefreshCw class="h-4 w-4" :class="jobsLoading || candidatesLoading ? 'animate-spin' : ''" />刷新
      </button>
    </header>

    <section class="mb-6 rounded-xl border border-[#d6dcf0] bg-white p-4 shadow-[0_8px_24px_rgba(18,28,42,0.06)]">
      <div class="flex flex-wrap items-center gap-4">
        <div class="relative flex items-center gap-3">
          <label class="whitespace-nowrap text-[12px] font-medium leading-[18px] text-[#596274]">匹配岗位</label>
          <button
            class="flex h-11 w-[280px] items-center justify-between rounded-lg border border-[#b9c5e8] bg-[#f8faff] px-4 text-left text-[14px] font-medium text-[#121c2a] shadow-inner transition hover:border-[#1d4ed8] focus:border-[#0037b0] focus:outline-none focus:ring-2 focus:ring-[#d9e6ff] disabled:cursor-not-allowed disabled:text-[#747686]"
            :disabled="jobsLoading || jobsFailed || !jobs.length"
            @click="jobPickerOpen = !jobPickerOpen"
          >
            <span class="truncate">{{ selectedJobTitle }}</span>
            <ChevronDown class="h-4 w-4 shrink-0 text-[#0037b0] transition" :class="jobPickerOpen ? 'rotate-180' : ''" />
          </button>
          <div v-if="jobPickerOpen" class="absolute left-[72px] top-[48px] z-20 w-[280px] overflow-hidden rounded-lg border border-[#b9c5e8] bg-white py-1 shadow-xl">
            <button
              v-for="job in jobs"
              :key="job.id"
              class="flex w-full items-center justify-between gap-3 px-4 py-2.5 text-left text-[14px] leading-5 transition hover:bg-[#eff4ff]"
              :class="String(job.id) === String(selectedJobId) ? 'bg-[#eff4ff] font-semibold text-[#0037b0]' : 'text-[#121c2a]'"
              @click="selectJob(job)"
            >
              <span class="truncate">{{ job.title }}</span>
              <Check v-if="String(job.id) === String(selectedJobId)" class="h-4 w-4 shrink-0" />
            </button>
          </div>
        </div>
        <div class="hidden h-8 w-px bg-[#d6dcf0] xl:block" />
        <div class="flex items-center gap-3">
          <label class="whitespace-nowrap text-[12px] font-medium leading-[18px] text-[#596274]">工作经验</label>
          <div class="inline-flex rounded-lg border border-[#d6dcf0] bg-[#f8faff] p-1">
            <button
              v-for="item in experienceOptions"
              :key="item"
              class="h-8 rounded-md px-3 text-[13px] font-medium leading-5 transition"
              :class="experience === item ? 'bg-white text-[#0037b0] shadow-sm ring-1 ring-[#b9c5e8]' : 'text-[#596274] hover:bg-white/70 hover:text-[#0037b0]'"
              @click="experience = item"
            >{{ item }}</button>
          </div>
        </div>
        <div class="hidden h-8 w-px bg-[#d6dcf0] xl:block" />
        <div class="flex min-w-[380px] flex-1 items-center gap-4">
          <label class="whitespace-nowrap text-[12px] font-medium leading-[18px] text-[#596274]">匹配度要求</label>
          <div class="flex min-w-0 flex-1 items-center gap-3 rounded-lg bg-[#f8faff] px-4 py-2">
            <div class="min-w-0 flex-1">
              <input :value="minMatch" class="block h-4 w-full cursor-pointer accent-[#0037b0] disabled:cursor-not-allowed" max="100" min="70" type="range" :disabled="candidatesLoading || !selectedJobId" @input="updateMatchRequirement" />
              <div class="mt-0.5 flex justify-between px-0.5 font-mono text-[10px] leading-3 text-[#747686]"><span>70</span><span>85</span><span>100</span></div>
            </div>
            <span class="w-14 text-right font-mono text-[14px] font-bold leading-5 text-[#0037b0]">{{ matchRequirementText }}</span>
          </div>
        </div>
        <button class="inline-flex h-11 items-center gap-2 rounded-lg bg-[#1d4ed8] px-5 text-[14px] font-semibold text-white shadow-sm transition hover:bg-[#0037b0] disabled:cursor-not-allowed disabled:bg-[#8aa4dc]" :disabled="jobsFailed || candidatesLoading || !selectedJobId" @click="applyFilters">
          <Filter class="h-4 w-4" />开始匹配
        </button>
      </div>
    </section>

    <section v-if="!jobsLoading && !candidatesLoading && !jobsFailed && !candidatesFailed && candidates.length" class="mb-6 grid overflow-hidden rounded-xl border border-[#d6dcf0] bg-white shadow-[0_8px_24px_rgba(18,28,42,0.06)] xl:grid-cols-2 2xl:grid-cols-[360px_430px_minmax(0,1fr)]">
      <div class="flex items-center gap-4 border-b border-[#e5eaf5] p-5 xl:border-r 2xl:border-b-0">
        <div class="relative h-40 w-40 shrink-0">
          <VChart class="h-full w-full" :option="distributionChartOption" autoresize @click="handleDistributionChartClick" />
          <div class="pointer-events-none absolute inset-0 grid place-items-center text-center">
            <div>
              <div class="font-mono text-[26px] font-bold leading-8 text-[#121c2a]">{{ selectedDistributionItem?.count || 0 }}</div>
              <div class="text-[11px] font-medium leading-4 text-[#596274]">{{ selectedDistributionItem?.label }}</div>
            </div>
          </div>
        </div>
        <div class="min-w-0 flex-1">
          <h3 class="text-[16px] font-semibold leading-6 text-[#121c2a]">候选池匹配分布</h3>
          <div class="mt-3 space-y-1.5">
            <button
              v-for="item in distributionFilterItems"
              :key="item.key"
              class="flex w-full items-center gap-2 rounded-md px-2 py-1.5 text-left transition hover:bg-[#f8faff]"
              :class="selectedDistributionSegment === item.key ? 'bg-[#eff4ff] ring-1 ring-[#c7d7f4]' : ''"
              @click="selectDistributionSegment(item.key)"
            >
              <span class="h-2.5 w-2.5 shrink-0 rounded-sm" :style="{ backgroundColor: item.color }" />
              <span class="min-w-0 flex-1">
                <span class="block text-[12px] font-semibold leading-4 text-[#121c2a]">{{ item.label }}</span>
                <span class="block text-[10px] leading-4 text-[#747686]">{{ item.description }}</span>
              </span>
              <span class="font-mono text-[13px] font-bold text-[#121c2a]">{{ item.count }}</span>
            </button>
          </div>
        </div>
      </div>

      <div class="border-b border-[#e5eaf5] p-5 2xl:border-b-0 2xl:border-r">
        <div class="min-w-0">
          <h3 class="text-[16px] font-semibold leading-6 text-[#121c2a]">匹配权重构成</h3>
          <p class="text-[10px] leading-4 text-[#747686]">当前评分模型权重</p>
        </div>
        <div class="mt-3 flex flex-col items-center gap-4 sm:flex-row">
          <div class="h-40 w-40 shrink-0">
            <VChart class="h-full w-full" :option="weightChartOption" autoresize />
          </div>
          <div class="w-full min-w-0 flex-1 space-y-1.5">
            <div v-for="item in weightDimensions" :key="item.key" class="flex items-center gap-2 text-[11px] leading-4">
              <span class="h-2.5 w-2.5 shrink-0 rounded-sm" :style="{ backgroundColor: item.color }" />
              <span class="min-w-0 flex-1 truncate text-[#596274]">{{ item.label }}</span>
              <span class="shrink-0 font-mono font-bold text-[#121c2a]">{{ item.weight }}%</span>
            </div>
            <div class="mt-2 border-t border-[#e5eaf5] pt-2 text-[10px] leading-4 text-[#747686]">
              权重合计 <strong class="font-mono text-[#121c2a]">100%</strong>
            </div>
          </div>
        </div>
      </div>

      <div class="grid grid-cols-2 divide-x divide-y divide-[#e5eaf5] sm:grid-cols-3 xl:col-span-2 xl:grid-cols-5 xl:divide-y-0 2xl:col-span-1">
        <div class="flex min-h-28 flex-col justify-center px-5 py-4">
          <span class="text-[11px] font-medium leading-4 text-[#747686]">候选人才池</span>
          <strong class="mt-1 font-mono text-[25px] leading-8 text-[#121c2a]">{{ candidateDistribution.total }}</strong>
          <span class="mt-1 text-[11px] leading-4 text-[#596274]">当前经验范围</span>
        </div>
        <div class="flex min-h-28 flex-col justify-center px-5 py-4">
          <span class="text-[11px] font-medium leading-4 text-[#747686]">达标率</span>
          <strong class="mt-1 font-mono text-[25px] leading-8 text-[#1d4ed8]">{{ candidateDistribution.qualifiedRate }}%</strong>
          <span class="mt-1 text-[11px] leading-4 text-[#596274]">{{ candidateDistribution.qualified }} 人进入推荐</span>
        </div>
        <div class="flex min-h-28 flex-col justify-center px-5 py-4">
          <span class="text-[11px] font-medium leading-4 text-[#747686]">平均匹配度</span>
          <strong class="mt-1 font-mono text-[25px] leading-8 text-[#121c2a]">{{ candidateDistribution.average }}</strong>
          <span class="mt-1 text-[11px] leading-4 text-[#596274]">人才池平均分</span>
        </div>
        <div class="flex min-h-28 flex-col justify-center px-5 py-4">
          <span class="text-[11px] font-medium leading-4 text-[#747686]">最高匹配度</span>
          <strong class="mt-1 font-mono text-[25px] leading-8 text-[#047857]">{{ candidateDistribution.highest }}</strong>
          <span class="mt-1 text-[11px] leading-4 text-[#596274]">当前岗位最高分</span>
        </div>
        <div class="col-span-2 flex min-h-28 flex-col justify-center px-5 py-4 sm:col-span-1">
          <span class="text-[11px] font-medium leading-4 text-[#747686]">临界候选</span>
          <strong class="mt-1 font-mono text-[25px] leading-8 text-[#d97706]">{{ candidateDistribution.borderline }}</strong>
          <span class="mt-1 text-[11px] leading-4 text-[#596274]">距阈值不足 10 分</span>
        </div>
      </div>
    </section>

    <section class="flex flex-col gap-4">
      <div v-if="jobsFailed || candidatesFailed" class="grid min-h-[220px] place-items-center rounded-lg border border-[#f1b8b8] bg-[#fff8f7] text-[16px] font-semibold text-[#ba1a1a]">
        <div class="flex items-center gap-2"><AlertCircle class="h-5 w-5" />请求失败</div>
      </div>
      <div v-else-if="jobsLoading" class="grid min-h-[220px] place-items-center rounded-lg border border-[#c4c5d7] bg-white text-[16px] font-semibold text-[#434655]">
        <div class="flex items-center gap-2"><LoaderCircle class="h-5 w-5 animate-spin" />正在加载企业职位</div>
      </div>
      <div v-else-if="candidatesLoading" class="rounded-xl border border-[#c4c5d7] bg-white px-8 py-7 shadow-[0_10px_28px_rgba(18,28,42,0.08)]">
        <div class="mx-auto max-w-2xl">
          <div class="mb-4 flex items-start justify-between gap-4">
            <div class="min-w-0">
              <p class="flex items-center gap-2 text-[16px] font-semibold leading-6 text-[#121c2a]">
                <LoaderCircle class="h-4 w-4 animate-spin text-[#1d4ed8]" />正在生成候选人推荐
              </p>
              <p class="mt-1 text-[13px] leading-5 text-[#434655]">{{ recommendationStage }}</p>
              <p v-if="recommendationTaskId" class="mt-1 font-mono text-[11px] leading-4 text-[#747686]">任务 {{ recommendationTaskId.slice(0, 8) }}</p>
            </div>
            <span class="shrink-0 font-mono text-[18px] font-semibold leading-7 text-[#0037b0]">{{ recommendationProgress }}%</span>
          </div>
          <div class="h-2.5 overflow-hidden rounded-full bg-[#d9e3f6]">
            <div class="h-full rounded-full bg-[#1d4ed8] transition-all duration-500 ease-out" :style="{ width: `${recommendationProgress}%` }" />
          </div>
          <p class="mt-3 text-[12px] leading-[18px] text-[#747686]">进度来自后端推荐任务，会按已处理候选人数量和 Neo4j 图谱链路生成阶段实时更新。</p>
        </div>
      </div>
      <div v-else-if="!selectedJobId" class="grid min-h-[220px] place-items-center rounded-lg border border-[#c4c5d7] bg-white text-[16px] font-semibold text-[#434655]">请先上传或发布一个已启用岗位，再进行候选人推荐。</div>
      <div v-else-if="!visibleCandidates.length" class="grid min-h-[220px] place-items-center rounded-lg border border-[#c4c5d7] bg-white text-[16px] font-semibold text-[#434655]">{{ candidates.length ? `当前${selectedDistributionLabel}分组暂无候选人` : '暂无候选人推荐' }}</div>
      <article v-for="candidate in visibleCandidates" v-else :key="candidateKey(candidate)" class="group grid items-center gap-5 rounded-xl border border-[#d6dcf0] bg-white p-5 shadow-sm transition hover:-translate-y-px hover:border-[#b9c5e8] hover:shadow-[0_10px_28px_rgba(18,28,42,0.08)] xl:grid-cols-[minmax(300px,1.1fr)_minmax(420px,1.4fr)_310px]">
        <div class="min-w-[300px]">
          <div class="flex items-center gap-4">
            <div class="grid h-14 w-14 shrink-0 place-items-center rounded-full border border-[#b9c5e8] bg-[#edf4ff] text-[20px] font-semibold text-[#0037b0] shadow-inner">{{ candidate.name.slice(0, 1) }}</div>
            <div class="min-w-0">
              <div class="flex flex-wrap items-baseline gap-2">
                <h3 class="text-[20px] font-semibold leading-7">{{ candidate.name }}</h3>
                <span class="text-[12px] leading-[18px] text-[#434655]">{{ candidate.experience }}</span>
              </div>
              <p class="mt-1 flex items-center gap-2 text-[14px] leading-[22px] text-[#434655]"><BriefcaseBusiness class="h-4 w-4 shrink-0" /><span class="truncate">{{ candidate.current }}</span></p>
              <p class="mt-1 flex items-center gap-2 text-[12px] text-[#747686]"><MapPin class="h-4 w-4 shrink-0" /><span class="truncate">{{ candidate.city }} · 期望 {{ candidate.expectedSalary }}</span></p>
            </div>
          </div>

          <div v-if="candidateWeightVisuals[candidateKey(candidate)]" class="mt-4 border-t border-[#edf1fb] pt-3">
            <div class="flex items-center justify-between gap-3">
              <span class="text-[12px] font-semibold text-[#121c2a]">个人得分构成</span>
              <span class="whitespace-nowrap text-[10px] text-[#747686]">六维合计 <strong class="font-mono text-[#0037b0]">{{ candidateWeightVisuals[candidateKey(candidate)].contributionTotal }} 分</strong></span>
            </div>
            <div class="mt-2 flex items-center gap-3">
              <div class="h-32 w-32 shrink-0">
                <VChart class="h-full w-full" :option="candidateWeightVisuals[candidateKey(candidate)].option" autoresize />
              </div>
              <div class="min-w-0 flex-1 space-y-1">
                <div v-for="item in candidateWeightVisuals[candidateKey(candidate)].dimensions" :key="`${candidateKey(candidate)}-${item.key}`" class="flex items-center gap-1.5 text-[10px] leading-4">
                  <span class="h-2 w-2 shrink-0 rounded-sm" :style="{ backgroundColor: item.color }" />
                  <span class="min-w-0 flex-1 truncate text-[#596274]">{{ item.label }}</span>
                  <span class="shrink-0 font-mono font-bold text-[#121c2a]">{{ item.contribution }}/{{ item.weight }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div class="flex items-center justify-between gap-5 border-y border-[#edf1fb] py-4 xl:border-x xl:border-y-0 xl:px-6 xl:py-0">
          <div class="flex min-w-0 flex-1 flex-col gap-3">
            <div class="flex flex-wrap gap-2">
              <span v-if="isV2Result(candidate)" :class="['rounded-md px-2.5 py-1 text-[12px] font-medium leading-[18px]', eligibilityClass(candidate.eligibilityStatus)]">{{ eligibilityLabel(candidate.eligibilityStatus) }}</span>
              <span v-for="skill in candidate.matchedSkills.slice(0, 3)" :key="`hit-${candidateKey(candidate)}-${skill}`" class="rounded-md bg-[#ecfdf5] px-2.5 py-1 text-[12px] font-medium leading-[18px] text-[#047857]">命中：{{ skill }}</span>
              <span v-for="skill in candidate.missingSkills.slice(0, 2)" :key="`miss-${candidateKey(candidate)}-${skill}`" class="rounded-md bg-[#fff8f7] px-2.5 py-1 text-[12px] font-medium leading-[18px] text-[#ba1a1a]">缺口：{{ skill }}</span>
              <span v-for="tag in candidate.tags" :key="tag" class="rounded-md bg-[#eff4ff] px-2.5 py-1 text-[12px] font-medium leading-[18px] text-[#0037b0]">{{ tag }}</span>
              <span v-if="candidate.recommendationReasons[0]" class="rounded-md bg-[#ecfdf5] px-2.5 py-1 text-[12px] font-medium leading-[18px] text-[#047857]">{{ candidate.recommendationReasons[0] }}</span>
              <span v-if="candidate.gapAnalysis.length && !candidate.missingSkills.length" class="rounded-md bg-[#fff8f7] px-2.5 py-1 text-[12px] font-medium leading-[18px] text-[#ba1a1a]">缺口 {{ candidate.gapAnalysis.length }} 项</span>
              <span v-if="!candidate.tags.length && !candidate.recommendationReasons.length && !candidate.matchedSkills.length" class="rounded-md bg-[#f8f9ff] px-2.5 py-1 text-[12px] leading-[18px] text-[#747686]">暂无标签</span>
            </div>
            <div v-if="candidate.pathEvidences.length" class="rounded-lg border border-[#d9e3f6] bg-white px-3 py-2">
              <p class="mb-1 text-[12px] font-semibold text-[#121c2a]">路径证据</p>
              <ul class="space-y-1 text-[12px] leading-[18px] text-[#434655]">
                <li v-for="evidence in candidate.pathEvidences.slice(0, 2)" :key="evidenceText(evidence)">{{ evidenceText(evidence) }}</li>
              </ul>
            </div>
          </div>
          <div class="flex shrink-0 items-center gap-3">
            <div class="text-right">
              <div class="text-[12px] leading-[18px] text-[#434655]">岗位匹配度</div>
              <div class="text-[12px] font-medium leading-[18px] text-[#0037b0]">{{ candidate.level }}</div>
            </div>
            <div class="relative h-[68px] w-[68px] shrink-0" title="岗位综合匹配度">
              <svg class="h-full w-full -rotate-90" viewBox="0 0 36 36"><path d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831" fill="none" stroke="#d9e3f6" stroke-width="3" /><path d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831" fill="none" :stroke="candidate.match >= 88 ? '#16a34a' : '#1d4ed8'" stroke-linecap="round" stroke-width="3" :stroke-dasharray="`${candidate.match}, 100`" /></svg>
              <span class="absolute inset-0 grid place-items-center font-mono text-[14px] font-bold">{{ candidate.match }}%</span>
            </div>
          </div>
        </div>

        <div class="flex flex-col items-stretch gap-2 xl:items-end">
          <div class="grid grid-cols-[44px_1fr_1fr] gap-2">
            <button class="grid h-11 w-11 place-items-center rounded-lg border border-[#d6dcf0] bg-white text-[#596274] transition hover:border-[#b9c5e8] hover:bg-[#f8faff] hover:text-[#ba1a1a] disabled:cursor-wait disabled:text-[#9aa3b8]" :disabled="actionLoading[candidateKey(candidate)]" title="暂不合适" aria-label="暂不合适" @click="dismiss(candidate)">
              <UserX class="h-4 w-4" />
            </button>
            <button class="inline-flex h-11 items-center justify-center gap-2 rounded-lg bg-[#1d4ed8] px-3 text-[14px] font-semibold text-white shadow-sm transition hover:bg-[#0037b0] disabled:cursor-wait disabled:bg-[#8aa4dc]" :disabled="isInvited(candidate) || actionLoading[candidateKey(candidate)]" @click="inviteCandidate(candidate)">
              <Send class="h-4 w-4" />{{ actionLoading[candidateKey(candidate)] ? '提交中' : isInvited(candidate) ? '已邀' : '邀面试' }}
            </button>
            <button class="inline-flex h-11 items-center justify-center gap-2 rounded-lg border border-[#b9c5e8] bg-[#f8faff] px-3 text-[14px] font-semibold text-[#0037b0] transition hover:border-[#1d4ed8] hover:bg-[#eff4ff]" @click="openDetail(candidate)">
              <MessageSquare class="h-4 w-4" />看简历
            </button>
          </div>
          <p v-if="actionFailed[candidateKey(candidate)]" class="text-[12px] font-semibold text-[#ba1a1a]">请求失败</p>
        </div>
      </article>
    </section>

    <div class="mt-4 flex items-center justify-between">
      <span class="text-[12px] leading-[18px] text-[#434655]">人才池共 {{ candidateDistribution.total }} 人，{{ selectedDistributionLabel }} {{ filteredCandidates.length }} 人，当前展示 {{ visibleCandidates.length }} 人</span>
      <div class="flex items-center gap-1">
        <button class="grid h-8 w-8 place-items-center rounded border border-[#c4c5d7] text-[#747686] disabled:cursor-not-allowed disabled:opacity-50" :disabled="candidatePageNum <= 1 || candidatesLoading" @click="changePage(candidatePageNum - 1)"><ChevronLeft class="h-4 w-4" /></button>
        <button v-for="page in pageButtons" :key="page" class="grid h-8 w-8 place-items-center rounded border text-[14px] font-medium" :class="page === candidatePageNum ? 'border-[#0037b0] bg-[#0037b0] text-white' : 'border-[#c4c5d7] bg-white text-[#121c2a]'" @click="changePage(page)">{{ page }}</button>
        <button class="grid h-8 w-8 place-items-center rounded border border-[#c4c5d7] text-[#747686] disabled:cursor-not-allowed disabled:opacity-50" :disabled="candidatePageNum >= candidatePages || candidatesLoading" @click="changePage(candidatePageNum + 1)"><ChevronRight class="h-4 w-4" /></button>
      </div>
    </div>

    <Teleport to="body">
      <div v-if="detailCandidate" class="fixed inset-0 z-50 flex items-center justify-center bg-black/35 p-4">
        <div class="flex max-h-[88vh] w-full max-w-3xl flex-col overflow-hidden rounded-lg border border-[#c4c5d7] bg-white shadow-2xl">
          <header class="flex shrink-0 items-start justify-between gap-4 border-b border-[#d9e3f6] px-6 py-5">
            <div>
              <h3 class="text-[24px] font-semibold leading-8">{{ detailCandidate.name }}</h3>
              <p class="mt-1 text-[14px] leading-[22px] text-[#434655]">{{ detailCandidate.current }} · {{ detailCandidate.experience }}</p>
            </div>
            <button class="rounded-md p-1 text-[#747686] transition hover:bg-[#eff4ff] hover:text-[#121c2a]" aria-label="关闭候选人详情" @click="closeDetail"><X class="h-5 w-5" /></button>
          </header>

          <div class="min-h-0 flex-1 overscroll-contain overflow-y-auto px-6 py-5">

          <div v-if="detailCandidate.detailError" class="mb-5 rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-semibold leading-[22px] text-[#ba1a1a]">请求失败</div>

          <div class="grid gap-4 md:grid-cols-3">
            <div class="rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-4">
              <p class="text-[12px] leading-[18px] text-[#747686]">综合匹配度</p>
              <p class="mt-1 font-mono text-[24px] font-bold text-[#0037b0]">{{ detailCandidate.match }}%</p>
              <p class="text-[12px] leading-[18px] text-[#434655]">{{ detailCandidate.level }}</p>
            </div>
            <div v-if="isV2Result(detailCandidate)" class="rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-4">
              <p class="text-[12px] leading-[18px] text-[#747686]">准入与证据</p>
              <p class="mt-1 text-[16px] font-semibold leading-6">{{ eligibilityLabel(detailCandidate.eligibilityStatus) }}</p>
              <p class="text-[12px] leading-[18px] text-[#434655]">可信度 {{ Math.round(detailCandidate.confidenceScore || 0) }} · 完整度 {{ Math.round(detailCandidate.completenessScore || 0) }}</p>
            </div>
            <div v-else class="rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-4">
              <p class="text-[12px] leading-[18px] text-[#747686]">分项得分</p>
              <p class="mt-1 text-[16px] font-semibold leading-6">规则分 {{ Math.round(detailCandidate.ruleScore || 0) }}</p>
              <p class="text-[12px] leading-[18px] text-[#434655]">图谱命中分 {{ Math.round(detailCandidate.graphScore || 0) }}</p>
            </div>
            <div class="rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-4">
              <p class="text-[12px] leading-[18px] text-[#747686]">Neo4j 链路证据</p>
              <p class="mt-1 text-[16px] font-semibold leading-6">{{ matchPathCount(detailCandidate) }} 条链路</p>
              <p class="text-[12px] leading-[18px] text-[#434655]">{{ matchEvidenceCount(detailCandidate) }} 条图谱证据</p>
            </div>
            <div class="rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-4">
              <p class="text-[12px] leading-[18px] text-[#747686]">所在城市</p>
              <p class="mt-1 text-[16px] font-semibold leading-6">{{ detailCandidate.city }}</p>
              <p class="text-[12px] leading-[18px] text-[#434655]">期望 {{ detailCandidate.expectedSalary }}</p>
            </div>
            <div class="rounded-lg border border-[#c4c5d7] bg-[#f8f9ff] p-4 md:col-span-2">
              <p class="text-[12px] leading-[18px] text-[#747686]">流程状态</p>
              <p class="mt-1 text-[16px] font-semibold leading-6">{{ detailCandidate.statusText || '已进入推荐' }}</p>
              <p class="text-[12px] leading-[18px] text-[#434655]">{{ detailCandidate.status || 'SUBMITTED' }}</p>
            </div>
          </div>

          <MatchV2Breakdown v-if="isV2Result(detailCandidate)" class="mt-5" :result="detailCandidate" />

          <MatchReasoningChain
            v-if="detailReasoningChain"
            class="mt-5"
            :chain="detailReasoningChain"
            :candidate-label="detailCandidate.name"
            :job-label="selectedJobTitle"
            :match-path-graph="detailCandidate.matchPathGraph"
            :loading="detailCandidate.detailLoading"
          />

          <div class="mt-5 grid gap-4 md:grid-cols-2">
            <div class="rounded-lg border border-[#c4c5d7] p-4">
              <h4 class="text-[16px] font-semibold leading-6">推荐理由</h4>
              <p class="mt-2 text-[14px] leading-[22px] text-[#434655]">{{ detailCandidate.reason || '暂无推荐理由' }}</p>
            </div>
            <div class="rounded-lg border border-[#c4c5d7] p-4">
              <h4 class="text-[16px] font-semibold leading-6">风险提示</h4>
              <p class="mt-2 text-[14px] leading-[22px] text-[#434655]">{{ detailCandidate.risk || '暂无明显风险' }}</p>
            </div>
          </div>

          <div class="mt-5 grid gap-4 md:grid-cols-2">
            <div class="rounded-lg border border-[#c4c5d7] p-4">
              <h4 class="text-[16px] font-semibold leading-6">匹配技能</h4>
              <div class="mt-3 flex flex-wrap gap-2">
                <span v-for="skill in detailCandidate.matchedSkills" :key="skill" class="rounded-md bg-[#eff4ff] px-2.5 py-1 text-[12px] leading-[18px] text-[#0037b0]">{{ skill }}</span>
                <span v-if="!detailCandidate.matchedSkills.length" class="text-[14px] leading-[22px] text-[#747686]">暂无数据</span>
              </div>
            </div>
            <div class="rounded-lg border border-[#c4c5d7] p-4">
              <h4 class="text-[16px] font-semibold leading-6">待补能力</h4>
              <div class="mt-3 flex flex-wrap gap-2">
                <span v-for="skill in detailCandidate.missingSkills" :key="skill" class="rounded-md bg-[#fff8f7] px-2.5 py-1 text-[12px] leading-[18px] text-[#ba1a1a]">{{ skill }}</span>
                <span v-if="!detailCandidate.missingSkills.length" class="text-[14px] leading-[22px] text-[#747686]">暂无明显短板</span>
              </div>
            </div>
          </div>

          <div v-if="detailCandidate.projectEvidence.length" class="mt-5 rounded-lg border border-[#c4c5d7] p-4">
            <h4 class="text-[16px] font-semibold leading-6">项目支撑依据</h4>
            <ul class="mt-3 space-y-2 text-[14px] leading-[22px] text-[#434655]">
              <li v-for="evidence in detailCandidate.projectEvidence" :key="evidence">{{ evidence }}</li>
            </ul>
          </div>

          <div class="mt-5 grid gap-4 md:grid-cols-2">
            <div class="rounded-lg border border-[#c4c5d7] p-4 md:col-span-2">
              <h4 class="text-[16px] font-semibold leading-6">智能推荐理由</h4>
              <ul class="mt-3 space-y-2 text-[14px] leading-[22px] text-[#434655]">
                <li v-for="reason in detailCandidate.recommendationReasons" :key="reason">{{ reason }}</li>
                <li v-if="!detailCandidate.recommendationReasons.length">{{ detailCandidate.reason || '暂无推荐理由' }}</li>
              </ul>
            </div>
            <div class="rounded-lg border border-[#c4c5d7] p-4 md:col-span-2">
              <h4 class="text-[16px] font-semibold leading-6">匹配短板分析</h4>
              <div class="mt-3 grid gap-3 md:grid-cols-[190px_1fr]">
                <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] px-3 py-2">
                  <p class="text-[11px] font-semibold leading-4 text-[#6b7280]">技能覆盖</p>
                  <p class="mt-1 text-[13px] font-semibold leading-5 text-[#047857]">{{ detailCandidate.skillCoverageText }}</p>
                </div>
                <div class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-3 py-2">
                  <p class="text-[11px] font-semibold leading-4 text-[#93000a]">待提升</p>
                  <ul v-if="detailCandidate.weaknessAnalysis.length" class="mt-1 space-y-1 text-[13px] leading-5 text-[#7f1d1d]">
                    <li v-for="gap in detailCandidate.weaknessAnalysis" :key="gapTitle(gap)">
                      <span class="font-semibold">{{ gapTitle(gap) }}</span>
                      <span v-if="gap.importance">：{{ gap.importance }}</span>
                      <span v-if="gap.reason">，{{ gap.reason }}</span>
                      <span v-if="gap.suggestion">，建议 {{ gap.suggestion }}</span>
                    </li>
                  </ul>
                  <p v-else class="mt-1 text-[13px] leading-5 text-[#747686]">暂无明显匹配短板</p>
                </div>
              </div>
            </div>
          </div>

          <div class="mt-5 rounded-lg border border-[#c4c5d7] p-4">
            <div class="flex items-center justify-between gap-3">
              <h4 class="text-[16px] font-semibold leading-6">Neo4j 关系链路证据</h4>
              <button
                v-if="sortedPathEvidences.length > 5"
                type="button"
                class="shrink-0 rounded-md border border-[#d9e3f6] px-2.5 py-1 text-[12px] font-semibold leading-4 text-[#0037b0] transition hover:bg-[#eff4ff]"
                @click="pathEvidenceExpanded = !pathEvidenceExpanded"
              >
                {{ pathEvidenceExpanded ? '收起' : `展开全部 ${sortedPathEvidences.length} 条` }}
              </button>
            </div>
            <ul class="mt-3 space-y-2 text-[14px] leading-[22px] text-[#434655]">
              <li v-for="evidence in visiblePathEvidences" :key="evidenceText(evidence)">{{ evidenceText(evidence) }}</li>
              <li v-if="!sortedPathEvidences.length">本次没有生成 Neo4j 关系链路</li>
            </ul>
            <p v-if="hiddenPathEvidenceCount" class="mt-2 text-[12px] leading-[18px] text-[#747686]">已默认展示最重要的 5 条，还有 {{ hiddenPathEvidenceCount }} 条可展开查看。</p>
          </div>

          <div class="mt-5 flex flex-wrap gap-4 border-t border-[#c4c5d7] pt-4 text-[14px] leading-[22px] text-[#434655]">
            <span v-if="detailCandidate.phone" class="inline-flex items-center gap-2"><Phone class="h-4 w-4" />{{ detailCandidate.phone }}</span>
            <span v-if="detailCandidate.email" class="inline-flex items-center gap-2"><Mail class="h-4 w-4" />{{ detailCandidate.email }}</span>
            <span v-if="!detailCandidate.phone && !detailCandidate.email">暂无联系方式</span>
          </div>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

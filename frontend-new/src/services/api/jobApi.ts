import { http } from './http'
import { AI_REQUEST_TIMEOUT_MS } from '@/config/timeouts'
import { normalizePage } from '@/services/adapters/pagination.adapter'
import type { JobDimensionWeightsV2, JobItem, JobRequirementV2, MatchEvidence, MatchGap, MatchReasoningChain, MatchSkillDetail } from '@/types/job'
import type { PageResult } from '@/types/common'
import type { ResumeGraph } from '@/types/resume'

export interface JobDocument {
  documentId: number | string
  documentType?: string
  title?: string
  fileName?: string
  fileSize?: number
  fileUrl?: string
  status?: string
  parseStage?: string
  parseProgress?: number
  parseMessage?: string
  parseError?: string
  ownerUserId?: number | string
  createdAt?: string
  parsedAt?: string
  jobId?: number | string
  generatedJobId?: number | string
  job?: Partial<JobItem>
}

export type ParsedJdText = Partial<Pick<JobItem, 'jobName' | 'title' | 'department' | 'city' | 'salaryMin' | 'salaryMax' | 'educationRequirement' | 'workYearsRequirement' | 'jobDescription' | 'requirements' | 'skills' | 'jobRequirements'>>

export interface JobRequirementsV2Response {
  jobId: number | string
  status: string
  requirementVersion: number
  requirements: JobRequirementV2[]
  v2Ready: boolean
}

export interface RecommendJobsResult {
  resumeId?: number | string
  resumeTitle?: string
  generatedAt?: string
  diagnosticContractVersion: number
  inferenceStatus?: string
  pendingInferenceCount?: number
  inferenceTaskIds?: Array<number | string>
  items: JobItem[]
  diagnosticItems: JobItem[]
}

export interface InferenceTasksStatus {
  taskIds: Array<number | string>
  total: number
  active: number
  completed: number
  failed: number
  superseded: number
  settled: boolean
  hasEnhancedResult: boolean
  hasTerminalUpdate: boolean
  updatedAt?: string
  counts: Record<string, number>
}

export interface RecommendJobsTask {
  taskId: string
  status: 'RUNNING' | 'COMPLETED' | 'FAILED' | string
  stage?: string
  message?: string
  progress?: number
  cacheHit?: boolean
  cachedAt?: string
  error?: string
  result?: RecommendJobsResult
}

function normalizeSalary(input: any): string | undefined {
  if (input?.salary) return String(input.salary)
  const format = (value: unknown) => {
    const num = Number(value)
    if (!Number.isFinite(num) || num <= 0) return ''
    return `${num >= 1000 ? Math.round(num / 1000) : num}k`
  }
  const min = format(input?.salaryMin)
  const max = format(input?.salaryMax)
  if (min && max) return `${min}-${max}`
  if (min) return `${min} 起`
  if (max) return `${max} 以内`
  return undefined
}

function normalizeStringList(input: any): string[] {
  if (!input) return []
  const source = Array.isArray(input) ? input : String(input).split(/[,，、]/)
  return source
    .map((item) => {
      if (typeof item === 'string') return item
      return item?.skillName ?? item?.name ?? item?.title ?? item?.snippet ?? ''
    })
    .map((item) => String(item).trim())
    .filter(Boolean)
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
    result.push({
      type: item.type,
      field: item.field,
      snippet,
      weight: Number.isFinite(Number(item.weight)) ? Number(item.weight) : undefined,
      properties: item.properties
    })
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
    result.push({
      skillName,
      name: item.name ?? skillName,
      importance: item.importance,
      relationType: item.relationType,
      reason: item.reason,
      suggestion: item.suggestion
    })
  }
  return result
}

function normalizeSkillDetailList(input: any): MatchSkillDetail[] {
  if (!Array.isArray(input)) return []
  return input
    .filter((item) => item && typeof item === 'object')
    .map((item) => ({
      skillName: String(item.skillName ?? item.name ?? '').trim(),
      name: String(item.name ?? item.skillName ?? '').trim(),
      matchedSkillName: item.matchedSkillName,
      canonicalSkillName: item.canonicalSkillName,
      matchType: item.matchType,
      personLevel: Number.isFinite(Number(item.personLevel)) ? Number(item.personLevel) : undefined,
      requiredLevel: Number.isFinite(Number(item.requiredLevel)) ? Number(item.requiredLevel) : undefined,
      score: Number.isFinite(Number(item.score)) ? Number(item.score) : undefined,
      weight: Number.isFinite(Number(item.weight)) ? Number(item.weight) : undefined,
      gap: Number.isFinite(Number(item.gap)) ? Number(item.gap) : undefined,
      status: item.status,
      importance: item.importance,
      suggestion: item.suggestion,
      evidence: item.evidence
    }))
    .filter((item) => Boolean(item.skillName))
}

function normalizeReasoningChain(input: any): MatchReasoningChain | undefined {
  if (!input || typeof input !== 'object' || !input.summary || !Array.isArray(input.paths) || !Array.isArray(input.dimensions)) return undefined
  return input as MatchReasoningChain
}

function normalizeGraphMaybe(input: any): ResumeGraph | undefined {
  if (!input || !Array.isArray(input.nodes) || !Array.isArray(input.links)) return undefined
  return normalizeGraph(input)
}

function normalizeGraph(graph: ResumeGraph): ResumeGraph {
  return {
    ...graph,
    nodes: (graph.nodes || []).map(normalizeGraphNode),
    links: (graph.links || []).map((link) => {
      const type = link.type || link.relation || rawRelationType(link.name)
      const label = link.label || relationLabel(type || link.name)
      return {
        ...link,
        type,
        relation: type,
        name: label,
        label
      }
    }),
    categories: graph.categories?.map((category) => ({
      ...category,
      name: normalizeCategory(category.name),
      label: category.label || categoryLabel(category.name)
    }))
  }
}

function normalizeCategory(category?: string) {
  const normalized = String(category || '').toUpperCase()
  const aliases: Record<string, string> = {
    COMPANY: 'COMPANY',
    ENTERPRISE: 'COMPANY',
    JOB: 'JOB',
    SKILL: 'SKILL',
    ABILITY: 'ABILITY',
    CITY: 'CITY',
    PERSON: 'PERSON',
    RESUME: 'RESUME',
    PROJECT: 'PROJECT',
    EVIDENCE: 'EVIDENCE',
    REQUIREMENT: 'REQUIREMENT'
  }
  return aliases[normalized] || normalized || 'SKILL'
}

function categoryLabel(category?: string) {
  const labels: Record<string, string> = {
    COMPANY: '企业',
    JOB: '岗位',
    SKILL: '技能',
    ABILITY: '能力方向',
    CITY: '城市',
    PERSON: '人才',
    RESUME: '简历',
    PROJECT: '项目',
    EVIDENCE: '简历证据',
    REQUIREMENT: '岗位要求'
  }
  return labels[normalizeCategory(category)] || category || '节点'
}

function rawRelationType(value?: string) {
  const raw = String(value || '')
  return raw.includes('_') ? raw : ''
}

function relationLabel(value?: string) {
  const labels: Record<string, string> = {
    PUBLISHES: '发布岗位',
    REQUIRES_SKILL: '必需技能',
    PREFERS_SKILL: '加分技能',
    LOCATED_IN: '工作城市',
    BELONGS_TO: '属于方向',
    MATCHES: '岗位匹配',
    HAS_RESUME: '拥有简历',
    HAS_SKILL: '掌握技能',
    HAS_EVIDENCE: '包含证据',
    USES_SKILL: '证明技能',
    HAS_REQUIREMENT: '包含要求',
    SUPPORTS: '支持要求'
  }
  return labels[String(value || '')] || value || '关联'
}

function normalizeJob(input: any): JobItem {
  const matchScore = input?.finalScore ?? input?.matchScore ?? input?.matchRate ?? input?.score ?? input?.match ?? 0
  const suggestions = normalizeStringList(input?.suggestions)
  const skills = Array.isArray(input?.skills) ? input.skills : []
  return {
    id: input?.jobId ?? input?.id,
    jobId: input?.jobId ?? input?.id,
    resumeId: input?.resumeId,
    enterpriseId: input?.enterpriseId ?? input?.enterprise?.enterpriseId,
    documentId: input?.documentId,
    title: input?.title ?? input?.jobName ?? '未命名职位',
    jobName: input?.jobName,
    company: input?.company ?? input?.enterpriseName,
    enterpriseName: input?.enterpriseName,
    enterprise: input?.enterprise,
    city: input?.city,
    department: input?.department,
    salary: normalizeSalary(input),
    salaryMin: input?.salaryMin,
    salaryMax: input?.salaryMax,
    educationRequirement: input?.educationRequirement,
    workYearsRequirement: input?.workYearsRequirement,
    jobDescription: input?.jobDescription,
    requirements: input?.requirements,
    skills,
    finalScore: Number.isFinite(Number(input?.finalScore)) ? Number(input.finalScore) : undefined,
    match: Math.round(matchScore),
    score: Math.round(matchScore),
    ruleScore: Number.isFinite(Number(input?.ruleScore)) ? Number(input.ruleScore) : undefined,
    graphScore: Number.isFinite(Number(input?.graphScore)) ? Number(input.graphScore) : undefined,
    graphMatch: input?.graphMatch,
    pathEvidences: normalizeEvidenceList(input?.pathEvidences),
    graphPathEvidences: normalizeEvidenceList(input?.graphPathEvidences),
    graphReasoningAvailable: input?.graphReasoningAvailable === true,
    gapAnalysis: normalizeGapList(input?.gapAnalysis),
    recommendationReasons: normalizeStringList(input?.recommendationReasons),
    scoreFactors: input?.scoreFactors,
    dimensionScores: input?.dimensionScores,
    scoreBreakdown: input?.scoreBreakdown,
    matchPathGraph: normalizeGraphMaybe(input?.matchPathGraph),
    reasoningChain: normalizeReasoningChain(input?.reasoningChain),
    matchedSkills: normalizeStringList(input?.matchedSkills),
    missingSkills: normalizeStringList(input?.missingSkills),
    matchedSkillDetails: normalizeSkillDetailList(input?.matchedSkillDetails),
    missingSkillDetails: normalizeGapList(input?.missingSkillDetails),
    weaknesses: normalizeStringList(input?.weaknesses),
    projectEvidence: normalizeStringList(input?.projectEvidence),
    matchRate: Math.round(matchScore),
    matchScore: Number.isFinite(Number(matchScore)) ? Number(matchScore) : undefined,
    matchLevel: input?.matchLevel,
    matchLevelText: input?.matchLevelText ?? input?.level,
    runId: input?.runId,
    matchRunId: input?.matchRunId,
    engineVersion: input?.engineVersion,
    weightVersion: input?.weightVersion,
    algorithmVersion: input?.algorithmVersion,
    graphVersion: input?.graphVersion,
    eligibilityStatus: input?.eligibilityStatus,
    requiresReview: Boolean(input?.requiresReview),
    diagnosticOnly: Boolean(input?.diagnosticOnly),
    confidenceScore: Number.isFinite(Number(input?.confidenceScore)) ? Number(input.confidenceScore) : undefined,
    completenessScore: Number.isFinite(Number(input?.completenessScore)) ? Number(input.completenessScore) : undefined,
    requirementResults: Array.isArray(input?.requirementResults) ? input.requirementResults : [],
    missingRequirements: Array.isArray(input?.missingRequirements) ? input.missingRequirements : [],
    reviewItems: Array.isArray(input?.reviewItems) ? input.reviewItems : [],
    v2Ready: input?.v2Ready,
    v2Readiness: input?.v2Readiness,
    tags: normalizeStringList(input?.tags ?? input?.matchedSkills ?? input?.skills),
    gaps: normalizeStringList(input?.gaps ?? input?.missingSkills),
    suggestions,
    reason: input?.reason ?? suggestions[0],
    status: input?.status,
    parseStatus: input?.parseStatus,
    versionNo: input?.versionNo,
    isActive: input?.isActive,
    requiredSkillCount: input?.requiredSkillCount,
    bonusSkillCount: input?.bonusSkillCount,
    jobType: input?.jobType,
    direction: input?.direction,
    createdAt: input?.createdAt,
    updatedAt: input?.updatedAt,
    applicationId: input?.applicationId,
    applicationStatus: input?.applicationStatus,
    applicationStatusText: input?.applicationStatusText,
    applied: input?.applied,
    isMock: input?.isMock
  }
}

export { normalizeJob }

function normalizeRecommendJobsResult(input: any): RecommendJobsResult {
  return {
    ...input,
    diagnosticContractVersion: Number(input?.diagnosticContractVersion || 0),
    items: (input?.items || []).map(normalizeJob),
    diagnosticItems: (input?.diagnosticItems || []).map(normalizeJob)
  }
}

function normalizeRecommendJobsTask(input: any): RecommendJobsTask {
  return {
    taskId: String(input?.taskId || ''),
    status: String(input?.status || 'RUNNING'),
    stage: input?.stage,
    message: input?.message,
    progress: Number.isFinite(Number(input?.progress)) ? Math.max(0, Math.min(100, Math.round(Number(input.progress)))) : 0,
    cacheHit: Boolean(input?.cacheHit),
    cachedAt: input?.cachedAt,
    error: input?.error,
    result: input?.result ? normalizeRecommendJobsResult(input.result) : undefined
  }
}

export const jobApi = {
  async list(params?: Record<string, unknown>) {
    const page = normalizePage<any>(await http.get('/jobs', { params }))
    return { ...page, records: page.records.map(normalizeJob) }
  },

  async enterpriseJobs(params?: Record<string, unknown>): Promise<PageResult<JobItem>> {
    const page = normalizePage<any>(await http.get('/enterprises/me/jobs', { params }))
    return { ...page, records: page.records.map(normalizeJob) }
  },

  async detail(jobId: number | string) {
    return normalizeJob(await http.get<any>(`/jobs/${jobId}`))
  },

  async recommendations(params?: Record<string, unknown>) {
    const page = normalizePage<any>(await http.get('/recommendations/jobs', { params }))
    return { ...page, records: page.records.map(normalizeJob) }
  },

  async recommendJobs(payload: Record<string, unknown>) {
    return normalizeRecommendJobsResult(await http.post('/recommend/jobs', payload))
  },

  async startRecommendJobsTask(payload: Record<string, unknown>) {
    return normalizeRecommendJobsTask(await http.post('/recommend/jobs/tasks', payload))
  },

  async getRecommendJobsTask(taskId: number | string) {
    return normalizeRecommendJobsTask(await http.get(`/recommend/jobs/tasks/${taskId}`))
  },

  async inferenceTasksStatus(taskIds: Array<number | string>) {
    return http.post<InferenceTasksStatus>('/recommend/inference/tasks/status', { taskIds })
  },

  async matchDetail(resumeId: number | string, jobId: number | string) {
    return normalizeJob(await http.get<any>('/recommend/match-detail', { params: { resumeId, jobId } }))
  },

  async create(payload: Record<string, unknown>) {
    return normalizeJob(await http.post<any>('/jobs', payload))
  },

  async update(jobId: number | string, payload: Record<string, unknown>) {
    await http.put(`/jobs/${jobId}`, payload)
    return jobApi.detail(jobId)
  },

  async updateStatus(jobId: number | string, status: string) {
    return http.patch(`/jobs/${jobId}/status`, { status })
  },

  async remove(jobId: number | string) {
    return http.delete<boolean>(`/jobs/${jobId}`)
  },

  async getJobGraph(jobId: number | string): Promise<ResumeGraph> {
    return normalizeGraph(await http.get<ResumeGraph>(`/graph/job/${jobId}`))
  },

  async syncJobGraph(jobId: number | string): Promise<ResumeGraph> {
    return normalizeGraph(await http.post<ResumeGraph>(`/graph/job/${jobId}/sync`))
  },

  async uploadJd(file: File) {
    const form = new FormData()
    form.append('file', file)
    form.append('documentType', 'JOB')
    form.append('title', file.name)
    return http.post<JobDocument>('/documents', form, { headers: { 'Content-Type': 'multipart/form-data' } })
  },

  async parseJdDocument(documentId: number | string) {
    return http.post<JobDocument>(`/documents/${documentId}/parse`)
  },

  async getJdDocumentStatus(documentId: number | string) {
    return http.get<JobDocument>(`/documents/${documentId}/status`)
  },

  async parseJdText(text: string, signal?: AbortSignal) {
    return http.post<ParsedJdText>('/jobs/parse-jd-text', { text }, { timeout: AI_REQUEST_TIMEOUT_MS, signal })
  },

  async getV2Requirements(jobId: number | string) {
    return http.get<JobRequirementsV2Response>(`/jobs/${jobId}/requirements`)
  },

  async saveV2Requirements(jobId: number | string, requirements: JobRequirementV2[]) {
    return http.put<JobRequirementsV2Response>(`/jobs/${jobId}/requirements`, { jobRequirements: requirements })
  },

  async getV2Weights(jobId: number | string) {
    return http.get<JobDimensionWeightsV2>(`/jobs/${jobId}/weights`)
  },

  async saveV2Weights(jobId: number | string, weights: JobDimensionWeightsV2) {
    return http.put<JobDimensionWeightsV2>(`/jobs/${jobId}/weights`, { weights })
  },

  async confirmV2Configuration(jobId: number | string) {
    return http.post<Record<string, unknown>>(`/jobs/${jobId}/requirements/confirm`)
  }
}

function normalizeGraphNode(node: ResumeGraph['nodes'][number]): ResumeGraph['nodes'][number] {
  const category = normalizeCategory(node.category)
  const properties = node.properties || {}
  const readableName = category === 'EVIDENCE'
    ? firstText(properties.displayName, properties.title, graphEvidenceTypeLabel(properties.evidenceType))
    : category === 'REQUIREMENT'
      ? firstText(properties.displayName, properties.requirementText, properties.title)
      : ''
  return {
    ...node,
    name: readableName || node.name,
    category,
    label: node.label || categoryLabel(category)
  }
}

function graphEvidenceTypeLabel(value: unknown) {
  const labels: Record<string, string> = {
    IDENTITY: '基本信息证据',
    EDUCATION: '教育证据',
    WORK: '工作证据',
    PROJECT: '项目证据',
    SKILL_CLAIM: '技能证据',
    CERTIFICATE: '证书证据',
    AWARD: '奖项证据',
    ASSESSMENT: '测评证据'
  }
  return labels[String(value || '').toUpperCase()] || '简历证据'
}

function firstText(...values: unknown[]) {
  for (const value of values) {
    const text = String(value || '').trim()
    if (text) return text
  }
  return ''
}

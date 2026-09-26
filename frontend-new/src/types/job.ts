import type { ResumeGraph } from './resume'

export interface MatchEvidence {
  type?: string
  field?: string
  snippet?: string
  weight?: number
  properties?: Record<string, unknown>
}

export interface MatchGap {
  skillName?: string
  name?: string
  importance?: string
  relationType?: string
  reason?: string
  suggestion?: string
}

export interface MatchSkillDetail extends MatchGap {
  matchedSkillName?: string
  canonicalSkillName?: string
  matchType?: string
  personLevel?: number
  requiredLevel?: number
  score?: number
  weight?: number
  gap?: number
  status?: string
  evidence?: string
}

export type MatchReasoningStatus = 'SOURCE' | 'MATCHED' | 'RELATED' | 'MISSING' | string

export interface MatchReasoningNode {
  id: string
  stage: string
  type: string
  title: string
  subtitle?: string
  status: MatchReasoningStatus
  description?: string
  evidence?: string
  evidences?: MatchRequirementEvidenceV2[]
  evidenceLabel?: string
  highlightTerm?: string
  contribution?: number
  formula?: string
  properties?: Record<string, unknown>
}

export type MatchEligibilityStatus = 'PASS' | 'REVIEW' | 'FAIL' | 'LEGACY' | string

export interface MatchDimensionScoreV2 {
  category: string
  score: number
  weight: number
  contribution: number
}

export type MatchEvidenceFieldV2 =
  | 'SOURCE_TEXT'
  | 'STRUCTURED_SKILLS'
  | 'EVIDENCE_TITLE'
  | 'STRUCTURED_CONTEXT'
  | 'AI_INFERENCE'
  | 'GRAPH_RELATION'
  | string

export interface MatchRequirementEvidenceV2 {
  evidenceId?: number | string
  evidenceType?: string
  title?: string
  description?: string
  sourceText?: string
  sourcePage?: number
  sourceStatus?: string
  relationType?: string
  relationCoefficient?: number
  score?: number
  confidence?: number
  matchedSkill?: string
  matchField?: MatchEvidenceFieldV2
  matchFieldLabel?: string
  structuredPath?: string
  structuredSkills?: string[]
  explanation?: string
}

export interface MatchRequirementResultV2 {
  requirementId?: number | string
  requirementText?: string
  category?: string
  importance?: string
  fitScore?: number
  fitStatus?: string
  localWeight?: number
  dimensionWeight?: number
  effectiveWeight?: number
  contribution?: number
  threshold?: number
  canonicalTarget?: string
  confidence?: number
  formula?: string
  explanation?: string
  gapDescription?: string
  evidences?: MatchRequirementEvidenceV2[]
}

export interface MatchReasoningPath {
  id: string
  group?: 'skill' | 'condition' | 'graph' | string
  label: string
  status: MatchReasoningStatus
  matchType?: string
  contribution?: number
  potentialContribution?: number
  lostContribution?: number
  formula?: string
  nodes: MatchReasoningNode[]
}

export interface MatchReasoningDimension {
  key: string
  label: string
  score: number
  weight: number
  rawContribution?: number
  contribution: number
  maxContribution?: number
  status: MatchReasoningStatus
  formula?: string
}

export interface MatchReasoningSummary {
  finalScore: number
  ruleScore: number
  graphScore: number
  ruleContribution?: number
  graphContribution?: number
  matchedCount?: number
  relatedCount?: number
  missingCount?: number
  pathCount?: number
  evidenceCount?: number
  skillPathCount?: number
  conditionPathCount?: number
  graphPathCount?: number
  graphEnabled?: boolean
  formula?: string
}

export interface MatchReasoningChain {
  traceId?: string
  modelVersion?: string
  candidateName?: string
  jobName?: string
  stages: Array<{ key: string; label: string }>
  summary: MatchReasoningSummary
  dimensions: MatchReasoningDimension[]
  paths: MatchReasoningPath[]
}

export interface JobItem {
  id: number | string
  jobId?: number | string
  enterpriseId?: number | string
  documentId?: number | string
  title: string
  jobName?: string
  company?: string
  enterpriseName?: string
  enterprise?: {
    enterpriseId?: number | string
    enterpriseName?: string
    creditCode?: string
    industry?: string
    city?: string
    address?: string
    contactName?: string
    contactPhone?: string
    description?: string
    updatedAt?: string
  }
  city?: string
  department?: string
  salary?: string
  salaryMin?: number
  salaryMax?: number
  educationRequirement?: string
  workYearsRequirement?: number
  jobDescription?: string
  requirements?: string
  skills?: Array<string | JobSkill>
  resumeId?: number | string
  finalScore?: number
  baseScore?: number
  bonus?: number
  match?: number
  score?: number
  ruleScore?: number
  graphScore?: number
  graphMatch?: Record<string, unknown>
  pathEvidences?: MatchEvidence[]
  graphPathEvidences?: MatchEvidence[]
  graphReasoningAvailable?: boolean
  gapAnalysis?: MatchGap[]
  recommendationReasons?: string[]
  scoreFactors?: Record<string, unknown>
  dimensionScores?: Record<string, unknown> | MatchDimensionScoreV2[]
  scoreBreakdown?: Record<string, unknown>
  matchPathGraph?: ResumeGraph
  reasoningChain?: MatchReasoningChain
  matchedSkills?: string[]
  missingSkills?: string[]
  matchedSkillDetails?: MatchSkillDetail[]
  missingSkillDetails?: MatchGap[]
  weaknesses?: string[]
  projectEvidence?: string[]
  matchRate?: number
  matchScore?: number
  matchLevel?: string
  matchLevelText?: string
  runId?: string
  matchRunId?: string
  engineVersion?: string
  weightVersion?: number
  algorithmVersion?: string
  graphVersion?: string
  eligibilityStatus?: MatchEligibilityStatus
  recommendationTier?: 'HARD_FAIL' | 'HARD_REVIEW' | 'CORE_GAP' | 'ELIGIBLE' | string
  coreGapCount?: number
  audienceStatus?: 'PASS' | 'REVIEW' | 'FAIL' | string
  requiresReview?: boolean
  diagnosticOnly?: boolean
  confidenceScore?: number
  completenessScore?: number
  requirementResults?: MatchRequirementResultV2[]
  missingRequirements?: MatchRequirementResultV2[]
  reviewItems?: MatchRequirementResultV2[]
  v2Ready?: boolean
  v2Readiness?: Record<string, unknown>
  tags?: string[]
  gaps?: string[]
  suggestions?: string[]
  reason?: string
  status?: string
  parseStatus?: string
  versionNo?: number
  isActive?: boolean
  requiredSkillCount?: number
  bonusSkillCount?: number
  jobType?: string
  direction?: string
  createdAt?: string
  updatedAt?: string
  applicationId?: number | string
  applicationStatus?: string
  applicationStatusText?: string
  applied?: boolean
  isMock?: boolean
  jobRequirements?: JobRequirementV2[]
  dimensionWeights?: JobDimensionWeightsV2
}

export type JobSkillImportance = 'CORE' | 'IMPORTANT' | 'BONUS'

export interface JobSkill {
  skillName?: string
  name?: string
  title?: string
  skillType?: string
  level?: number
  weight?: number
  requiredLevel?: number
  importance?: JobSkillImportance
  evidence?: string
}

export type JobRequirementCategory = 'SKILL' | 'PRACTICE' | 'EXPERIENCE' | 'EDUCATION' | 'CITY' | 'QUALIFICATION'
export type JobRequirementImportanceV2 = 'HARD' | 'CORE' | 'NORMAL' | 'BONUS'

export interface JobRequirementV2 {
  requirementId?: number | string
  requirementText: string
  category: JobRequirementCategory
  importance: JobRequirementImportanceV2
  localWeight: number
  threshold: number
  canonicalTarget?: string
  allowRelatedSkill: boolean
  allowAiInference: boolean
  enterpriseConfirmed?: boolean
  sourceText?: string
  sourceStatus?: string
  confidence?: number
  requiredEvidenceType?: string
}

export interface JobDimensionWeightsV2 {
  jobId?: number | string
  versionNo?: number
  skillWeight: number
  projectWeight: number
  experienceWeight: number
  educationWeight: number
  cityWeight: number
  qualificationWeight: number
  bonusCap: number
  formulaProfile?: string
  candidateAudience?: 'UNRESTRICTED' | 'GRADUATE' | 'EXPERIENCED'
  audienceImportance?: 'HARD' | 'CORE'
  minFormalWorkMonths?: number | null
  maxFormalWorkMonths?: number | null
  graduationYearFrom?: number | null
  graduationYearTo?: number | null
  formulaProfiles?: JobFormulaProfileOptionV2[]
  configurationWarnings?: string[]
  totalWeight?: number
  status?: string
  confirmedBy?: number | string
  confirmedAt?: string
}

export interface JobFormulaProfileOptionV2 {
  code: string
  name: string
  description?: string
  recommendedDimensionWeights: Record<JobRequirementCategory, number>
}

export interface ApplicationItem {
  applicationId: number | string
  jobId?: number | string
  resumeId?: number | string
  enterpriseId?: number | string
  jobName?: string
  enterpriseName?: string
  enterpriseIndustry?: string
  enterpriseCity?: string
  enterpriseAddress?: string
  enterpriseContact?: string
  enterprisePhone?: string
  enterpriseDescription?: string
  candidateName?: string
  candidatePhone?: string
  candidateEmail?: string
  currentCity?: string
  educationLevel?: string
  major?: string
  workYears?: number
  skillsJson?: string
  experiencesJson?: string
  source?: string
  sourceLabel?: string
  statusLabel?: string
  status: string
  statusText?: string
  matchScore?: number
  matchRunId?: string
  engineVersion?: string
  weightVersion?: number
  eligibilityStatus?: string
  createdAt?: string
  expectedPosition?: string
  expectedCity?: string
  city?: string
  jobCity?: string
  jobStatus?: string
  jobDescription?: string
  requirements?: string
  remark?: string
  isMock?: boolean
}

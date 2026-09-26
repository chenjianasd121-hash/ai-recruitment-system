export interface ResumeSkill {
  skillName?: string
  name?: string
  skillType?: string
  level?: number
  weight?: number
  requiredLevel?: number
  evidence?: string
  sourceStatus?: string
}

export interface ResumeExperience {
  experienceType?: 'WORK' | 'PROJECT' | 'EDUCATION' | 'CERTIFICATE' | 'AWARD' | 'LANGUAGE' | 'PORTFOLIO' | 'SUMMARY' | 'PREFERENCE' | string
  type?: string
  companyName?: string
  company?: string
  position?: string
  title?: string
  experienceNature?: string
  schoolName?: string
  educationLevel?: string
  degree?: string
  major?: string
  projectName?: string
  role?: string
  technologies?: string[]
  technologyStack?: string[]
  certificateName?: string
  awardName?: string
  issuer?: string
  issueDate?: string
  awardDate?: string
  languageName?: string
  proficiency?: string
  linkName?: string
  url?: string
  summary?: string
  currentStatus?: string
  employmentType?: string
  expectedSalary?: string
  startDate?: string
  endDate?: string
  time?: string
  description?: string
  points?: string[]
}

export interface ResumeProfile {
  id?: number | string
  resumeId?: number | string
  documentId?: number | string
  name?: string
  gender?: string
  age?: number
  phone?: string
  email?: string
  targetRole?: string
  targetCity?: string
  title?: string
  versionNo?: number
  isDefault?: boolean
  parsedName?: string
  ownerUserId?: number | string
  resumeOwnerType?: 'SELF' | 'SAMPLE' | string
  ownerType?: string
  sourceType?: string
  includeInProfile?: boolean
  deleted?: boolean
  expectedPosition?: string
  expectedCity?: string
  currentCity?: string
  educationLevel?: string
  major?: string
  workYears?: number
  workMonths?: number
  skills?: Array<string | ResumeSkill>
  experiences?: ResumeExperience[]
  updatedAt?: string
  parseStatus?: string
  isMock?: boolean
  createdAt?: string
}

export interface ResumeGraphNode {
  id: string
  name: string
  category?: string
  label?: string
  value?: number
  symbolSize?: number
  importance?: 'primary' | 'secondary' | 'normal' | string
  weight?: number
  draggable?: boolean
  properties?: Record<string, unknown>
}

export interface ResumeGraphEdge {
  source: string
  target: string
  type?: string
  relation?: string
  name?: string
  label?: string
  value?: number
  properties?: Record<string, unknown>
}

export interface ResumeGraphCategory {
  name: string
  label?: string
}

export interface ResumeGraphCompetency {
  id?: string
  name?: string
  score?: number
  evidenceCount?: number
  projectCount?: number
  resumeCount?: number
  skillType?: string
  evidence?: string
  source?: string
}

export interface ResumeGraphSummary {
  nodeCount?: number
  linkCount?: number
  skillCount?: number
  competencyCount?: number
  graphCompleteness?: number
  compositeScore?: number
  projectCount?: number
  cityCount?: number
  abilityCount?: number
  jobCount?: number
  resumeCount?: number
  coreSkills?: string[]
  score?: number
  level?: string
  averageScore?: number | null
  strongestSkill?: string
  documentedSkillCount?: number
  evidenceCount?: number
  projectSkillLinkCount?: number
  source?: string
}

export interface ResumeGraph {
  resumeId?: number | string
  synced?: boolean
  graphType?: string
  ownerType?: string
  ownerId?: number | string
  rootId?: string
  rootName?: string
  nodes: ResumeGraphNode[]
  links: ResumeGraphEdge[]
  categories?: ResumeGraphCategory[]
  competencies?: ResumeGraphCompetency[]
  summary?: ResumeGraphSummary
  includeAbility?: boolean
  updatedAt?: string
}

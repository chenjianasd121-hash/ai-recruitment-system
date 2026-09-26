import { http } from './http'
import type { PageResult } from '@/types/common'
import type { ResumeGraph, ResumeProfile } from '@/types/resume'

export interface ResumeDocument {
  documentId: number | string
  resumeId?: number | string
  generatedResumeId?: number | string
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
}

interface GraphQueryOptions {
  includeAbility?: boolean
}

function normalizeResume(input: ResumeProfile & { id?: number | string }): ResumeProfile {
  const ownerType = String(input.resumeOwnerType || input.ownerType || input.sourceType || 'SELF').toUpperCase()
  return {
    ...input,
    resumeId: input.resumeId ?? input.id,
    resumeOwnerType: ownerType,
    ownerType,
    sourceType: ownerType,
    includeInProfile: input.includeInProfile !== false,
    deleted: input.deleted === true
  }
}

function normalizeGraph(graph: ResumeGraph): ResumeGraph {
  return {
    ...graph,
    graphType: normalizeCategory(graph.graphType),
    nodes: (graph.nodes || []).map(normalizeGraphNode),
    links: (graph.links || []).map((link) => {
      const type = link.type || rawRelationType(link.name)
      const label = link.label || relationLabel(type || link.name)
      return {
        ...link,
        type,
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

function normalizeCategory(category?: string) {
  const normalized = String(category || '').toUpperCase()
  const aliases: Record<string, string> = {
    PERSON: 'PERSON',
    RESUME: 'RESUME',
    SKILL: 'SKILL',
    ABILITY: 'ABILITY',
    PROJECT: 'PROJECT',
    CITY: 'CITY',
    JOB: 'JOB',
    EVIDENCE: 'EVIDENCE',
    REQUIREMENT: 'REQUIREMENT'
  }
  return aliases[normalized] || normalized || 'SKILL'
}

function categoryLabel(category?: string) {
  const labels: Record<string, string> = {
    PERSON: '人才',
    RESUME: '简历',
    SKILL: '技能',
    ABILITY: '能力方向',
    PROJECT: '项目',
    CITY: '城市',
    JOB: '岗位',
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
    HAS_RESUME: '拥有简历',
    HAS_SKILL: '掌握技能',
    HAS_PROJECT: '项目经历',
    USED_SKILL: '使用技术',
    BELONGS_TO: '能力方向',
    MATCHES: '岗位匹配',
    EXPECT_CITY: '意向城市',
    CURRENT_CITY: '当前城市',
    HAS_EVIDENCE: '包含证据',
    USES_SKILL: '证明技能',
    HAS_REQUIREMENT: '包含要求',
    SUPPORTS: '支持要求'
  }
  return labels[String(value || '')] || value || '关联'
}

export const resumeApi = {
  async getMyResume() {
    return normalizeResume(await http.get<ResumeProfile & { id?: number | string }>('/resumes/default'))
  },

  async getMyResumes() {
    const resumes = await http.get<Array<ResumeProfile & { id?: number | string }>>('/resumes/my')
    return resumes.map(normalizeResume)
  },

  async getRecommendableResumes() {
    const resumes = await http.get<Array<ResumeProfile & { id?: number | string }>>('/resumes/recommendable')
    return resumes.map(normalizeResume)
  },

  async getResume(resumeId: number | string) {
    return normalizeResume(await http.get<ResumeProfile & { id?: number | string }>(`/resumes/${resumeId}`))
  },

  async setDefaultResume(resumeId: number | string) {
    return http.post<boolean>(`/resumes/${resumeId}/default`)
  },

  async updateResumeOwnerType(resumeId: number | string, resumeOwnerType: 'SELF' | 'SAMPLE') {
    return normalizeResume(await http.patch<ResumeProfile & { id?: number | string }>(`/resumes/${resumeId}/owner-type`, { resumeOwnerType }))
  },

  async deleteResume(resumeId: number | string) {
    return http.delete<boolean>(`/resumes/${resumeId}`)
  },

  async updateMyResume(payload: Record<string, unknown>) {
    return http.put('/users/me/resume', payload)
  },

  async updateResume(resumeId: number | string, payload: Record<string, unknown>) {
    return http.put(`/resumes/${resumeId}`, payload)
  },

  async uploadResume(file: File) {
    const form = new FormData()
    form.append('file', file)
    form.append('documentType', 'RESUME')
    form.append('title', file.name)
    return http.post<ResumeDocument>('/documents', form, { headers: { 'Content-Type': 'multipart/form-data' } })
  },

  async parseDocument(documentId: number | string) {
    return http.post<ResumeDocument>(`/documents/${documentId}/parse`)
  },

  async cancelParseDocument(documentId: number | string) {
    return http.post<ResumeDocument>(`/documents/${documentId}/parse/cancel`)
  },

  async getDocumentStatus(documentId: number | string) {
    return http.get<ResumeDocument>(`/documents/${documentId}/status`)
  },

  async getMyDocuments(params: { pageNum?: number; pageSize?: number } = {}) {
    return http.get<PageResult<ResumeDocument>>('/users/me/documents', { params })
  },

  async getResumeGraph(resumeId?: number | string, options: GraphQueryOptions = {}) {
    const resolvedResumeId = resumeId || (await this.getMyResume()).resumeId
    if (!resolvedResumeId) throw new Error('请求失败')
    const graph = await http.get<ResumeGraph>(`/graph/resume/${resolvedResumeId}`, { params: { includeAbility: Boolean(options.includeAbility) } })
    return normalizeGraph({
      ...graph,
      nodes: graph.nodes || [],
      links: graph.links || []
    })
  },

  async syncResumeGraph(resumeId?: number | string, options: GraphQueryOptions = {}) {
    const resolvedResumeId = resumeId || (await this.getMyResume()).resumeId
    if (!resolvedResumeId) throw new Error('请求失败')
    const graph = await http.post<ResumeGraph>(`/graph/resume/${resolvedResumeId}/sync`, undefined, { params: { includeAbility: Boolean(options.includeAbility) } })
    return normalizeGraph({
      ...graph,
      nodes: graph.nodes || [],
      links: graph.links || []
    })
  },

  async getCurrentPersonGraph(options: GraphQueryOptions = {}) {
    const graph = await http.get<ResumeGraph>('/graph/person/current', { params: { includeAbility: Boolean(options.includeAbility) } })
    return normalizeGraph({
      ...graph,
      nodes: graph.nodes || [],
      links: graph.links || []
    })
  }
}

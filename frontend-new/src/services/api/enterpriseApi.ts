import { http } from './http'
import { AI_REQUEST_TIMEOUT_MS } from '@/config/timeouts'
import { normalizePage } from '@/services/adapters/pagination.adapter'
import { normalizeJob } from './jobApi'
import type { ResumeGraph } from '@/types/resume'

export interface RecommendCandidatesResult {
  jobId?: number | string
  jobName?: string
  generatedAt?: string
  inferenceStatus?: string
  pendingInferenceCount?: number
  inferenceTaskIds?: Array<number | string>
  items: any[]
}

export interface RecommendCandidatesTask {
  taskId: string
  status: 'RUNNING' | 'COMPLETED' | 'FAILED' | string
  stage?: string
  message?: string
  progress?: number
  cacheHit?: boolean
  cachedAt?: string
  error?: string
  result?: RecommendCandidatesResult
}

function normalizeRecommendCandidatesResult(input: any): RecommendCandidatesResult {
  return {
    ...input,
    items: Array.isArray(input?.items) ? input.items : []
  }
}

function normalizeRecommendCandidatesTask(input: any): RecommendCandidatesTask {
  return {
    taskId: String(input?.taskId || ''),
    status: String(input?.status || 'RUNNING'),
    stage: input?.stage,
    message: input?.message,
    progress: Number.isFinite(Number(input?.progress)) ? Math.max(0, Math.min(100, Math.round(Number(input.progress)))) : 0,
    cacheHit: Boolean(input?.cacheHit),
    cachedAt: input?.cachedAt,
    error: input?.error,
    result: input?.result ? normalizeRecommendCandidatesResult(input.result) : undefined
  }
}

export const enterpriseApi = {
  async getProfile() {
    return http.get('/enterprises/me')
  },

  async updateProfile(payload: Record<string, unknown>) {
    return http.put('/enterprises/me', payload)
  },

  async polishBrandStory(payload: Record<string, unknown>, signal?: AbortSignal) {
    return http.post('/enterprises/me/brand-story-polish', payload, { timeout: AI_REQUEST_TIMEOUT_MS, signal })
  },

  async jobs(params?: Record<string, unknown>) {
    return normalizePage(await http.get('/enterprises/me/jobs', { params }))
  },

  async recommendableJobs() {
    return http.get<any[]>('/company/jobs/recommendable')
  },

  async companyGraph(): Promise<ResumeGraph> {
    const graph = await http.get<ResumeGraph>('/graph/company/current')
    return {
      ...graph,
      nodes: graph.nodes || [],
      links: graph.links || []
    }
  },

  async recommendCandidates(payload: Record<string, unknown>) {
    return normalizeRecommendCandidatesResult(await http.post('/recommend/candidates', payload))
  },

  async startRecommendCandidatesTask(payload: Record<string, unknown>) {
    return normalizeRecommendCandidatesTask(await http.post('/recommend/candidates/tasks', payload))
  },

  async getRecommendCandidatesTask(taskId: number | string) {
    return normalizeRecommendCandidatesTask(await http.get(`/recommend/candidates/tasks/${taskId}`))
  },

  async inferenceTasksStatus(taskIds: Array<number | string>) {
    return http.post<{
      taskIds: Array<number | string>
      total: number
      active: number
      completed: number
      failed: number
      superseded: number
      settled: boolean
      hasTerminalUpdate: boolean
      updatedAt?: string
      counts: Record<string, number>
    }>('/recommend/inference/tasks/status', { taskIds })
  },

  async matchDetail(resumeId: number | string, jobId: number | string) {
    return normalizeJob(await http.get<any>('/recommend/match-detail', { params: { resumeId, jobId } }))
  },

  async candidateRecommendations(jobId: number | string, params?: Record<string, unknown>) {
    return normalizePage(await http.get(`/jobs/${jobId}/candidate-recommendations`, { params }))
  }
}

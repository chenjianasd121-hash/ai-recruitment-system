import { http } from './http'

export interface CandidateInsight {
  summary?: string
  highlights?: string[]
  risks?: string[]
  questions?: string[]
  suggestion?: string
  model?: string
  source?: string
  generatedAt?: string
  candidateId?: number | string
  applicationId?: number | string
  jobId?: number | string
}

export const candidateInsightApi = {
  async generate(candidateId: number | string, payload: Record<string, unknown>) {
    return http.post<CandidateInsight>(`/candidates/${candidateId}/insights`, payload)
  }
}

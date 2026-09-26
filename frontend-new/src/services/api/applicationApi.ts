import { http } from './http'
import { normalizePage } from '@/services/adapters/pagination.adapter'
import type { ApplicationItem } from '@/types/application'
import type { PageResult } from '@/types/common'

export interface ApplicationQuery {
  pageNum?: number
  pageSize?: number
}

export interface ApplicationSummary {
  total: number
  viewed: number
  interviews: number
  rejected: number
  statusCounts?: Record<string, number>
}

export interface InterviewInvitePayload {
  interviewTime?: string
  method?: string
  address?: string
  meetingLink?: string
  contactName?: string
  note?: string
}

export interface ApplicationMutationResult extends Partial<ApplicationItem> {
  applicationId: number | string
  status: string
  statusText?: string
  duplicated?: boolean
  updated?: boolean
}

export const applicationApi = {
  async apply(jobId: number | string, remark?: string): Promise<ApplicationMutationResult> {
    return http.post<ApplicationMutationResult>('/applications', { jobId, remark })
  },

  async myApplications(params?: ApplicationQuery): Promise<PageResult<ApplicationItem>> {
    return normalizePage<ApplicationItem>(await http.get('/users/me/applications', { params }))
  },

  async myApplicationSummary(): Promise<ApplicationSummary> {
    return http.get('/users/me/applications/summary')
  },

  async companyApplications(params?: ApplicationQuery): Promise<PageResult<ApplicationItem>> {
    return normalizePage<ApplicationItem>(await http.get('/enterprises/me/applications', { params }))
  },

  async updateStatus(applicationId: number | string, status: string) {
    return http.patch(`/applications/${applicationId}/status`, { status })
  },

  async withdraw(applicationId: number | string): Promise<ApplicationItem> {
    return http.patch(`/users/me/applications/${applicationId}/withdraw`)
  },

  async invite(resumeId: number | string, jobId: number | string) {
    return http.post('/applications/invite', undefined, { params: { resumeId, jobId } })
  },

  async createInterview(applicationId: number | string, payload: InterviewInvitePayload) {
    return http.post(`/applications/${applicationId}/interviews`, payload)
  }
}

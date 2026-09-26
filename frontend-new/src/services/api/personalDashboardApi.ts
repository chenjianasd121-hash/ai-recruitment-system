import { http } from './http'
import type { ApplicationItem } from '@/types/application'
import type { JobItem } from '@/types/job'

export interface DashboardStat {
  key: 'resumeStatus' | 'recommendedJobs' | 'applications' | 'highMatches' | string
  title: string
  value: string | number
  note?: string
  tone?: 'success' | 'warning' | 'danger' | 'neutral' | string
}

export interface DashboardCompetency {
  name: string
  evidence?: string
  evidenceCount?: number
  sourceStatus?: string
  source?: string
}

export interface PersonalDashboardData {
  isMock?: boolean
  generatedAt?: string
  profile?: Record<string, unknown>
  resume?: {
    status?: string
    statusText?: string
    resumeId?: number | string
    documentId?: number | string
    updatedAt?: string
    competencyCount?: number
  }
  stats: DashboardStat[]
  competencies: DashboardCompetency[]
  recommendations: {
    total: number
    highMatchCount: number
    topJobs: JobItem[]
  }
  applications: {
    total: number
    recent30d: number
    recent: ApplicationItem[]
  }
}

export const personalDashboardApi = {
  async getDashboard() {
    return http.get<PersonalDashboardData>('/users/me/dashboard')
  }
}

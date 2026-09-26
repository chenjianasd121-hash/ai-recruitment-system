import { http } from './http'

export interface EnterpriseDashboardStat {
  key: string
  label: string
  value: string | number
  change: string
  compare: string
  tone: 'primary' | 'success' | 'warning' | string
}

export interface EnterpriseDashboardTrendPoint {
  date: string
  count: number
}

export interface EnterpriseDashboardHotJob {
  jobId?: number | string
  name: string
  count: number
  percent: number
}

export interface EnterpriseDashboardCandidate {
  applicationId: number | string
  resumeId?: number | string
  jobId?: number | string
  name: string
  role: string
  match: number
  status?: string
  statusText?: string
  deliveredAt: string
  tags: string[]
}

export interface EnterpriseDashboardData {
  isMock?: boolean
  generatedAt?: string
  welcomeText?: string
  profile?: Record<string, unknown>
  stats: EnterpriseDashboardStat[]
  activityTrend: EnterpriseDashboardTrendPoint[]
  hotJobs: EnterpriseDashboardHotJob[]
  candidates: EnterpriseDashboardCandidate[]
  summary?: Record<string, unknown>
}

export interface EnterpriseDashboardReportMetric {
  label: string
  value: string
  note: string
}

export interface EnterpriseDashboardReport {
  title: string
  period: string
  generatedAt: string
  source: string
  enterpriseName: string
  overview: string
  metrics: EnterpriseDashboardReportMetric[]
  insights: string[]
  risks: string[]
  actions: string[]
  trend: EnterpriseDashboardTrendPoint[]
  hotJobs: EnterpriseDashboardHotJob[]
  candidates: EnterpriseDashboardCandidate[]
}

export const enterpriseDashboardApi = {
  async getDashboard() {
    return http.get<EnterpriseDashboardData>('/enterprises/me/dashboard')
  },

  async getReport() {
    return http.get<EnterpriseDashboardReport>('/enterprises/me/dashboard/report')
  }
}

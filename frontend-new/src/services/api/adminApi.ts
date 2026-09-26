import { http } from './http'
import { normalizePage } from '@/services/adapters/pagination.adapter'

export const adminApi = {
  async overview() {
    return http.get('/admin/dashboard/overview')
  },

  async overviewSupplements() {
    return http.get('/admin/dashboard/trends')
  },

  async operationReport() {
    return http.post('/admin/dashboard/reports/operation')
  },

  async graphReport() {
    return http.post('/admin/dashboard/reports/graph')
  },

  async parseTasks(params?: Record<string, unknown>) {
    return adminApi.aiTasks(params)
  },

  async aiTasks(params?: Record<string, unknown>) {
    return normalizePage(await http.get('/admin/ai-tasks', { params }))
  },

  async parseTaskSupplements() {
    return adminApi.aiTaskSummary()
  },

  async aiTaskSummary() {
    return http.get('/admin/ai-tasks/summary')
  },

  async aiTaskDetail(taskId: string | number) {
    return http.get(`/admin/ai-tasks/${taskId}`)
  },

  async retryAiTask(taskId: string | number) {
    return http.post(`/admin/ai-tasks/${taskId}/retry`)
  },

  async users(params?: Record<string, unknown>) {
    return normalizePage(await http.get('/admin/users', { params }))
  },

  async createUser(payload: Record<string, unknown>) {
    return http.post('/admin/users', payload)
  },

  async updateUser(userId: string | number, payload: Record<string, unknown>) {
    return http.patch(`/admin/users/${userId}`, payload)
  },

  async deleteUser(userId: string | number) {
    return http.delete(`/admin/users/${userId}`)
  },

  async updateUserStatus(userId: string | number, status: string) {
    return http.patch(`/admin/users/${userId}/status`, { status })
  },

  async userSupplements() {
    return http.get('/admin/users/summary')
  },

  async enterprises(params?: Record<string, unknown>) {
    return normalizePage(await http.get('/admin/enterprises', { params }))
  },

  async auditEnterprise(enterpriseId: string | number, payload: Record<string, unknown>) {
    return http.patch(`/admin/enterprises/${enterpriseId}/audit`, payload)
  },

  async enterpriseAudits(params?: Record<string, unknown>) {
    return normalizePage(await http.get('/admin/enterprise-audits', { params }))
  },

  async enterpriseAuditSupplements() {
    return http.get('/admin/enterprise-audits/summary')
  },

  async resumes(params?: Record<string, unknown>) {
    return normalizePage(await http.get('/admin/resumes', { params }))
  },

  async resumeSummary() {
    return http.get('/admin/resumes/summary')
  },

  async resumeDetail(resumeId: string | number) {
    return http.get(`/admin/resumes/${resumeId}`)
  },

  async updateResume(resumeId: string | number, payload: Record<string, unknown>) {
    return http.patch(`/admin/resumes/${resumeId}`, payload)
  },

  async deleteResume(resumeId: string | number) {
    return http.delete(`/admin/resumes/${resumeId}`)
  },

  async resumeSupplements() {
    return adminApi.resumeSummary()
  },

  async jobs(params?: Record<string, unknown>) {
    return normalizePage(await http.get('/admin/jobs', { params }))
  },

  async jobSummary() {
    return http.get('/admin/jobs/summary')
  },

  async jobDetail(jobId: string | number) {
    try {
      return await http.get(`/admin/jobs/${jobId}`)
    } catch {
      return http.get(`/jobs/${jobId}`)
    }
  },

  async updateJob(jobId: string | number, payload: Record<string, unknown>) {
    try {
      return await http.patch(`/admin/jobs/${jobId}`, payload)
    } catch {
      try {
        return await http.put(`/jobs/${jobId}`, payload)
      } catch {
        throw new Error('当前后端暂未开放管理员职位编辑接口')
      }
    }
  },

  async updateJobStatus(jobId: string | number, status: string) {
    try {
      return await http.patch(`/admin/jobs/${jobId}/status`, { status })
    } catch {
      throw new Error('请求失败')
    }
  },

  async jobSupplements() {
    return adminApi.jobSummary()
  },

  async traceOverview() {
    return http.get('/admin/match-traces/overview')
  },

  async traceTuningSuggestions() {
    return http.post('/admin/match-traces/tuning-suggestions')
  },

  async v2AlgorithmConfig() {
    return http.get('/admin/match-traces/v2-algorithm')
  },

  async updateV2AlgorithmConfig(payload: Record<string, unknown>) {
    return http.put('/admin/match-traces/v2-algorithm', payload)
  },

  async resetV2AlgorithmConfig() {
    return http.post('/admin/match-traces/v2-algorithm/reset')
  },

  async traceCases() {
    const overview = await adminApi.traceOverview() as Record<string, unknown>
    return normalizePage((overview.successCases || []) as unknown[])
  },

  async securitySummary() {
    return http.get('/admin/security-logs/summary')
  },

  async securityLogs(params?: Record<string, unknown>) {
    return normalizePage(await http.get('/admin/security-logs', { params }))
  },

  async monitoringOverview() {
    return http.get('/admin/monitoring/overview')
  },

  async monitoringServices() {
    return normalizePage(await http.get('/admin/monitoring/services'))
  },

  async modelConfigs() {
    return http.get('/admin/model-config')
  },

  async modelRoutingRules() {
    return normalizePage(await http.get('/admin/models/routing-rules'))
  }
}

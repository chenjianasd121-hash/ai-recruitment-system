export type BadgeVariant = 'success' | 'warning' | 'error' | 'info' | 'neutral'

export interface StatusView {
  label: string
  variant: BadgeVariant
}

const applicationStatusMap: Record<string, StatusView> = {
  SUBMITTED: { label: '已投递', variant: 'info' },
  VIEWED: { label: '已查看', variant: 'neutral' },
  INTERESTED: { label: '筛选中', variant: 'warning' },
  INTERVIEW: { label: '面试中', variant: 'warning' },
  INVITED: { label: '企业邀请', variant: 'info' },
  REJECTED: { label: '未通过', variant: 'error' },
  HIRED: { label: '已录用', variant: 'success' },
  WITHDRAWN: { label: '已撤销', variant: 'neutral' },
  submitted: { label: '已投递', variant: 'info' },
  viewed: { label: '已查看', variant: 'neutral' },
  screening: { label: '筛选中', variant: 'warning' },
  interview_invited: { label: '面试邀约', variant: 'warning' },
  rejected: { label: '未通过', variant: 'error' },
  offer: { label: '已录用', variant: 'success' },
  withdrawn: { label: '已撤销', variant: 'neutral' }
}

const parseStatusMap: Record<string, StatusView> = {
  UPLOADED: { label: '待解析', variant: 'neutral' },
  PARSING: { label: '解析中', variant: 'warning' },
  PARSED: { label: '已解析', variant: 'success' },
  FAILED: { label: '解析失败', variant: 'error' },
  pending: { label: '待解析', variant: 'neutral' },
  queued: { label: '排队中', variant: 'warning' },
  parsing: { label: '解析中', variant: 'warning' },
  running: { label: '解析中', variant: 'warning' },
  success: { label: '成功', variant: 'success' },
  failed: { label: '失败', variant: 'error' },
  fail: { label: '失败', variant: 'error' },
  error: { label: '失败', variant: 'error' }
}

export function applicationStatus(status?: string): StatusView {
  return applicationStatusMap[status || ''] || { label: status || '未知', variant: 'neutral' }
}

export function parseStatus(status?: string): StatusView {
  return parseStatusMap[status || ''] || { label: status || '未知', variant: 'neutral' }
}

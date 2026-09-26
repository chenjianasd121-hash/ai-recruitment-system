export type UserRole = 'PERSONAL' | 'ENTERPRISE' | 'ADMIN'

export interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
  traceId?: string
}

export interface PageResult<T> {
  records: T[]
  total: number
  pageNum: number
  pageSize: number
  pages: number
  isMock?: boolean
}

export interface MockedResult {
  isMock?: boolean
  mockLabel?: string
}

export interface SelectOption {
  label: string
  value: string | number
}

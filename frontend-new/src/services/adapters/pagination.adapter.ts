import type { PageResult } from '@/types/common'

export function normalizePage<T>(input: any, fallbackPageSize = 10): PageResult<T> {
  if (Array.isArray(input)) {
    return {
      records: input,
      total: input.length,
      pageNum: 1,
      pageSize: fallbackPageSize,
      pages: Math.max(1, Math.ceil(input.length / fallbackPageSize))
    }
  }

  const records = input?.records ?? input?.list ?? input?.items ?? []
  const total = Number(input?.total ?? records.length ?? 0)
  const pageSize = Number(input?.pageSize ?? fallbackPageSize)

  return {
    records,
    total,
    pageNum: Number(input?.pageNum ?? input?.page ?? 1),
    pageSize,
    pages: Number(input?.pages ?? Math.max(1, Math.ceil(total / pageSize))),
    isMock: input?.isMock
  }
}

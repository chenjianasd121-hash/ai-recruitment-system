import { normalizePage } from '@/services/adapters/pagination.adapter'
import type { PageResult } from '@/types/common'
import { http } from './http'

export interface NotificationItem {
  id: string | number
  title: string
  content?: string
  read: boolean
  createdAt?: string
  type?: string
}

function normalizeNotification(input: any): NotificationItem {
  return {
    id: input?.id ?? input?.notificationId ?? input?.messageId ?? crypto.randomUUID(),
    title: input?.title ?? input?.subject ?? input?.message ?? '系统消息',
    content: input?.content ?? input?.body ?? input?.description ?? '',
    read: Boolean(input?.read ?? input?.isRead ?? input?.readAt),
    createdAt: input?.createdAt ?? input?.time ?? input?.createdTime,
    type: input?.type ?? input?.category
  }
}

export const notificationApi = {
  async list(params?: Record<string, unknown>): Promise<PageResult<NotificationItem>> {
    const page = normalizePage<any>(await http.get('/notifications', { params: { pageNum: 1, pageSize: 20, ...params } }), 20)
    return { ...page, records: page.records.map(normalizeNotification) }
  },

  async markRead(id: string) {
    return http.patch(`/notifications/${id}/read`)
  }
}

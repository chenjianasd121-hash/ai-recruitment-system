import { http } from './http'
import { normalizePage } from '@/services/adapters/pagination.adapter'
import type { PageResult } from '@/types/common'

export interface ConversationItem {
  id?: string
  conversationId: string
  title?: string
  participantName?: string
  participantRole?: string
  candidateName?: string
  candidateEmail?: string
  candidatePhone?: string
  expectedPosition?: string
  currentCity?: string
  enterpriseName?: string
  enterpriseCity?: string
  jobName?: string
  applicationId?: number | string
  resumeId?: number | string
  jobId?: number | string
  status?: string
  matchScore?: number
  lastMessage?: string
  unreadCount?: number
  time?: string
  lastMessageAt?: string
}

export interface ConversationMessage {
  id: number | string
  conversationId: string
  applicationId?: number | string
  senderType?: string
  role?: string
  messageType?: 'text' | 'attachment' | string
  content: string
  text?: string
  attachmentName?: string
  attachmentUrl?: string
  attachmentSize?: number
  readStatus?: string
  isRead?: boolean
  createdAt?: string
  sentAt?: string
}

export const conversationApi = {
  async list(params?: Record<string, unknown>): Promise<PageResult<ConversationItem>> {
    return normalizePage<ConversationItem>(await http.get('/conversations', { params }))
  },

  async messages(conversationId: string, params?: Record<string, unknown>): Promise<PageResult<ConversationMessage>> {
    return normalizePage<ConversationMessage>(await http.get(`/conversations/${conversationId}/messages`, { params }))
  },

  async markRead(conversationId: string) {
    return http.patch(`/conversations/${conversationId}/read`)
  },

  async sendMessage(conversationId: string, content: string): Promise<ConversationMessage> {
    return http.post<ConversationMessage>(`/conversations/${conversationId}/messages`, { content })
  },

  async uploadAttachment(conversationId: string, file: File): Promise<ConversationMessage> {
    const form = new FormData()
    form.append('file', file)
    return http.post<ConversationMessage>(`/conversations/${conversationId}/attachments`, form, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
  }
}

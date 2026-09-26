import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs'
import { useAuthStore } from '@/stores/auth'
import type { ConversationMessage } from '@/services/api/conversationApi'

export type ConversationRealtimeEvent = {
  type: 'message.created' | 'conversation.read' | string
  conversationId?: string
  message?: ConversationMessage
  readerUserId?: number | string
}

type Listener = (event: ConversationRealtimeEvent) => void

const listeners = new Set<Listener>()
let client: Client | null = null
let subscription: StompSubscription | null = null
let connected = false

export function connectConversationRealtime() {
  const auth = useAuthStore()
  if (!auth.token) return
  if (client?.active || client?.connected) return

  client = new Client({
    brokerURL: websocketUrl(),
    connectHeaders: {
      Authorization: `Bearer ${auth.token}`
    },
    reconnectDelay: 3000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    onConnect: () => {
      connected = true
      subscription?.unsubscribe()
      subscription = client?.subscribe('/user/queue/conversations', handleMessage) || null
    },
    onStompError: () => {
      connected = false
    },
    onWebSocketClose: () => {
      connected = false
      subscription = null
    }
  })

  client.activate()
}

export function disconnectConversationRealtime() {
  connected = false
  subscription?.unsubscribe()
  subscription = null
  const activeClient = client
  client = null
  void activeClient?.deactivate()
}

export function onConversationRealtimeEvent(listener: Listener) {
  listeners.add(listener)
  connectConversationRealtime()
  return () => listeners.delete(listener)
}

export function isConversationRealtimeConnected() {
  return connected && Boolean(client?.connected)
}

function handleMessage(message: IMessage) {
  try {
    const event = JSON.parse(message.body) as ConversationRealtimeEvent
    listeners.forEach((listener) => listener(event))
  } catch {
    return
  }
}

function websocketUrl() {
  const base = import.meta.env.VITE_API_BASE_URL || '/api'
  const url = new URL(base, window.location.origin)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  url.pathname = `${url.pathname.replace(/\/$/, '')}/ws`
  url.search = ''
  url.hash = ''
  return url.toString()
}

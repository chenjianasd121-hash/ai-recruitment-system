<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Bell, CheckCircle2, RefreshCw } from 'lucide-vue-next'
import EmptyState from '@/components/common/EmptyState.vue'
import { notificationApi, type NotificationItem } from '@/services/api/notificationApi'

const notifications = ref<NotificationItem[]>([])
const loading = ref(false)

const unreadCount = computed(() => notifications.value.filter((item) => !item.read).length)

async function loadNotifications() {
  loading.value = true
  const page = await notificationApi.list()
  notifications.value = page.records
  loading.value = false
}

function markRead(item: NotificationItem) {
  if (item.read) return
  item.read = true
  notificationApi.markRead(String(item.id)).catch(() => undefined)
}

function markAllRead() {
  notifications.value.forEach((item) => markRead(item))
}

onMounted(loadNotifications)
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto w-full max-w-[1200px] flex-1 p-8">
      <div class="mb-6 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h2 class="font-headline text-3xl font-extrabold text-slate-950">通知中心</h2>
          <p class="mt-1 text-sm text-slate-500">未读 {{ unreadCount }} 条</p>
        </div>
        <div class="flex gap-3">
          <button class="inline-flex items-center rounded-lg border border-gray-200 bg-white px-4 py-2 text-sm font-semibold text-slate-600 transition hover:bg-gray-50" @click="loadNotifications">
            <RefreshCw class="mr-2 h-4 w-4" />刷新
          </button>
          <button class="inline-flex items-center rounded-lg bg-primary px-4 py-2 text-sm font-bold text-white transition hover:bg-primary-container disabled:opacity-50" :disabled="!unreadCount" @click="markAllRead">
            <CheckCircle2 class="mr-2 h-4 w-4" />全部已读
          </button>
        </div>
      </div>

      <div v-if="loading" class="rounded-lg border border-gray-100 bg-white px-6 py-12 text-center text-sm font-semibold text-slate-400 shadow-sm">加载中...</div>

      <div v-else-if="notifications.length" class="overflow-hidden rounded-lg border border-gray-100 bg-white shadow-sm">
        <button
          v-for="item in notifications"
          :key="item.id"
          class="flex w-full items-start gap-4 border-b border-gray-50 px-6 py-5 text-left transition last:border-b-0 hover:bg-gray-50"
          @click="markRead(item)"
        >
          <span class="mt-1 grid h-9 w-9 place-items-center rounded-full" :class="item.read ? 'bg-gray-100 text-slate-400' : 'bg-primary/10 text-primary'">
            <Bell class="h-4 w-4" />
          </span>
          <span class="min-w-0 flex-1">
            <span class="flex flex-wrap items-center gap-2">
              <span class="text-sm font-bold text-slate-950">{{ item.title }}</span>
              <span v-if="!item.read" class="rounded-full bg-red-50 px-2 py-0.5 text-[10px] font-bold text-red-500">未读</span>
            </span>
            <span v-if="item.content" class="mt-2 block text-sm leading-6 text-slate-500">{{ item.content }}</span>
            <span v-if="item.createdAt" class="mt-2 block text-xs text-slate-400">{{ item.createdAt }}</span>
          </span>
        </button>
      </div>

      <EmptyState v-else title="暂无消息提醒" />
    </div>
  </div>
</template>

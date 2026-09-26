import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  enterpriseApi,
  type RecommendCandidatesResult,
  type RecommendCandidatesTask
} from '@/services/api/enterpriseApi'
import { readViewCache, writeViewCache } from '@/services/cache/viewCache'

const STORE_CACHE_KEY = 'enterprise-candidate-recommendation-tasks-v2'

interface CandidateRecommendationEntry {
  payload: Record<string, unknown>
  task?: RecommendCandidatesTask
  result?: RecommendCandidatesResult
  completedAt?: number
}

interface PersistedCandidateRecommendationState {
  activeKey: string
  entries: Record<string, CandidateRecommendationEntry>
}

function stableRequestKey(payload: Record<string, unknown>) {
  return JSON.stringify(Object.keys(payload).sort().reduce<Record<string, unknown>>((result, key) => {
    const value = payload[key]
    result[key] = value === undefined ? null : value
    return result
  }, {}))
}

export const useCandidateRecommendationsStore = defineStore('candidateRecommendations', () => {
  const restored = readViewCache<PersistedCandidateRecommendationState>(STORE_CACHE_KEY)
  const activeKey = ref(restored?.activeKey || '')
  const entries = ref<Record<string, CandidateRecommendationEntry>>(restored?.entries || {})
  const pollingPromises = new Map<string, Promise<RecommendCandidatesResult>>()
  const inferencePollingPromises = new Map<string, Promise<void>>()

  const activeEntry = computed(() => activeKey.value ? entries.value[activeKey.value] : undefined)
  const task = computed(() => activeEntry.value?.task || null)
  const result = computed(() => activeEntry.value?.result || null)
  const running = computed(() => task.value?.status === 'RUNNING')
  const taskId = computed(() => task.value?.taskId || '')
  const progress = computed(() => task.value?.progress || 0)
  const stage = computed(() => task.value?.stage || '')
  const message = computed(() => task.value?.message || '')
  const cacheHit = computed(() => Boolean(task.value?.cacheHit))

  function persist() {
    writeViewCache<PersistedCandidateRecommendationState>(STORE_CACHE_KEY, {
      activeKey: activeKey.value,
      entries: entries.value
    })
  }

  function updateEntry(key: string, patch: Partial<CandidateRecommendationEntry>) {
    const current = entries.value[key]
    entries.value = {
      ...entries.value,
      [key]: {
        ...current,
        ...patch,
        payload: patch.payload || current?.payload || {}
      }
    }
    persist()
  }

  function applyTask(key: string, nextTask: RecommendCandidatesTask) {
    const patch: Partial<CandidateRecommendationEntry> = { task: nextTask }
    if (nextTask.status === 'COMPLETED' && nextTask.result) {
      patch.result = nextTask.result
      const sourceTime = nextTask.cachedAt || nextTask.result.generatedAt
      const parsedTime = sourceTime ? Date.parse(sourceTime) : Number.NaN
      patch.completedAt = Number.isFinite(parsedTime) ? parsedTime : Date.now()
    }
    updateEntry(key, patch)
  }

  async function ensureRecommendations(nextPayload: Record<string, unknown>, forceRefresh = false) {
    const key = stableRequestKey(nextPayload)
    activeKey.value = key
    const current = entries.value[key]
    persist()

    if (!forceRefresh && current?.task?.status === 'RUNNING' && current.task.taskId) {
      return pollTask(key, current.task.taskId)
    }
    return startRequest(key, nextPayload, forceRefresh)
  }

  async function startRequest(key: string, nextPayload: Record<string, unknown>, forceRefresh: boolean) {
    const previousResult = entries.value[key]?.result
    updateEntry(key, {
      payload: { ...nextPayload },
      task: undefined,
      result: forceRefresh ? previousResult : undefined
    })
    pollingPromises.delete(key)
    const started = await enterpriseApi.startRecommendCandidatesTask(forceRefresh
      ? { ...nextPayload, forceRefresh: true }
      : nextPayload)
    applyTask(key, started)
    if (started.status === 'COMPLETED' && started.result) {
      watchInference(key, nextPayload, started.result)
      return started.result
    }
    return pollTask(key, started.taskId)
  }

  async function pollTask(key: string, id: string) {
    if (!id) throw new Error('推荐任务创建失败')
    const existing = pollingPromises.get(key)
    if (existing && entries.value[key]?.task?.taskId === id) return existing

    const promise = (async () => {
      while (entries.value[key]?.task?.taskId === id) {
        await new Promise<void>((resolve) => window.setTimeout(resolve, 700))
        const nextTask = await enterpriseApi.getRecommendCandidatesTask(id)
        applyTask(key, nextTask)
        if (nextTask.status === 'COMPLETED' && nextTask.result) {
          watchInference(key, entries.value[key]?.payload || {}, nextTask.result)
          return nextTask.result
        }
        if (nextTask.status === 'FAILED') throw new Error(nextTask.error || '请求失败')
      }
      throw new Error('推荐任务已被新的筛选条件替换')
    })()

    pollingPromises.set(key, promise)
    try {
      return await promise
    } finally {
      if (pollingPromises.get(key) === promise) pollingPromises.delete(key)
    }
  }

  function watchInference(key: string, payload: Record<string, unknown>, source: RecommendCandidatesResult) {
    const ids = inferenceTaskIds(source)
    if (!ids.length || inferencePollingPromises.has(key)) return
    const signature = ids.join(',')
    const promise = (async () => {
      for (let attempt = 0; attempt < 90; attempt += 1) {
        const delay = attempt < 15 ? 2000 : 10000
        await new Promise<void>((resolve) => window.setTimeout(resolve, delay))
        if (inferenceTaskIds(entries.value[key]?.result).join(',') !== signature) return
        const status = await enterpriseApi.inferenceTasksStatus(ids)
        if (!status.settled) continue
        if (status.hasTerminalUpdate && inferenceTaskIds(entries.value[key]?.result).join(',') === signature) {
          await startRequest(key, payload, true)
        }
        return
      }
    })()
    inferencePollingPromises.set(key, promise)
    void promise.catch(() => undefined).finally(() => {
      if (inferencePollingPromises.get(key) === promise) inferencePollingPromises.delete(key)
    })
  }

  return {
    task,
    result,
    running,
    taskId,
    progress,
    stage,
    message,
    cacheHit,
    ensureRecommendations
  }
})

function inferenceTaskIds(result?: RecommendCandidatesResult) {
  if (!Array.isArray(result?.inferenceTaskIds)) return []
  return [...new Set(result.inferenceTaskIds.map((value) => String(value)).filter(Boolean))].sort()
}

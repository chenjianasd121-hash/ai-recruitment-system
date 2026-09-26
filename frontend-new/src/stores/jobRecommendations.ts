import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { jobApi, type RecommendJobsResult, type RecommendJobsTask } from '@/services/api/jobApi'
import { readViewCache, writeViewCache } from '@/services/cache/viewCache'

const STORE_CACHE_KEY = 'personal-job-recommendation-tasks-v5'
const SILENT_REFRESH_AFTER_MS = 5 * 60 * 1000

interface JobRecommendationEntry {
  payload: Record<string, unknown>
  task?: RecommendJobsTask
  result?: RecommendJobsResult
  completedAt?: number
}

interface PersistedRecommendationState {
  activeKey: string
  entries: Record<string, JobRecommendationEntry>
}

interface RestoredRecommendationState {
  activeKey: string
  entries: Record<string, JobRecommendationEntry>
}

function normalizedNumber(value: unknown, fallback: number) {
  const number = Number(value)
  return Number.isFinite(number) ? number : fallback
}

function normalizePayload(payload: Record<string, unknown>) {
  const expectedSalaryK = Number(payload.expectedSalaryK)
  return {
    resumeId: String(payload.resumeId ?? '').trim(),
    city: String(payload.city ?? '').trim(),
    minScore: normalizedNumber(payload.minScore, 0),
    expectedSalaryK: Number.isFinite(expectedSalaryK) && expectedSalaryK > 0 ? expectedSalaryK : null,
    limit: Math.max(1, normalizedNumber(payload.limit, 20))
  }
}

function stableRequestKey(payload: Record<string, unknown>) {
  const normalized = normalizePayload(payload)
  return JSON.stringify(Object.keys(normalized).sort().reduce<Record<string, unknown>>((result, key) => {
    result[key] = normalized[key as keyof typeof normalized]
    return result
  }, {}))
}

function restoreState(restored: PersistedRecommendationState | null): RestoredRecommendationState {
  if (!restored) return { activeKey: '', entries: {} }

  const normalizedEntries: Record<string, JobRecommendationEntry> = {}
  let normalizedActiveKey = ''
  for (const [storedKey, entry] of Object.entries(restored.entries || {})) {
    const payload = normalizePayload(entry.payload || {})
    const key = stableRequestKey(payload)
    const previous = normalizedEntries[key]
    if (!previous || entry.task?.status === 'RUNNING' || Number(entry.completedAt || 0) >= Number(previous.completedAt || 0)) {
      normalizedEntries[key] = { ...entry, payload }
    }
    if (storedKey === restored.activeKey) normalizedActiveKey = key
  }
  return {
    activeKey: normalizedActiveKey,
    entries: normalizedEntries
  }
}

export const useJobRecommendationsStore = defineStore('jobRecommendations', () => {
  const restored = restoreState(readViewCache<PersistedRecommendationState>(STORE_CACHE_KEY))
  const activeKey = ref(restored.activeKey)
  const entries = ref<Record<string, JobRecommendationEntry>>(restored.entries)
  const pollingPromises = new Map<string, Promise<RecommendJobsResult>>()
  const inferencePollingPromises = new Map<string, Promise<void>>()

  const activeEntry = computed(() => activeKey.value ? entries.value[activeKey.value] : undefined)
  const activePayload = computed(() => activeEntry.value?.payload || null)
  const task = computed(() => activeEntry.value?.task || null)
  const result = computed(() => activeEntry.value?.result || null)
  const completedAt = computed(() => activeEntry.value?.completedAt || 0)
  const running = computed(() => task.value?.status === 'RUNNING')
  const taskId = computed(() => task.value?.taskId || '')
  const progress = computed(() => task.value?.progress || 0)
  const stage = computed(() => task.value?.stage || '')
  const message = computed(() => task.value?.message || '')
  const cacheHit = computed(() => Boolean(task.value?.cacheHit))

  function persist() {
    writeViewCache<PersistedRecommendationState>(STORE_CACHE_KEY, {
      activeKey: activeKey.value,
      entries: entries.value
    })
  }

  function updateEntry(key: string, patch: Partial<JobRecommendationEntry>) {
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

  function applyTask(key: string, nextTask: RecommendJobsTask) {
    const patch: Partial<JobRecommendationEntry> = { task: nextTask }
    if (nextTask.status === 'COMPLETED' && nextTask.result) {
      patch.result = nextTask.result
      const sourceTime = nextTask.cachedAt || nextTask.result.generatedAt
      const parsedTime = sourceTime ? Date.parse(sourceTime) : Number.NaN
      patch.completedAt = Number.isFinite(parsedTime) ? parsedTime : Date.now()
    }
    updateEntry(key, patch)
  }

  async function ensureRecommendations(nextPayload: Record<string, unknown>) {
    const normalizedPayload = normalizePayload(nextPayload)
    const nextKey = stableRequestKey(normalizedPayload)
    activeKey.value = nextKey
    const current = entries.value[nextKey]
    persist()

    if (current?.result && current.task?.status === 'COMPLETED' && current.result.diagnosticContractVersion >= 1) {
      watchInference(nextKey, normalizedPayload, current.result)
      if (Date.now() - Number(current.completedAt || 0) >= SILENT_REFRESH_AFTER_MS) {
        void startRequest(nextKey, normalizedPayload, true).catch(() => undefined)
      }
      return current.result
    }
    if (current?.task?.status === 'RUNNING' && current.task.taskId) {
      try {
        return await pollTask(nextKey, current.task.taskId)
      } catch (error) {
        if (!isExpiredTaskError(error)) throw error
        updateEntry(nextKey, { task: undefined })
        return startRequest(nextKey, normalizedPayload, false)
      }
    }

    return startRequest(nextKey, normalizedPayload, false)
  }

  async function refreshRecommendations(nextPayload: Record<string, unknown>) {
    const normalizedPayload = normalizePayload(nextPayload)
    const nextKey = stableRequestKey(normalizedPayload)
    activeKey.value = nextKey
    persist()
    return startRequest(nextKey, normalizedPayload, true)
  }

  async function startRequest(nextKey: string, nextPayload: Record<string, unknown>, forceRefresh: boolean) {
    const previousResult = entries.value[nextKey]?.result
    updateEntry(nextKey, {
      payload: { ...nextPayload },
      task: undefined,
      result: forceRefresh ? previousResult : undefined
    })
    pollingPromises.delete(nextKey)
    const started = await jobApi.startRecommendJobsTask(forceRefresh
      ? { ...nextPayload, forceRefresh: true }
      : nextPayload)
    applyTask(nextKey, started)
    if (started.status === 'COMPLETED' && started.result) {
      const entry = entries.value[nextKey]
      watchInference(nextKey, nextPayload, started.result)
      if (!forceRefresh && started.cacheHit && Date.now() - Number(entry?.completedAt || 0) >= SILENT_REFRESH_AFTER_MS) {
        void startRequest(nextKey, nextPayload, true).catch(() => undefined)
      }
      return started.result
    }
    return pollTask(nextKey, started.taskId)
  }

  async function pollTask(key: string, id: string) {
    if (!id) throw new Error('推荐任务创建失败')
    const existing = pollingPromises.get(key)
    if (existing && entries.value[key]?.task?.taskId === id) return existing

    const promise = (async () => {
      while (entries.value[key]?.task?.taskId === id) {
        await new Promise<void>((resolve) => window.setTimeout(resolve, 700))
        const nextTask = await jobApi.getRecommendJobsTask(id)
        if (entries.value[key]?.task?.taskId !== id) {
          throw new Error('推荐任务已被新的筛选条件替换')
        }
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

  function resumeRunningTasks() {
    for (const [key, entry] of Object.entries(entries.value)) {
      const id = entry.task?.taskId
      if (entry.task?.status !== 'RUNNING' || !id) continue
      void pollTask(key, id).catch(() => undefined)
    }
    for (const [key, entry] of Object.entries(entries.value)) {
      if (entry.result) watchInference(key, entry.payload, entry.result)
    }
  }

  function watchInference(key: string, payload: Record<string, unknown>, source: RecommendJobsResult) {
    const ids = inferenceTaskIds(source)
    if (!ids.length || inferencePollingPromises.has(key)) return
    const signature = ids.join(',')
    const promise = (async () => {
      for (let attempt = 0; attempt < 90; attempt += 1) {
        const delay = attempt < 15 ? 2000 : 10000
        await new Promise<void>((resolve) => window.setTimeout(resolve, delay))
        if (inferenceTaskIds(entries.value[key]?.result).join(',') !== signature) return
        const status = await jobApi.inferenceTasksStatus(ids)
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
    activePayload,
    task,
    result,
    running,
    taskId,
    progress,
    stage,
    message,
    cacheHit,
    completedAt,
    ensureRecommendations,
    refreshRecommendations,
    resumeRunningTasks
  }
})

function inferenceTaskIds(result?: RecommendJobsResult) {
  if (!Array.isArray(result?.inferenceTaskIds)) return []
  return [...new Set(result.inferenceTaskIds.map((value) => String(value)).filter(Boolean))].sort()
}

function isExpiredTaskError(error: unknown) {
  const status = Number((error as { status?: unknown } | null)?.status)
  const message = error instanceof Error ? error.message : ''
  return status === 404 || message.includes('推荐任务不存在或已过期')
}

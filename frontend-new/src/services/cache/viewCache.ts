const CACHE_PREFIX = 'tg_view_cache:'
const DEFAULT_MAX_AGE_MS = 24 * 60 * 60 * 1000

interface CacheEnvelope<T> {
  cachedAt: number
  data: T
}

function tokenNamespace() {
  const token = localStorage.getItem('tg_access_token') || 'anonymous'
  let hash = 2166136261
  for (let index = 0; index < token.length; index += 1) {
    hash ^= token.charCodeAt(index)
    hash = Math.imul(hash, 16777619)
  }
  return (hash >>> 0).toString(36)
}

function storageKey(key: string) {
  return `${CACHE_PREFIX}${tokenNamespace()}:${key}`
}

export function readViewCache<T>(key: string, maxAgeMs = DEFAULT_MAX_AGE_MS): T | null {
  try {
    const raw = sessionStorage.getItem(storageKey(key))
    if (!raw) return null
    const envelope = JSON.parse(raw) as CacheEnvelope<T>
    if (!envelope || Date.now() - Number(envelope.cachedAt || 0) > maxAgeMs) {
      sessionStorage.removeItem(storageKey(key))
      return null
    }
    return envelope.data
  } catch {
    return null
  }
}

export function writeViewCache<T>(key: string, data: T) {
  try {
    const envelope: CacheEnvelope<T> = { cachedAt: Date.now(), data }
    sessionStorage.setItem(storageKey(key), JSON.stringify(envelope))
  } catch {
    // Storage quota or privacy mode should not block the page request.
  }
}

export function removeViewCache(key: string) {
  try {
    sessionStorage.removeItem(storageKey(key))
  } catch {
    // Storage access failures should not block data updates.
  }
}

export function clearViewCaches() {
  try {
    for (let index = sessionStorage.length - 1; index >= 0; index -= 1) {
      const key = sessionStorage.key(index)
      if (key?.startsWith(CACHE_PREFIX)) sessionStorage.removeItem(key)
    }
  } catch {
    // Ignore storage access failures during logout.
  }
}

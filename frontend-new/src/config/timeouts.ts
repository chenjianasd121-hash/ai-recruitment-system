function readPositiveTimeout(value: string | undefined, fallback: number) {
  const parsed = Number(value)
  return Number.isFinite(parsed) && parsed > 0 ? parsed : fallback
}

export const API_REQUEST_TIMEOUT_MS = readPositiveTimeout(import.meta.env.VITE_API_TIMEOUT_MS, 120000)
export const AI_REQUEST_TIMEOUT_MS = readPositiveTimeout(import.meta.env.VITE_AI_REQUEST_TIMEOUT_MS, 300000)
export const PARSE_POLL_TIMEOUT_MS = readPositiveTimeout(import.meta.env.VITE_PARSE_POLL_TIMEOUT_MS, 600000)

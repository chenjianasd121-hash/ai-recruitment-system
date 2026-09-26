import { removeViewCache } from '@/services/cache/viewCache'

export const PERSONAL_DASHBOARD_CACHE_KEY = 'personal-dashboard-v1'
export const RESUME_UPDATED_EVENT = 'tg-resume-updated'

export type ResumeLifecycleStatus = 'UPLOADED' | 'PARSING' | 'PARSED' | 'FAILED'

export function notifyResumeUpdated(status: ResumeLifecycleStatus) {
  removeViewCache(PERSONAL_DASHBOARD_CACHE_KEY)
  window.dispatchEvent(new CustomEvent(RESUME_UPDATED_EVENT, { detail: { status } }))
}

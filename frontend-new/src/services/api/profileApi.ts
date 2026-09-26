import { http } from './http'
import type { UserInfo } from '@/types/auth'
import type { ResumeExperience, ResumeSkill } from '@/types/resume'
import { normalizeRole } from '@/services/adapters/auth.adapter'
import { AI_REQUEST_TIMEOUT_MS } from '@/config/timeouts'

export interface ProfileSettings {
  parseEnabled: boolean
  recommendEnabled: boolean
  pushEnabled?: boolean
  updatedAt?: string
}

export interface ProfileCompetency {
  name: string
  score?: number
  evidenceCount?: number
  sourceStatus?: string
  skillType?: string
  evidence?: string
  source?: string
}

export interface PersonalProfile extends UserInfo {
  id?: number | string
  resumeId?: number | string
  name?: string
  gender?: string
  age?: number
  currentCity?: string
  targetRole?: string
  targetCity?: string
  expectedPosition?: string
  expectedCity?: string
  experienceYears?: number
  experienceMonths?: number
  workYears?: number
  workMonths?: number
  education?: string
  educationLevel?: string
  major?: string
  skillsText?: string
  skills?: Array<string | ResumeSkill>
  experiences?: ResumeExperience[]
  competencies?: ProfileCompetency[]
  profileCompletion?: number
  matchScore?: number
  skillEvidenceCount?: number
  settings?: ProfileSettings
  updatedAt?: string
}

export interface SkillInferenceResult {
  skills: ResumeSkill[]
  confidence?: number
  warnings?: string[]
}

function normalizeUser(input: any): UserInfo {
  return {
    userId: input?.userId ?? input?.id,
    username: input?.username ?? '',
    displayName: input?.displayName ?? input?.name ?? input?.username ?? '',
    phone: input?.phone,
    email: input?.email,
    userRole: normalizeRole(input?.userRole ?? input?.role),
    avatarUrl: input?.avatarUrl,
    status: input?.status,
    createdAt: input?.createdAt
  }
}

function normalizeProfile(input: any): PersonalProfile {
  return {
    ...normalizeUser(input),
    id: input?.id,
    displayName: input?.displayName ?? input?.name ?? '',
    resumeId: input?.resumeId,
    name: input?.name ?? input?.displayName ?? '',
    gender: input?.gender,
    age: input?.age,
    currentCity: input?.currentCity,
    targetRole: input?.targetRole ?? input?.expectedPosition,
    targetCity: input?.targetCity ?? input?.expectedCity,
    expectedPosition: input?.expectedPosition ?? input?.targetRole,
    expectedCity: input?.expectedCity ?? input?.targetCity,
    experienceYears: input?.experienceYears ?? input?.workYears,
    experienceMonths: input?.experienceMonths ?? input?.workMonths,
    workYears: input?.workYears ?? input?.experienceYears,
    workMonths: input?.workMonths ?? input?.experienceMonths,
    education: input?.education,
    educationLevel: input?.educationLevel,
    major: input?.major,
    skillsText: input?.skillsText,
    skills: Array.isArray(input?.skills) ? input.skills : [],
    experiences: Array.isArray(input?.experiences) ? input.experiences : [],
    competencies: Array.isArray(input?.competencies) ? input.competencies : [],
    profileCompletion: input?.profileCompletion,
    matchScore: input?.matchScore,
    skillEvidenceCount: input?.skillEvidenceCount,
    settings: {
      parseEnabled: input?.settings?.parseEnabled ?? true,
      recommendEnabled: input?.settings?.recommendEnabled ?? true,
      pushEnabled: input?.settings?.pushEnabled ?? true,
      updatedAt: input?.settings?.updatedAt
    },
    updatedAt: input?.updatedAt
  }
}

export const profileApi = {
  async getCurrentUser() {
    return normalizeUser(await http.get<any>('/users/me'))
  },

  async updateCurrentUser(payload: Partial<UserInfo>) {
    await http.put('/users/me', payload)
    return this.getCurrentUser()
  },

  async uploadAvatar(file: File) {
    const form = new FormData()
    form.append('file', file)
    return normalizeUser(await http.post<any>('/users/me/avatar', form, { headers: { 'Content-Type': 'multipart/form-data' } }))
  },

  async removeAvatar() {
    return normalizeUser(await http.delete<any>('/users/me/avatar'))
  },

  async getPersonalProfile() {
    return normalizeProfile(await http.get<any>('/users/me/profile'))
  },

  async updatePersonalProfile(payload: Record<string, unknown>) {
    return normalizeProfile(await http.put<any>('/users/me/profile', payload))
  },

  async inferProfileSkills(text: string) {
    return http.post<SkillInferenceResult>('/users/me/profile/infer-skills', { text }, { timeout: AI_REQUEST_TIMEOUT_MS })
  },

  async updateProfileSettings(payload: Pick<ProfileSettings, 'parseEnabled' | 'recommendEnabled'>) {
    return normalizeProfile(await http.put<any>('/users/me/profile/settings', payload))
  },

  async getResumeProfile() {
    return http.get('/users/me/resume')
  },

  async updateResumeProfile(payload: Record<string, unknown>) {
    return http.put('/users/me/resume', payload)
  }
}

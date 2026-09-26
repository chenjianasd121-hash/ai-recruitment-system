import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { authApi } from '@/services/api/authApi'
import { roleHome } from '@/services/adapters/auth.adapter'
import type { LoginPayload, UserInfo } from '@/types/auth'
import { clearViewCaches } from '@/services/cache/viewCache'

const TOKEN_KEY = 'tg_access_token'
const LEGACY_PROFILE_OVERRIDES_KEY = 'tg_profile_overrides'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) || '')
  const user = ref<UserInfo | null>(null)
  const isAuthenticated = computed(() => Boolean(token.value))
  const role = computed(() => user.value?.userRole)

  function clearLegacyProfileOverrides() {
    localStorage.removeItem(LEGACY_PROFILE_OVERRIDES_KEY)
  }

  function setToken(value: string) {
    token.value = value
    localStorage.setItem(TOKEN_KEY, value)
  }

  async function login(payload: LoginPayload) {
    const result = await authApi.login(payload)
    clearViewCaches()
    clearLegacyProfileOverrides()
    setToken(result.accessToken)
    user.value = result.userInfo
    return roleHome(result.userInfo.userRole)
  }

  async function fetchMe() {
    clearLegacyProfileOverrides()
    user.value = await authApi.getMe()
    return user.value
  }

  function updateUserProfile(patch: Partial<UserInfo>, _persistLocal = true) {
    if (!user.value) {
      if (patch.userId == null || !patch.username || !patch.userRole) return
      user.value = {
        userId: patch.userId,
        username: patch.username,
        displayName: patch.displayName || patch.username,
        userRole: patch.userRole,
        phone: patch.phone,
        email: patch.email,
        avatarUrl: patch.avatarUrl,
        status: patch.status,
        createdAt: patch.createdAt
      }
    } else {
      user.value = { ...user.value, ...patch }
    }
  }

  function logout() {
    token.value = ''
    user.value = null
    localStorage.removeItem(TOKEN_KEY)
    clearViewCaches()
    clearLegacyProfileOverrides()
  }

  return { token, user, role, isAuthenticated, login, fetchMe, updateUserProfile, logout }
})

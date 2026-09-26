import { defineStore } from 'pinia'
import { ref } from 'vue'
import { profileApi } from '@/services/api/profileApi'
import type { UserInfo } from '@/types/auth'

export const useUserStore = defineStore('user', () => {
  const profile = ref<UserInfo | null>(null)

  async function loadProfile() {
    profile.value = await profileApi.getCurrentUser()
    return profile.value
  }

  async function saveProfile(payload: Partial<UserInfo>) {
    profile.value = await profileApi.updateCurrentUser(payload)
    return profile.value
  }

  return { profile, loadProfile, saveProfile }
})

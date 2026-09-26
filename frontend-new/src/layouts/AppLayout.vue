<script setup lang="ts">
import { useRouter } from 'vue-router'
import AppHeader from '@/components/layout/AppHeader.vue'
import Sidebar from '@/components/layout/Sidebar.vue'
import { useAuthStore } from '@/stores/auth'
import type { UserRole } from '@/types/common'

const props = defineProps<{ role: UserRole }>()
const router = useRouter()
const auth = useAuthStore()

function logout() {
  auth.logout()
  router.push('/login')
}
</script>

<template>
  <div class="min-h-screen" :class="props.role === 'ADMIN' ? 'bg-[#f8fafc]' : 'bg-[#f8f9ff]'">
    <Sidebar :role="props.role" @logout="logout" />
    <AppHeader :role="props.role" @logout="logout" />
    <main :class="props.role === 'ADMIN' ? 'ml-[210px]' : 'ml-60 p-6'">
      <RouterView />
    </main>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Eye, EyeOff, LockKeyhole, Network, UserRound, Building2 } from 'lucide-vue-next'
import { useAuthStore } from '@/stores/auth'
import type { UserRole } from '@/types/common'
import loginGraphBg from '@/assets/auth/login-graph-bg.jpg'
import AuthInfoDialog from '@/components/auth/AuthInfoDialog.vue'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const loading = ref(false)
const error = ref('')
const remember = ref(false)
const showPassword = ref(false)
const infoDialog = ref<'terms' | 'privacy' | 'security' | 'support' | ''>('')
const form = reactive({ username: '', password: '', userRole: 'PERSONAL' as UserRole })

const roles: Array<{ label: string; value: UserRole; icon: 'personal' | 'enterprise' }> = [
  { label: '个人用户', value: 'PERSONAL', icon: 'personal' },
  { label: '企业用户', value: 'ENTERPRISE', icon: 'enterprise' }
]

async function submit() {
  loading.value = true
  error.value = ''
  try {
    const home = await auth.login(form)
    router.push((route.query.redirect as string) || home)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '登录失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="fixed z-50 flex min-h-screen overflow-hidden bg-[#020617] font-sans" style="inset: 0; width: 100vw; height: 100vh;">
    <section class="relative hidden w-[60%] flex-col justify-between overflow-hidden px-12 py-11 text-white lg:flex">
      <div class="absolute inset-0 bg-gradient-to-br from-[#0f172a] via-[#07142c] to-[#020617] opacity-95" />
      <div
        class="absolute inset-0 bg-cover bg-center opacity-80 mix-blend-screen"
        :style="{ backgroundImage: `url(${loginGraphBg})` }"
      />
      <div class="absolute inset-0 bg-[radial-gradient(circle_at_20%_10%,rgba(59,130,246,0.36),transparent_28%),linear-gradient(90deg,rgba(2,6,23,0.28),rgba(2,6,23,0.66))]" />

      <div class="relative z-10 flex items-center gap-3">
        <div class="grid h-9 w-9 place-items-center rounded-lg border border-white/20 bg-white/10 shadow-[0_0_26px_rgba(59,130,246,0.35)] backdrop-blur">
          <Network class="h-5 w-5 text-[#dbeafe]" />
        </div>
        <span class="font-headline text-lg font-bold tracking-wide">智能人岗匹配与能力图谱系统</span>
      </div>

      <div class="relative z-10 pb-8">
        <h1 class="font-headline text-[64px] font-extrabold leading-[1.08] tracking-[-0.04em] text-white drop-shadow-[0_12px_36px_rgba(15,23,42,0.75)]">
          智能人力资源生态<br />系统
        </h1>
      </div>
    </section>

    <main class="flex h-screen w-full flex-col justify-center overflow-y-auto bg-white px-8 py-8 sm:px-12 md:px-16 lg:w-[40%] lg:px-20">
      <div class="mb-10 flex items-center gap-3 lg:hidden">
        <div class="grid h-9 w-9 place-items-center rounded-lg bg-primary text-white">
          <Network class="h-5 w-5" />
        </div>
        <span class="font-headline text-base font-bold text-on-surface">智能人岗匹配与能力图谱系统</span>
      </div>

      <div class="mx-auto w-full max-w-[430px]">
        <div class="mb-8">
          <h2 class="font-headline text-[32px] font-bold leading-10 tracking-[-0.01em] text-on-surface">欢迎回来</h2>
          <p class="mt-2 text-sm text-on-surface-variant">请登录您的系统账号</p>
        </div>

        <div class="mb-8 flex rounded-lg border border-outline-variant bg-[#eceef0] p-1">
          <button
            v-for="role in roles"
            :key="role.value"
            type="button"
            class="flex flex-1 items-center justify-center gap-2 rounded-md px-4 py-2 text-xs font-semibold tracking-[0.05em] transition-all"
            :class="form.userRole === role.value ? 'bg-white text-primary shadow-[0_1px_3px_rgba(0,0,0,0.12)]' : 'text-on-surface-variant hover:bg-[#e6e8ea] hover:text-on-surface'"
            @click="form.userRole = role.value"
          >
            <UserRound v-if="role.icon === 'personal'" class="h-[18px] w-[18px]" :class="form.userRole === role.value ? 'fill-primary/10' : ''" />
            <Building2 v-else class="h-[18px] w-[18px]" />
            {{ role.label }}
          </button>
        </div>

        <form class="space-y-6" @submit.prevent="submit">
          <label class="block">
            <span class="sr-only">{{ form.userRole === 'ENTERPRISE' ? '企业用户名 / 企业邮箱' : '用户名 / 邮箱' }}</span>
            <div class="group relative">
              <div class="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3 text-outline transition-colors group-focus-within:text-primary">
                <UserRound class="h-5 w-5" />
              </div>
              <input
                v-model="form.username"
                class="block h-11 w-full rounded-md border border-outline-variant bg-white py-2.5 pr-3 pl-10 text-base text-on-surface outline-none transition-all placeholder:text-outline focus:border-primary focus:ring-2 focus:ring-primary/40"
                :placeholder="form.userRole === 'ENTERPRISE' ? '企业用户名 / 企业邮箱' : '用户名 / 邮箱'"
                autocomplete="username"
                type="text"
              />
            </div>
          </label>

          <label class="block">
            <span class="sr-only">密码</span>
            <div class="group relative">
              <div class="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3 text-outline transition-colors group-focus-within:text-primary">
                <LockKeyhole class="h-5 w-5" />
              </div>
              <input
                v-model="form.password"
                class="block h-11 w-full rounded-md border border-outline-variant bg-white py-2.5 pr-10 pl-10 text-base text-on-surface outline-none transition-all placeholder:text-outline focus:border-primary focus:ring-2 focus:ring-primary/40"
                placeholder="密码"
                autocomplete="current-password"
                :type="showPassword ? 'text' : 'password'"
              />
              <button
                type="button"
                class="absolute inset-y-0 right-0 flex items-center pr-3 text-outline transition-colors hover:text-on-surface"
                aria-label="切换密码可见性"
                @click="showPassword = !showPassword"
              >
                <EyeOff v-if="showPassword" class="h-5 w-5" />
                <Eye v-else class="h-5 w-5" />
              </button>
            </div>
          </label>

          <div class="flex items-center justify-between pt-1">
            <label class="flex items-center text-sm text-on-surface-variant">
              <input v-model="remember" class="h-4 w-4 rounded border-outline-variant text-primary focus:ring-primary" type="checkbox" />
              <span class="ml-2">记住我</span>
            </label>
            <RouterLink class="text-sm font-medium text-primary transition-colors hover:text-primary-container" to="/forgot-password">忘记密码?</RouterLink>
          </div>

          <p v-if="error" class="rounded-md bg-status-error/10 px-3 py-2 text-sm text-status-error">{{ error }}</p>

          <button
            type="submit"
            class="flex h-11 w-full items-center justify-center gap-2 rounded-md bg-primary px-4 py-2.5 text-xs font-semibold tracking-[0.05em] text-white transition-all hover:bg-primary/90 focus:outline-none focus:ring-2 focus:ring-primary focus:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-70"
            :disabled="loading"
          >
            {{ loading ? '正在登录...' : '立即登录' }}
          </button>
        </form>

        <div class="mt-8 flex flex-col items-center gap-4">
          <div class="flex items-center gap-4 text-sm">
            <RouterLink class="font-semibold text-primary hover:underline" to="/register">还没有账号？ 立即注册</RouterLink>
            <span class="text-xs text-outline-variant">|</span>
            <RouterLink class="text-on-surface-variant transition-colors hover:text-on-surface" to="/admin-login">管理员入口</RouterLink>
          </div>
          <p class="mt-4 text-center text-xs leading-5 text-on-surface-variant">
            登录即代表您同意我们的
            <button class="text-primary hover:underline" type="button" @click="infoDialog = 'terms'">服务条款</button>
            和
            <button class="text-primary hover:underline" type="button" @click="infoDialog = 'privacy'">隐私政策</button>。
          </p>
        </div>
      </div>
    </main>
    <AuthInfoDialog v-if="infoDialog" :open="Boolean(infoDialog)" :type="infoDialog" @close="infoDialog = ''" />
  </div>
</template>

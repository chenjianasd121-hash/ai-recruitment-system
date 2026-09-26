<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Building2, Eye, EyeOff, LockKeyhole, Mail, Network, UserRound } from 'lucide-vue-next'
import { authApi } from '@/services/api/authApi'
import type { RegisterPayload } from '@/types/auth'
import loginGraphBg from '@/assets/auth/login-graph-bg.jpg'
import AuthInfoDialog from '@/components/auth/AuthInfoDialog.vue'

const router = useRouter()
const loading = ref(false)
const error = ref('')
const success = ref('')
const showPassword = ref(false)
const showConfirmPassword = ref(false)
const infoDialog = ref<'terms' | 'privacy' | 'security' | 'support' | ''>('')
const form = reactive({
  username: '',
  email: '',
  password: '',
  confirmPassword: '',
  userRole: 'PERSONAL' as RegisterPayload['userRole'],
  enterpriseName: ''
})

const roles: Array<{ label: string; value: RegisterPayload['userRole']; icon: 'personal' | 'enterprise' }> = [
  { label: '个人用户', value: 'PERSONAL', icon: 'personal' },
  { label: '企业用户', value: 'ENTERPRISE', icon: 'enterprise' }
]

function validate() {
  if (!form.username.trim()) return '请输入用户名'
  if (!form.email.trim()) return '请输入工作邮箱'
  if (!/^\S+@\S+\.\S+$/.test(form.email.trim())) return '请输入有效邮箱'
  if (!form.password) return '请输入密码'
  if (form.password.length < 8) return '密码长度至少为 8 位'
  if (form.password !== form.confirmPassword) return '两次输入的密码不一致'
  if (form.userRole === 'ENTERPRISE' && !form.enterpriseName.trim()) return '请输入企业名称'
  return ''
}

async function submit() {
  error.value = validate()
  success.value = ''
  if (error.value) return

  loading.value = true
  try {
    const payload: RegisterPayload = {
      username: form.username.trim(),
      email: form.email.trim(),
      password: form.password,
      userRole: form.userRole,
      ...(form.userRole === 'ENTERPRISE'
        ? { enterpriseName: form.enterpriseName.trim(), displayName: form.enterpriseName.trim() }
        : {})
    }
    const registered = await authApi.register(payload)
    if (form.userRole === 'PERSONAL') {
      localStorage.setItem('tg_personal_onboarding_pending', String(registered.userId))
      success.value = '账号创建成功，请登录后继续完善个人资料'
    } else {
      success.value = '账号创建成功，即将返回登录页'
    }
    window.setTimeout(() => router.push('/login'), 700)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '注册失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="fixed z-50 flex min-h-screen overflow-hidden bg-[#020617] font-sans" style="inset: 0; width: 100vw; height: 100vh;">
    <section class="relative hidden w-[60%] flex-col justify-between overflow-hidden px-12 py-11 text-white lg:flex">
      <div class="absolute inset-0 bg-gradient-to-br from-[#0f172a] to-[#020617] opacity-90" />
      <div class="absolute inset-0 bg-cover bg-center opacity-80 mix-blend-screen" :style="{ backgroundImage: `url(${loginGraphBg})` }" />
      <div class="absolute inset-0 bg-[linear-gradient(90deg,rgba(2,6,23,0.16),rgba(2,6,23,0.58)),radial-gradient(circle_at_24%_12%,rgba(59,130,246,0.30),transparent_30%)]" />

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
          <h2 class="font-headline text-[32px] font-bold leading-10 tracking-[-0.01em] text-on-surface">创建账号</h2>
          <p class="mt-2 text-sm text-on-surface-variant">请选择角色</p>
        </div>

        <div class="mb-8 flex rounded-lg border border-outline-variant/30 bg-surface-container-low p-1">
          <button
            v-for="role in roles"
            :key="role.value"
            type="button"
            class="flex flex-1 items-center justify-center gap-2 rounded-md px-4 py-2 text-xs font-semibold tracking-[0.05em] transition-all"
            :class="form.userRole === role.value ? 'bg-white text-primary shadow-[0_1px_3px_rgba(0,0,0,0.12)]' : 'text-on-surface-variant hover:bg-surface-container-high/50 hover:text-on-surface'"
            @click="form.userRole = role.value"
          >
            <UserRound v-if="role.icon === 'personal'" class="h-[18px] w-[18px]" />
            <Building2 v-else class="h-[18px] w-[18px]" />
            {{ role.label }}
          </button>
        </div>

        <form class="space-y-6" @submit.prevent="submit">
          <label class="block">
            <span class="sr-only">用户名</span>
            <div class="group relative">
              <div class="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3 text-outline-variant transition-colors group-focus-within:text-primary">
                <UserRound class="h-5 w-5" />
              </div>
              <input v-model="form.username" class="block h-11 w-full rounded-md border border-outline-variant bg-white py-2.5 pr-3 pl-10 text-base text-on-surface outline-none transition-all placeholder:text-outline-variant focus:border-primary focus:ring-2 focus:ring-primary/20" placeholder="请输入用户名" type="text" autocomplete="username" />
            </div>
          </label>

          <label v-if="form.userRole === 'ENTERPRISE'" class="block">
            <span class="sr-only">企业名称</span>
            <div class="group relative">
              <div class="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3 text-outline-variant transition-colors group-focus-within:text-primary">
                <Building2 class="h-5 w-5" />
              </div>
              <input v-model="form.enterpriseName" class="block h-11 w-full rounded-md border border-outline-variant bg-white py-2.5 pr-3 pl-10 text-base text-on-surface outline-none transition-all placeholder:text-outline-variant focus:border-primary focus:ring-2 focus:ring-primary/20" placeholder="企业名称" type="text" />
            </div>
          </label>

          <label class="block">
            <span class="sr-only">工作邮箱</span>
            <div class="group relative">
              <div class="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3 text-outline-variant transition-colors group-focus-within:text-primary">
                <Mail class="h-5 w-5" />
              </div>
              <input v-model="form.email" class="block h-11 w-full rounded-md border border-outline-variant bg-white py-2.5 pr-3 pl-10 text-base text-on-surface outline-none transition-all placeholder:text-outline-variant focus:border-primary focus:ring-2 focus:ring-primary/20" placeholder="工作邮箱" type="email" autocomplete="email" />
            </div>
          </label>

          <label class="block">
            <span class="sr-only">密码</span>
            <div class="group relative">
              <div class="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3 text-outline-variant transition-colors group-focus-within:text-primary">
                <LockKeyhole class="h-5 w-5" />
              </div>
              <input v-model="form.password" class="block h-11 w-full rounded-md border border-outline-variant bg-white py-2.5 pr-10 pl-10 text-base text-on-surface outline-none transition-all placeholder:text-outline-variant focus:border-primary focus:ring-2 focus:ring-primary/20" placeholder="密码" :type="showPassword ? 'text' : 'password'" autocomplete="new-password" />
              <button type="button" class="absolute inset-y-0 right-0 flex items-center pr-3 text-outline-variant transition-colors hover:text-on-surface" aria-label="切换密码可见性" @click="showPassword = !showPassword">
                <EyeOff v-if="showPassword" class="h-5 w-5" />
                <Eye v-else class="h-5 w-5" />
              </button>
            </div>
          </label>

          <label class="block">
            <span class="sr-only">确认密码</span>
            <div class="group relative">
              <div class="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3 text-outline-variant transition-colors group-focus-within:text-primary">
                <LockKeyhole class="h-5 w-5" />
              </div>
              <input v-model="form.confirmPassword" class="block h-11 w-full rounded-md border border-outline-variant bg-white py-2.5 pr-10 pl-10 text-base text-on-surface outline-none transition-all placeholder:text-outline-variant focus:border-primary focus:ring-2 focus:ring-primary/20" placeholder="确认密码" :type="showConfirmPassword ? 'text' : 'password'" autocomplete="new-password" />
              <button type="button" class="absolute inset-y-0 right-0 flex items-center pr-3 text-outline-variant transition-colors hover:text-on-surface" aria-label="切换确认密码可见性" @click="showConfirmPassword = !showConfirmPassword">
                <EyeOff v-if="showConfirmPassword" class="h-5 w-5" />
                <Eye v-else class="h-5 w-5" />
              </button>
            </div>
            <p class="mt-2 text-sm text-on-surface-variant">密码长度至少为 8 位。</p>
          </label>

          <p v-if="error" class="rounded-md bg-status-error/10 px-3 py-2 text-sm text-status-error">{{ error }}</p>
          <p v-if="success" class="rounded-md bg-status-success/10 px-3 py-2 text-sm text-status-success">{{ success }}</p>

          <button type="submit" class="flex h-11 w-full items-center justify-center rounded-md bg-primary px-4 py-2.5 text-xs font-semibold tracking-[0.05em] text-white transition-all hover:bg-primary/90 focus:outline-none focus:ring-2 focus:ring-primary focus:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-70" :disabled="loading">
            {{ loading ? '正在创建...' : '创建账号' }}
          </button>
        </form>

        <div class="mt-8 flex flex-col items-center gap-4">
          <div class="flex items-center gap-4 text-sm">
            <RouterLink class="font-semibold text-primary hover:underline" to="/login">已有账号？立即登录</RouterLink>
            <span class="text-xs text-outline-variant">|</span>
            <RouterLink class="text-on-surface-variant transition-colors hover:text-on-surface" to="/admin-login">管理员入口</RouterLink>
          </div>
          <div class="my-2 w-full border-t border-outline-variant/30" />
          <p class="text-center text-sm leading-5 text-on-surface-variant">
            注册即代表您同意我们的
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

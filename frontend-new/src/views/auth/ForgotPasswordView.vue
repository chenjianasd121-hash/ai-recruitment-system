<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ArrowLeft, Mail, Network, Send } from 'lucide-vue-next'
import loginGraphBg from '@/assets/auth/login-graph-bg.jpg'
import AuthInfoDialog from '@/components/auth/AuthInfoDialog.vue'

const loading = ref(false)
const error = ref('')
const notice = ref('')
const infoDialog = ref<'terms' | 'privacy' | 'security' | 'support' | ''>('')
const form = reactive({ email: '' })

function submit() {
  error.value = ''
  notice.value = ''
  const email = form.email.trim()
  if (!email) {
    error.value = '请输入注册邮箱'
    return
  }
  if (!/^\S+@\S+\.\S+$/.test(email)) {
    error.value = '请输入有效邮箱'
    return
  }
  loading.value = true
  window.setTimeout(() => {
    loading.value = false
    notice.value = '重置链接发送功能待后端接口接入，请联系管理员处理。'
  }, 300)
}
</script>

<template>
  <div class="fixed z-50 flex min-h-screen overflow-hidden bg-[#020617] font-sans" style="inset: 0; width: 100vw; height: 100vh;">
    <section class="relative hidden w-[60%] flex-col justify-between overflow-hidden px-12 py-11 text-white lg:flex">
      <div class="absolute inset-0 bg-gradient-to-br from-[#0f172a] to-[#020617] opacity-90" />
      <div class="absolute inset-0 bg-cover bg-center opacity-80 mix-blend-screen" :style="{ backgroundImage: `url(${loginGraphBg})` }" />
      <div class="absolute inset-0 bg-[linear-gradient(90deg,rgba(2,6,23,0.16),rgba(2,6,23,0.56)),radial-gradient(circle_at_24%_12%,rgba(59,130,246,0.30),transparent_30%)]" />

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
        <div class="mb-10">
          <h2 class="font-headline text-[32px] font-bold leading-10 tracking-[-0.01em] text-on-surface">找回密码</h2>
          <p class="mt-3 text-base leading-relaxed text-on-surface-variant">请输入您的注册邮箱，我们将向您发送重置链接。</p>
        </div>

        <form class="space-y-6" @submit.prevent="submit">
          <label class="block">
            <span class="mb-2 block text-sm font-medium text-on-surface-variant">注册邮箱</span>
            <div class="group relative">
              <div class="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3.5 text-outline transition-colors group-focus-within:text-primary">
                <Mail class="h-5 w-5" />
              </div>
              <input
                v-model="form.email"
                class="block h-12 w-full rounded-lg border border-outline-variant bg-white py-3 pr-4 pl-11 text-base text-on-surface outline-none transition-all placeholder:text-outline-variant/60 focus:border-primary focus:ring-2 focus:ring-primary/20"
                placeholder="example@domain.com"
                autocomplete="email"
                type="email"
              />
            </div>
          </label>

          <p v-if="error" class="rounded-md bg-status-error/10 px-3 py-2 text-sm text-status-error">{{ error }}</p>
          <p v-if="notice" class="rounded-md bg-status-info/10 px-3 py-2 text-sm text-status-info">{{ notice }}</p>

          <button type="submit" class="flex h-12 w-full items-center justify-center gap-2 rounded-lg bg-primary-container px-4 py-3 text-xs font-semibold tracking-[0.05em] text-white shadow-sm transition-all hover:opacity-95 focus:outline-none focus:ring-2 focus:ring-primary-container focus:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-70" :disabled="loading">
            {{ loading ? '正在处理...' : '发送重置链接' }}
            <Send class="h-[18px] w-[18px]" />
          </button>
        </form>

        <div class="mt-8 text-center">
          <RouterLink class="inline-flex items-center gap-1.5 text-sm font-medium text-primary transition-colors hover:text-primary-container" to="/login">
            <ArrowLeft class="h-[18px] w-[18px]" />
            返回登录
          </RouterLink>
        </div>

        <div class="mt-16 text-center">
          <p class="text-xs leading-relaxed text-on-surface-variant">
            继续操作即代表您同意我们的
            <button class="font-medium text-primary hover:underline" type="button" @click="infoDialog = 'terms'">服务条款</button>
            和
            <button class="font-medium text-primary hover:underline" type="button" @click="infoDialog = 'privacy'">隐私政策</button>。
          </p>
        </div>
      </div>
    </main>
    <AuthInfoDialog v-if="infoDialog" :open="Boolean(infoDialog)" :type="infoDialog" @close="infoDialog = ''" />
  </div>
</template>

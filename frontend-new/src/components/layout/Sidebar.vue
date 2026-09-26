<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import {
  Activity,
  BarChart3,
  BriefcaseBusiness,
  Building2,
  Cpu,
  FileText,
  HelpCircle,
  Home,
  LayoutDashboard,
  LogOut,
  MessageSquare,
  Network,
  Search,
  Send,
  Shield,
  ShieldCheck,
  Sparkles,
  Users,
  Workflow
} from 'lucide-vue-next'
import type { Component } from 'vue'

interface NavItem {
  label: string
  to: string
  icon: Component
}

const props = defineProps<{ role: 'PERSONAL' | 'ENTERPRISE' | 'ADMIN' }>()
const emit = defineEmits<{ logout: [] }>()
const route = useRoute()
const helpOpen = ref(false)
const logoutOpen = ref(false)

const navItems = computed<NavItem[]>(() => {
  if (props.role === 'PERSONAL') {
    return [
      { label: '个人工作台', to: '/personal/dashboard', icon: LayoutDashboard },
      { label: '简历中心', to: '/personal/resume', icon: FileText },
      { label: '个人能力图谱', to: '/personal/competencies', icon: Network },
      { label: 'AI 岗位推荐', to: '/personal/recommendations', icon: Sparkles },
      { label: '消息中心', to: '/personal/messages', icon: MessageSquare },
      { label: '投递记录', to: '/personal/submissions', icon: Send },
      { label: '个人中心', to: '/personal/profile', icon: Users }
    ]
  }
  if (props.role === 'ENTERPRISE') {
    return [
      { label: '企业工作台', to: '/enterprise/dashboard', icon: LayoutDashboard },
      { label: '职位管理', to: '/enterprise/positions', icon: BriefcaseBusiness },
      { label: '职位能力图谱', to: '/enterprise/skills-map', icon: Sparkles },
      { label: '候选人推荐', to: '/enterprise/recommendations', icon: Users },
      { label: '消息中心', to: '/enterprise/messages', icon: MessageSquare },
      { label: '投递处理', to: '/enterprise/delivery', icon: Workflow },
      { label: '企业资料', to: '/enterprise/company', icon: Building2 }
    ]
  }
  return [
    { label: '首页', to: '/admin/home', icon: Home },
    { label: 'AI 解析任务', to: '/admin/tasks', icon: BarChart3 },
    { label: '匹配溯源', to: '/admin/trace', icon: Search },
    { label: '用户管理', to: '/admin/users', icon: Users },
    { label: '企业审计', to: '/admin/audit', icon: ShieldCheck },
    { label: '简历库', to: '/admin/resume', icon: FileText },
    { label: '职位池', to: '/admin/jobs', icon: BriefcaseBusiness },
    { label: '安全日志', to: '/admin/security', icon: Shield },
    { label: '银河麒麟监控', to: '/admin/monitoring', icon: Activity },
    { label: 'AI 模型信息', to: '/admin/models', icon: Cpu }
  ]
})

function isActive(item: NavItem) {
  return route.path === item.to || route.path.startsWith(`${item.to}/`)
}

function confirmLogout() {
  logoutOpen.value = false
  emit('logout')
}
</script>

<template>
  <aside
    class="fixed inset-y-0 left-0 z-30 flex flex-col border-r border-gray-100 bg-white text-slate-900"
    :class="role === 'ADMIN' ? 'w-[210px]' : 'w-60'"
  >
    <div v-if="role === 'ADMIN'" class="px-6 py-10">
      <h1 class="font-headline text-xl font-extrabold tracking-tight text-primary">智能人岗匹配系统</h1>
      <p class="mt-1 text-[9px] font-semibold text-slate-500">智能人岗匹配系统</p>
    </div>
    <div v-else class="px-6 py-5">
      <p class="font-headline text-[20px] font-extrabold leading-7 text-[#0037b0]">智能人岗匹配系统</p>
    </div>

    <nav class="custom-scrollbar flex-1 space-y-1 overflow-y-auto py-1">
      <RouterLink
        v-for="item in navItems"
        :key="item.to"
        :to="item.to"
        class="flex items-center text-[14px] transition-colors"
        :class="role === 'ADMIN'
          ? (isActive(item) ? 'border-l-4 border-primary bg-[#ebf1ff] px-6 py-3.5 font-bold text-primary' : 'border-l-4 border-transparent px-6 py-3.5 font-medium text-slate-600 hover:bg-gray-50 hover:text-slate-950')
          : (isActive(item) ? 'border-r-4 border-[#0037b0] bg-[#eff4ff] px-6 py-3 font-bold text-[#0037b0]' : 'border-r-4 border-transparent px-6 py-3 font-medium text-[#434655] hover:bg-[#eff4ff] hover:text-[#121c2a]')"
      >
        <component :is="item.icon" class="mr-3 h-5 w-5" />
        <span>{{ item.label }}</span>
      </RouterLink>
    </nav>

    <div v-if="role === 'ADMIN'" class="border-t border-gray-100 py-3">
      <button class="flex w-full items-center px-6 py-3 text-left text-[13px] font-medium text-slate-700 transition hover:bg-gray-50 hover:text-primary" @click="helpOpen = true">
        <HelpCircle class="mr-3 h-4 w-4" />
        帮助中心
      </button>
      <button class="flex w-full items-center px-6 py-3 text-left text-[13px] font-medium text-red-500 transition hover:bg-red-50" @click="logoutOpen = true">
        <LogOut class="mr-3 h-4 w-4" />
        退出登录
      </button>
    </div>
    <div v-else class="mt-auto border-t border-[#c4c5d7]/30 py-4">
      <button class="flex w-full items-center px-6 py-3 text-left text-[14px] font-medium text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#121c2a]" @click="helpOpen = true">
        <HelpCircle class="mr-3 h-5 w-5" />
        帮助中心
      </button>
      <button class="flex w-full items-center px-6 py-3 text-left text-[14px] font-medium text-red-500 transition hover:bg-red-50" @click="logoutOpen = true">
        <LogOut class="mr-3 h-5 w-5" />
        退出登录
      </button>
    </div>

    <Teleport to="body">
      <div v-if="helpOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-black/35 p-4" @click.self="helpOpen = false">
        <div class="w-full max-w-sm rounded-lg border border-gray-100 bg-white p-6 text-center shadow-2xl">
          <HelpCircle class="mx-auto mb-4 h-8 w-8 text-primary" />
          <h2 class="text-base font-bold text-slate-950">帮助中心</h2>
          <p class="mt-3 text-sm font-medium text-slate-600">联系管理员</p>
          <button class="mt-6 w-full rounded-lg bg-primary px-4 py-2 text-sm font-bold text-white transition hover:bg-primary-container" @click="helpOpen = false">知道了</button>
        </div>
      </div>

      <div v-if="logoutOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-black/35 p-4" @click.self="logoutOpen = false">
        <div class="w-full max-w-sm rounded-lg border border-gray-100 bg-white p-6 shadow-2xl">
          <LogOut class="mb-4 h-8 w-8 text-red-500" />
          <h2 class="text-base font-bold text-slate-950">确认退出登录</h2>
          <p class="mt-2 text-sm text-slate-500">退出后需要重新登录才能继续访问系统。</p>
          <div class="mt-6 flex justify-end gap-3">
            <button class="rounded-lg border border-gray-200 px-4 py-2 text-sm font-semibold text-slate-600 transition hover:bg-gray-50" @click="logoutOpen = false">取消</button>
            <button class="rounded-lg bg-red-500 px-4 py-2 text-sm font-bold text-white transition hover:bg-red-600" @click="confirmLogout">退出登录</button>
          </div>
        </div>
      </div>
    </Teleport>
  </aside>
</template>

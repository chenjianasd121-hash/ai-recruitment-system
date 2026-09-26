<script setup lang="ts">
import { reactive, ref } from 'vue'
import { Bell, Database, RefreshCw, Save, Settings2, Shield } from 'lucide-vue-next'

const SETTINGS_KEY = 'tg_admin_settings'

const defaults = {
  systemName: '智能人岗匹配系统',
  adminDisplayName: '平台管理员',
  supportOwner: '系统管理员',
  supportEmail: '',
  sessionMinutes: 120,
  passwordMinLength: 8,
  failedLoginLimit: 5,
  lockMinutes: 30,
  notifyInApp: true,
  notifyAiFailures: true,
  notifyAuditRisk: true,
  logRetentionDays: 180,
  backupRetentionDays: 30,
  autoBackup: false
}

const form = reactive({ ...defaults })
const savedTip = ref('')

function loadSettings() {
  try {
    Object.assign(form, defaults, JSON.parse(localStorage.getItem(SETTINGS_KEY) || '{}'))
  } catch {
    Object.assign(form, defaults)
  }
}

function saveSettings() {
  localStorage.setItem(SETTINGS_KEY, JSON.stringify(form))
  savedTip.value = '设置已保存'
  window.setTimeout(() => {
    savedTip.value = ''
  }, 1800)
}

function resetSettings() {
  Object.assign(form, defaults)
  saveSettings()
}

loadSettings()
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto w-full max-w-[1280px] flex-1 space-y-6 p-8">
      <div class="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h2 class="font-headline text-3xl font-extrabold text-slate-950">系统设置</h2>
          <p class="mt-1 text-sm text-slate-500">后台基础配置</p>
        </div>
        <div class="flex items-center gap-3">
          <span v-if="savedTip" class="rounded-full bg-emerald-50 px-3 py-1 text-xs font-bold text-emerald-600">{{ savedTip }}</span>
          <button class="inline-flex items-center rounded-lg border border-gray-200 bg-white px-4 py-2 text-sm font-semibold text-slate-600 transition hover:bg-gray-50" @click="resetSettings">
            <RefreshCw class="mr-2 h-4 w-4" />恢复默认
          </button>
          <button class="inline-flex items-center rounded-lg bg-primary px-5 py-2 text-sm font-bold text-white transition hover:bg-primary-container" @click="saveSettings">
            <Save class="mr-2 h-4 w-4" />保存设置
          </button>
        </div>
      </div>

      <div class="grid grid-cols-1 gap-6 xl:grid-cols-2">
        <section class="rounded-lg border border-gray-100 bg-white p-6 shadow-sm">
          <h3 class="mb-5 flex items-center font-bold text-slate-950"><Settings2 class="mr-2 h-5 w-5 text-primary" />平台信息</h3>
          <div class="grid gap-4 sm:grid-cols-2">
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">系统名称</span>
              <input v-model.trim="form.systemName" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">管理员显示名</span>
              <input v-model.trim="form.adminDisplayName" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">运维联系人</span>
              <input v-model.trim="form.supportOwner" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">支持邮箱</span>
              <input v-model.trim="form.supportEmail" type="email" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
          </div>
        </section>

        <section class="rounded-lg border border-gray-100 bg-white p-6 shadow-sm">
          <h3 class="mb-5 flex items-center font-bold text-slate-950"><Shield class="mr-2 h-5 w-5 text-primary" />安全策略</h3>
          <div class="grid gap-4 sm:grid-cols-2">
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">会话有效期（分钟）</span>
              <input v-model.number="form.sessionMinutes" min="15" type="number" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">密码最小长度</span>
              <input v-model.number="form.passwordMinLength" min="6" type="number" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">失败登录次数</span>
              <input v-model.number="form.failedLoginLimit" min="3" type="number" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">锁定时长（分钟）</span>
              <input v-model.number="form.lockMinutes" min="5" type="number" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
          </div>
        </section>

        <section class="rounded-lg border border-gray-100 bg-white p-6 shadow-sm">
          <h3 class="mb-5 flex items-center font-bold text-slate-950"><Bell class="mr-2 h-5 w-5 text-primary" />通知策略</h3>
          <div class="space-y-3">
            <label class="flex items-center justify-between rounded-lg border border-gray-100 px-4 py-3">
              <span class="text-sm font-semibold text-slate-700">站内提醒</span>
              <input v-model="form.notifyInApp" type="checkbox" class="h-5 w-5 accent-primary" />
            </label>
            <label class="flex items-center justify-between rounded-lg border border-gray-100 px-4 py-3">
              <span class="text-sm font-semibold text-slate-700">AI 任务异常提醒</span>
              <input v-model="form.notifyAiFailures" type="checkbox" class="h-5 w-5 accent-primary" />
            </label>
            <label class="flex items-center justify-between rounded-lg border border-gray-100 px-4 py-3">
              <span class="text-sm font-semibold text-slate-700">企业审计风险提醒</span>
              <input v-model="form.notifyAuditRisk" type="checkbox" class="h-5 w-5 accent-primary" />
            </label>
          </div>
        </section>

        <section class="rounded-lg border border-gray-100 bg-white p-6 shadow-sm">
          <h3 class="mb-5 flex items-center font-bold text-slate-950"><Database class="mr-2 h-5 w-5 text-primary" />数据维护</h3>
          <div class="grid gap-4 sm:grid-cols-2">
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">日志保留天数</span>
              <input v-model.number="form.logRetentionDays" min="30" type="number" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
            <label class="space-y-2">
              <span class="text-xs font-bold text-slate-500">备份保留天数</span>
              <input v-model.number="form.backupRetentionDays" min="7" type="number" class="w-full rounded-lg border border-gray-200 px-3 py-2 text-sm focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/10" />
            </label>
          </div>
          <label class="mt-4 flex items-center justify-between rounded-lg border border-gray-100 px-4 py-3">
            <span class="text-sm font-semibold text-slate-700">自动备份</span>
            <input v-model="form.autoBackup" type="checkbox" class="h-5 w-5 accent-primary" />
          </label>
        </section>
      </div>
    </div>
  </div>
</template>

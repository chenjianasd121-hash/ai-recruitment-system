<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { AlertTriangle, Boxes, CheckCircle2, FileText, RefreshCw, Sparkles, Zap } from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'

type ModelConfig = Record<string, any>

const emptyConfig: ModelConfig = {
  summary: [],
  engines: [],
  currentModels: {},
  service: {},
  stats: {}
}

const config = ref<ModelConfig>({ ...emptyConfig })
const loading = ref(false)
const error = ref('')

const engineIcon = [FileText, Sparkles]

const modelRows = computed(() => [
  { label: '文档解析模型', value: config.value.currentModels?.documentParseModel || '-' },
  { label: '匹配解释模型', value: config.value.currentModels?.matchExplanationModel || '-' }
])

const displayedEngines = computed(() => config.value.engines.filter(
  (engine: ModelConfig) => !['rag-qa', 'embedding'].includes(engine.key)
))

const statusRows = computed(() => [
  { label: 'FastAPI 服务状态', value: config.value.service?.status || '-' },
  { label: 'DashScope Key', value: config.value.service?.dashScopeKeyConfigured ? '已配置' : '未配置' },
  { label: '当前模型', value: config.value.currentModels?.documentParseModel || config.value.service?.qwenModel || '-' },
  { label: '最近一次调用', value: config.value.stats?.lastCallStatus || config.value.stats?.latestTaskStatus || '-' },
  { label: '平均响应时间', value: config.value.stats?.averageResponseSeconds == null ? '暂无' : `${config.value.stats.averageResponseSeconds} 秒` },
  { label: '今日调用次数', value: config.value.stats?.todayCallCount || config.value.stats?.todayParseTaskCount || 0 }
])

const serviceOk = computed(() => config.value.service?.available === true)

async function loadConfig() {
  loading.value = true
  error.value = ''
  try {
    config.value = { ...emptyConfig, ...(await adminApi.modelConfigs() as ModelConfig) }
  } catch {
    error.value = '请求失败'
    config.value = { ...emptyConfig }
  } finally {
    loading.value = false
  }
}

onMounted(loadConfig)
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto w-full max-w-[1440px] flex-1 space-y-8 p-8">
      <div class="flex flex-wrap items-end justify-between gap-4">
        <div class="space-y-1">
          <h2 class="font-headline text-3xl font-extrabold text-slate-950">AI 模型状态</h2>
          <p class="text-sm text-slate-500">查看当前模型、服务健康和运行期调用状态</p>
        </div>
        <button class="flex items-center rounded-lg border border-gray-200 px-4 py-2 text-sm font-medium text-slate-600 transition hover:bg-gray-100 disabled:cursor-not-allowed disabled:opacity-60" :disabled="loading" @click="loadConfig">
          <RefreshCw class="mr-2 h-4 w-4" />刷新
        </button>
      </div>

      <div v-if="error" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-sm font-semibold text-[#ba1a1a]">请求失败</div>
      <div v-if="loading" class="rounded-lg border border-gray-100 bg-white p-10 text-center text-sm font-semibold text-slate-500 shadow-sm">加载中...</div>

      <template v-else-if="!error">
        <div class="grid grid-cols-12 gap-6">
          <div v-for="card in config.summary" :key="card.title" class="col-span-12 rounded-lg border border-gray-100 bg-white p-6 shadow-sm md:col-span-4 xl:col-span-2">
            <div class="mb-4 flex items-start justify-between gap-3">
              <span class="text-sm font-medium text-slate-500">{{ card.title }}</span>
              <Zap class="h-5 w-5 shrink-0 text-primary" />
            </div>
            <div class="space-y-2">
              <div class="break-words text-2xl font-extrabold leading-8 text-slate-950">{{ card.value }}</div>
              <span class="inline-flex rounded-full bg-slate-100 px-2 py-0.5 text-xs font-bold text-slate-600">{{ card.caption }}</span>
            </div>
            <div class="mt-4 h-1.5 rounded-full bg-gray-100">
              <div class="h-full rounded-full bg-primary" :style="{ width: `${card.progress || 0}%` }" />
            </div>
          </div>
        </div>

        <div class="grid grid-cols-12 gap-6">
          <section class="col-span-12 rounded-lg border border-gray-100 bg-white p-6 shadow-sm lg:col-span-5">
            <div class="mb-5 flex items-center justify-between">
              <h3 class="font-bold text-slate-950">当前使用模型</h3>
              <span class="rounded-full bg-slate-100 px-3 py-1 text-xs font-bold text-slate-600">只读</span>
            </div>
            <div class="divide-y divide-gray-100">
              <div v-for="row in modelRows" :key="row.label" class="flex items-center justify-between gap-4 py-4">
                <span class="text-sm font-semibold text-slate-500">{{ row.label }}</span>
                <span class="text-right text-sm font-extrabold text-slate-950">{{ row.value }}</span>
              </div>
            </div>
          </section>

          <section class="col-span-12 rounded-lg border border-gray-100 bg-white p-6 shadow-sm lg:col-span-7">
            <div class="mb-5 flex items-center justify-between">
              <h3 class="font-bold text-slate-950">AI 服务状态</h3>
              <span :class="['inline-flex items-center rounded-full px-3 py-1 text-xs font-bold', serviceOk ? 'bg-emerald-50 text-emerald-700' : 'bg-amber-50 text-amber-700']">
                <CheckCircle2 v-if="serviceOk" class="mr-1.5 h-4 w-4" />
                <AlertTriangle v-else class="mr-1.5 h-4 w-4" />
                {{ serviceOk ? '正常' : '异常' }}
              </span>
            </div>
            <div class="grid grid-cols-1 gap-4 md:grid-cols-3">
              <div v-for="row in statusRows" :key="row.label" class="rounded-lg border border-gray-100 bg-slate-50 p-4">
                <p class="text-xs font-semibold text-slate-500">{{ row.label }}</p>
                <p class="mt-2 break-words text-lg font-extrabold text-slate-950">{{ row.value }}</p>
              </div>
            </div>
          </section>
        </div>

        <div class="grid grid-cols-12 gap-6">
          <div v-for="(engine, index) in displayedEngines" :key="engine.key || engine.title" class="col-span-12 flex flex-col overflow-hidden rounded-lg border border-gray-100 bg-white md:col-span-6">
            <div class="flex-1 p-6">
              <div class="mb-4 grid h-10 w-10 place-items-center rounded-lg bg-primary/10 text-primary">
                <component :is="engineIcon[index] || Boxes" class="h-5 w-5" />
              </div>
              <div class="mb-2 flex items-start justify-between gap-3">
                <h3 class="font-bold text-slate-950">{{ engine.title }}</h3>
                <span :class="['rounded-full px-2 py-0.5 text-xs font-bold', engine.enabled ? 'bg-emerald-50 text-emerald-700' : 'bg-slate-100 text-slate-500']">{{ engine.statusText }}</span>
              </div>
              <p class="mb-4 break-words text-xs font-bold text-primary">当前版本: {{ engine.version }}</p>
              <p class="text-sm leading-6 text-slate-600">{{ engine.desc }}</p>
            </div>
          </div>
        </div>

        <div class="flex flex-wrap items-center justify-between gap-4 rounded-lg bg-slate-950 px-6 py-4 text-xs font-medium text-white/60">
          <div class="flex flex-wrap items-center gap-6">
            <span>运行环境: <span class="text-white">银河麒麟 V10 SP3</span></span>
            <span>数据库: <span class="text-white">达梦 DM8</span></span>
            <span>AI 服务: <span class="text-white">{{ config.service?.serviceUrl || '-' }}</span></span>
          </div>
          <div :class="['flex items-center', serviceOk ? 'text-emerald-400' : 'text-amber-300']">
            <span :class="['mr-2 h-2 w-2 rounded-full', serviceOk ? 'bg-emerald-400' : 'bg-amber-300']" />{{ serviceOk ? '系统运行正常' : '请求失败' }}
          </div>
        </div>
      </template>
    </div>
  </div>
</template>

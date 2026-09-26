<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElDialog } from 'element-plus'
import 'element-plus/es/components/dialog/style/css'
import { Building2, Info, LoaderCircle, Network, Pencil, RefreshCw, Save, Sparkles, X } from 'lucide-vue-next'
import { enterpriseApi } from '@/services/api/enterpriseApi'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'

type Profile = Record<string, any>

const profile = ref<Profile | null>(null)
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const actionError = ref('')
const message = ref('')
const editing = ref(false)
const polishDialogVisible = ref(false)
const polishText = ref('')
const polishParsing = ref(false)
const polishError = ref('')
const polishProgress = ref(0)
const dnaScoresDraft = ref<unknown | null>(null)
const brandStorySourceDraft = ref('')
let polishProgressTimer: number | null = null
let polishAbortController: AbortController | null = null

const form = reactive({
  enterpriseName: '',
  industry: '',
  city: '',
  scale: '',
  creditCode: '',
  contactName: '',
  contactPhone: '',
  contactEmail: '',
  description: '',
  tagsText: ''
})

const dnaLabelMap: Record<string, string> = {
  innovation: '创新驱动',
  techGeek: '技术极客',
  agile: '敏捷开发',
  pressure: '抗压能力',
  flat: '扁平管理',
  collaboration: '高效协同',
  execution: '结果导向',
  stability: '稳定交付',
  growth: '成长潜力'
}

const displayName = computed(() => profile.value?.enterpriseName || '企业资料')
const brandStory = computed(() => profile.value?.description || profile.value?.brandStory || profile.value?.story || '企业品牌故事暂未填写。')
const tags = computed(() => parseTags(profile.value?.tags, profile.value?.tagsJson))
const activeDnaScores = computed(() => editing.value && dnaScoresDraft.value ? dnaScoresDraft.value : profile.value?.dnaScores)
const activeDnaScoresJson = computed(() => editing.value && dnaScoresDraft.value ? undefined : profile.value?.dnaScoresJson)
const dna = computed(() => parseDna(activeDnaScores.value, activeDnaScoresJson.value))
const hasDna = computed(() => Boolean(dna.value?.values.length))
const dnaDraftActive = computed(() => editing.value && Boolean(dnaScoresDraft.value))
const radarPoints = computed(() => dna.value ? dna.value.values.map((value, index) => pointAt(index, dna.value!.values.length, value / 100)) : [])
const radarPolygon = computed(() => radarPoints.value.map((point) => `${point.x},${point.y}`).join(' '))
const radarGrid = computed(() => {
  const count = dna.value?.values.length || 5
  return [1, 0.75, 0.5, 0.25].map((scale) => Array.from({ length: count }, (_, index) => {
    const point = pointAt(index, count, scale)
    return `${point.x},${point.y}`
  }).join(' '))
})
const labelPoints = computed(() => (dna.value?.labels || []).map((label, index) => ({ ...pointAt(index, dna.value!.labels.length, 1.18), label })))
const dnaTags = computed(() => dna.value?.tags.length ? dna.value.tags : editing.value ? splitTags(form.tagsText) : tags.value)
const canParsePolishText = computed(() => polishText.value.trim().length > 0 && !polishParsing.value)
const showPolishProgress = computed(() => polishParsing.value || polishProgress.value > 0 || Boolean(polishError.value))
const polishStatusProgress = computed(() => {
  if (polishError.value) return 100
  if (polishParsing.value) return Math.max(polishProgress.value, 8)
  return polishProgress.value
})
const polishProgressTitle = computed(() => {
  if (polishError.value) return '生成失败'
  if (polishStatusProgress.value >= 100) return '生成完成'
  if (polishParsing.value) return 'AI 正在润色企业资料'
  return '生成进度'
})
const polishProgressHint = computed(() => {
  if (polishError.value) return '请求失败'
  if (polishStatusProgress.value >= 100) return '已填充到企业资料表单'
  if (polishParsing.value) return '正在识别企业字段、润色品牌故事并生成组织基因草稿，通常需要 20-60 秒'
  return '等待开始生成'
})

onMounted(() => {
  loadProfile()
  window.addEventListener('tg-enterprise-profile-updated', handleEnterpriseProfileUpdated)
})

onBeforeUnmount(() => {
  window.removeEventListener('tg-enterprise-profile-updated', handleEnterpriseProfileUpdated)
  polishAbortController?.abort()
  polishAbortController = null
  stopPolishProgressTimer()
})

function handleEnterpriseProfileUpdated(event: Event) {
  const detail = (event as CustomEvent<Profile>).detail || {}
  const nextProfile = { ...(profile.value || {}), ...detail }
  profile.value = nextProfile
  if (!editing.value) syncForm(nextProfile)
}

async function loadProfile() {
  loading.value = true
  error.value = ''
  actionError.value = ''
  message.value = ''
  try {
    const data = await enterpriseApi.getProfile() as Profile
    profile.value = data
    syncForm(data)
    resetDraftProfileExtras()
  } catch {
    profile.value = null
    error.value = '请求失败'
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
  saving.value = true
  actionError.value = ''
  message.value = ''
  try {
    const payload: Record<string, unknown> = {
      enterpriseName: form.enterpriseName,
      industry: form.industry,
      city: form.city,
      scale: form.scale,
      creditCode: form.creditCode,
      contactName: form.contactName,
      contactPhone: form.contactPhone,
      contactEmail: form.contactEmail,
      description: form.description,
      tags: splitTags(form.tagsText)
    }
    const dnaScores = dnaScoresDraft.value ?? profile.value?.dnaScores
    if (dnaScores != null) payload.dnaScores = dnaScores
    const brandStorySource = brandStorySourceDraft.value || profile.value?.brandStorySource
    if (brandStorySource) payload.brandStorySource = brandStorySource
    await enterpriseApi.updateProfile(payload)
    editing.value = false
    await loadProfile()
    message.value = '保存成功'
  } catch {
    actionError.value = '请求失败'
  } finally {
    saving.value = false
  }
}

function startEdit() {
  if (profile.value) syncForm(profile.value)
  editing.value = true
  actionError.value = ''
}

function cancelEdit() {
  if (profile.value) syncForm(profile.value)
  resetDraftProfileExtras()
  editing.value = false
  actionError.value = ''
}

function polishStory() {
  polishError.value = ''
  resetPolishProgress()
  polishText.value = buildPolishSeedText()
  polishDialogVisible.value = true
}

async function parsePolishText() {
  if (!canParsePolishText.value) return
  const controller = new AbortController()
  polishAbortController = controller
  polishParsing.value = true
  polishError.value = ''
  startPolishProgress()
  try {
    const parsed = await enterpriseApi.polishBrandStory({
      text: polishText.value.trim(),
      profile: buildDraftProfile()
    }, controller.signal) as Profile
    completePolishProgress()
    await delay(300)
    if (controller.signal.aborted) return
    const filledCount = applyPolishedProfile(parsed)
    polishDialogVisible.value = false
    message.value = filledCount > 0 ? 'AI 已填充到表单，确认无误后请保存' : '未识别到可填充字段'
  } catch {
    if (controller.signal.aborted) {
      polishError.value = ''
      resetPolishProgress()
      return
    }
    polishError.value = '请求失败'
    failPolishProgress()
  } finally {
    if (polishAbortController === controller) {
      polishAbortController = null
    }
    polishParsing.value = false
    stopPolishProgressTimer()
  }
}

function applyPolishedProfile(data: Profile) {
  let filledCount = 0
  const setText = (key: keyof typeof form, ...sourceKeys: string[]) => {
    const value = firstText(data, ...sourceKeys)
    if (!value) return
    ;(form as Record<string, string>)[key] = value
    filledCount += 1
  }

  setText('enterpriseName', 'enterpriseName', 'name')
  setText('industry', 'industry')
  setText('city', 'city')
  setText('scale', 'scale')
  setText('creditCode', 'creditCode', 'unifiedSocialCreditCode')
  setText('contactName', 'contactName')
  setText('contactPhone', 'contactPhone', 'phone')
  setText('contactEmail', 'contactEmail', 'email')
  setText('description', 'brandStory', 'description', 'story')

  const parsedTags = parseTags(data.tags, data.tagsJson)
  if (parsedTags.length) {
    form.tagsText = parsedTags.join('、')
    filledCount += 1
  }

  const parsedDnaScores = normalizeDnaDraft(data.dnaScores || data.dnaScoresJson || data.radarScores)
  if (parsedDnaScores) {
    dnaScoresDraft.value = parsedDnaScores
    filledCount += 1
  }

  if (filledCount > 0) {
    brandStorySourceDraft.value = 'ai_polished'
    editing.value = true
    actionError.value = ''
  }
  return filledCount
}

function startPolishProgress() {
  stopPolishProgressTimer()
  polishProgress.value = 8
  polishProgressTimer = window.setInterval(() => {
    if (!polishParsing.value || polishProgress.value >= 94) return
    const current = polishProgress.value
    const step = current < 35 ? 9 : current < 65 ? 6 : current < 84 ? 3 : 1
    polishProgress.value = Math.min(94, current + step)
  }, 900)
}

function stopPolishProgressTimer() {
  if (polishProgressTimer == null) return
  window.clearInterval(polishProgressTimer)
  polishProgressTimer = null
}

function resetPolishProgress() {
  stopPolishProgressTimer()
  polishProgress.value = 0
}

function completePolishProgress() {
  polishProgress.value = 100
}

function failPolishProgress() {
  polishProgress.value = 100
}

function closePolishDialog() {
  if (polishParsing.value) {
    cancelPolishParsing()
    return
  }
  polishDialogVisible.value = false
  resetPolishProgress()
}

function cancelPolishParsing() {
  polishAbortController?.abort()
  polishAbortController = null
  polishParsing.value = false
  polishError.value = ''
  polishDialogVisible.value = false
  resetPolishProgress()
}

function handlePolishDialogBeforeClose(done: () => void) {
  if (polishParsing.value) {
    cancelPolishParsing()
    return
  }
  done()
}

function syncForm(data: Profile) {
  form.enterpriseName = data.enterpriseName || ''
  form.industry = data.industry || ''
  form.city = data.city || ''
  form.scale = data.scale || ''
  form.creditCode = data.creditCode || ''
  form.contactName = data.contactName || ''
  form.contactPhone = data.contactPhone || ''
  form.contactEmail = data.contactEmail || ''
  form.description = data.description || data.brandStory || data.story || ''
  form.tagsText = parseTags(data.tags, data.tagsJson).join('、')
}

function resetDraftProfileExtras() {
  dnaScoresDraft.value = null
  brandStorySourceDraft.value = ''
}

function buildDraftProfile() {
  const draft: Profile = { ...(profile.value || {}) }
  draft.enterpriseName = form.enterpriseName
  draft.industry = form.industry
  draft.city = form.city
  draft.scale = form.scale
  draft.creditCode = form.creditCode
  draft.contactName = form.contactName
  draft.contactPhone = form.contactPhone
  draft.contactEmail = form.contactEmail
  draft.description = form.description
  draft.brandStory = form.description
  draft.tags = splitTags(form.tagsText)
  draft.dnaScores = dnaScoresDraft.value ?? profile.value?.dnaScores
  return draft
}

function buildPolishSeedText() {
  const draft = buildDraftProfile()
  const lines: string[] = []
  const add = (label: string, key: string) => {
    const value = firstText(draft, key)
    if (value) lines.push(`${label}：${value}`)
  }
  add('企业名称', 'enterpriseName')
  add('所属行业', 'industry')
  add('所在城市', 'city')
  add('企业规模', 'scale')
  add('统一社会信用代码', 'creditCode')
  add('联系人', 'contactName')
  add('联系电话', 'contactPhone')
  add('联系邮箱', 'contactEmail')
  if (draft.tags?.length) lines.push(`企业标签：${parseTags(draft.tags).join('、')}`)
  const story = firstText(draft, 'description', 'brandStory', 'story')
  if (story) lines.push(`当前品牌故事：${story}`)
  return lines.join('\n')
}

function normalizeDnaDraft(value: unknown) {
  const source = typeof value === 'string' ? parseJson(value) : value
  if (!source || typeof source !== 'object') return null
  return parseDna(source) ? source : null
}

function firstText(source: Profile, ...keys: string[]) {
  for (const key of keys) {
    const value = source?.[key]
    if (hasText(value)) return String(value).trim()
  }
  return ''
}

function hasText(value: unknown) {
  return typeof value === 'string' ? value.trim().length > 0 : value != null && String(value).trim().length > 0
}

function parseTags(value: unknown, json?: string) {
  const source = Array.isArray(value) ? value : parseJson(json)
  return Array.isArray(source) ? source.map((item) => String(item || '').trim()).filter(Boolean) : []
}

function parseDna(value: unknown, json?: string) {
  const source = value && typeof value === 'object' ? value : parseJson(json)
  if (!source || typeof source !== 'object') return null
  if (Array.isArray(source)) {
    const values = source.map(clampScore).filter((score) => score > 0)
    return values.length ? { labels: values.map((_, index) => `基因${index + 1}`), values, tags: [] } : null
  }
  const record = source as Record<string, unknown>
  const scores = record.radarScores && typeof record.radarScores === 'object' ? record.radarScores as Record<string, unknown> : record
  const items = Object.entries(scores)
    .filter(([key]) => !['tags', 'source', 'isMock', 'generatedAt'].includes(key))
    .map(([key, score]) => ({ label: dnaLabelMap[key] || key, value: clampScore(score) }))
    .filter((item) => item.value > 0)
  return items.length ? { labels: items.map((item) => item.label), values: items.map((item) => item.value), tags: parseTags(record.tags) } : null
}

function parseJson(json?: string) {
  if (!json) return null
  try {
    return JSON.parse(json)
  } catch {
    return null
  }
}

function splitTags(value: string) {
  return value.split(/[、,\n]/).map((item) => item.trim()).filter(Boolean)
}

function clampScore(value: unknown) {
  const score = Number(value)
  if (!Number.isFinite(score)) return 0
  return Math.max(0, Math.min(100, Math.round(score)))
}

function pointAt(index: number, total: number, scale: number) {
  const angle = -Math.PI / 2 + (Math.PI * 2 * index) / total
  const radius = 86 * scale
  return { x: Number((120 + Math.cos(angle) * radius).toFixed(2)), y: Number((120 + Math.sin(angle) * radius).toFixed(2)) }
}

function delay(ms: number) {
  return new Promise((resolve) => window.setTimeout(resolve, ms))
}
</script>

<template>
  <div class="min-h-[calc(100vh-64px-48px)] bg-[#f8f9ff] text-[#121c2a]">
    <div v-if="loading" class="grid min-h-[420px] place-items-center rounded-xl border border-[#c4c5d7] bg-white text-[16px] font-semibold text-[#0037b0]">加载中</div>
    <div v-else-if="error" class="grid min-h-[420px] place-items-center rounded-xl border border-[#ffdad6] bg-[#fff8f7] text-center">
      <div>
        <p class="text-[18px] font-bold text-[#ba1a1a]">请求失败</p>
        <button class="mt-5 inline-flex items-center gap-2 rounded-lg bg-[#1d4ed8] px-4 py-2 text-[14px] font-semibold text-white transition hover:bg-[#0037b0]" @click="loadProfile"><RefreshCw class="h-4 w-4" />重试</button>
      </div>
    </div>

    <template v-else>
      <section class="rounded-xl border border-[#c4c5d7] bg-white p-8 shadow-sm">
        <div class="flex flex-col gap-8 xl:flex-row xl:items-start">
          <div class="grid h-32 w-32 shrink-0 place-items-center overflow-hidden rounded-xl border border-[#c4c5d7] bg-[#e6eeff] text-[#1d4ed8]">
            <img v-if="profile?.logoUrl" :src="profile.logoUrl" alt="" class="h-full w-full object-cover" />
            <Building2 v-else class="h-12 w-12" />
          </div>
          <div class="min-w-0 flex-1">
            <div class="flex flex-col gap-5 lg:flex-row lg:items-start lg:justify-between">
              <div class="min-w-0">
                <h1 class="break-words text-[30px] font-semibold leading-10">{{ displayName }}</h1>
                <div class="mt-3 flex flex-wrap gap-2">
                  <span v-if="profile?.industry" class="rounded-full bg-[#0037b0] px-3 py-1 text-[12px] font-medium text-white">{{ profile.industry }}</span>
                  <span v-if="profile?.city" class="rounded-full bg-[#0037b0] px-3 py-1 text-[12px] font-medium text-white">{{ profile.city }}</span>
                  <span v-if="profile?.authStatusText" class="rounded-full bg-[#e6eeff] px-3 py-1 text-[12px] font-semibold text-[#0037b0]">{{ profile.authStatusText }}</span>
                </div>
              </div>
              <div class="flex shrink-0 flex-wrap gap-3">
                <button class="inline-flex items-center gap-2 rounded-lg bg-[#1d4ed8] px-5 py-3 text-[14px] font-semibold text-white shadow-sm transition hover:bg-[#0037b0]" type="button" @click="polishStory"><Sparkles class="h-4 w-4" />AI 一键润色雇主品牌故事</button>
                <button v-if="!editing" class="inline-flex items-center gap-2 rounded-lg border border-[#c4c5d7] bg-white px-5 py-3 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff]" type="button" @click="startEdit"><Pencil class="h-4 w-4" />编辑资料</button>
              </div>
            </div>

            <div v-if="!editing" class="mt-6 rounded-lg border border-[#d9e3f6] bg-[#e6eeff] px-5 py-4 text-[14px] leading-[26px] text-[#434655]">{{ brandStory }}</div>
            <div v-else class="mt-6 grid gap-4">
              <div class="grid gap-4 md:grid-cols-2 xl:grid-cols-4">
                <label v-for="item in [
                  ['enterpriseName', '企业名称'],
                  ['industry', '所属行业'],
                  ['city', '所在城市'],
                  ['scale', '企业规模'],
                  ['creditCode', '统一信用代码'],
                  ['contactName', '联系人'],
                  ['contactPhone', '联系电话'],
                  ['contactEmail', '联系邮箱']
                ]" :key="item[0]" class="grid gap-2 text-[13px] font-semibold text-[#434655]">
                  {{ item[1] }}
                  <input v-model="form[item[0] as keyof typeof form]" class="h-10 rounded-lg border border-[#c4c5d7] px-3 text-[14px] outline-none focus:border-[#1d4ed8]" />
                </label>
              </div>
              <label class="grid gap-2 text-[13px] font-semibold text-[#434655]">企业标签<input v-model="form.tagsText" class="h-10 rounded-lg border border-[#c4c5d7] px-3 text-[14px] outline-none focus:border-[#1d4ed8]" /></label>
              <label class="grid gap-2 text-[13px] font-semibold text-[#434655]">雇主品牌故事<textarea v-model="form.description" rows="5" class="resize-none rounded-lg border border-[#c4c5d7] px-3 py-2 text-[14px] leading-[24px] outline-none focus:border-[#1d4ed8]" /></label>
              <div class="flex flex-wrap items-center gap-3">
                <button class="inline-flex items-center gap-2 rounded-lg bg-[#1d4ed8] px-5 py-2.5 text-[14px] font-semibold text-white transition hover:bg-[#0037b0] disabled:cursor-wait disabled:bg-[#8aa3d8]" :disabled="saving" type="button" @click="saveProfile"><Save class="h-4 w-4" />{{ saving ? '保存中' : '保存' }}</button>
                <button class="inline-flex items-center gap-2 rounded-lg border border-[#c4c5d7] px-5 py-2.5 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff] disabled:cursor-wait disabled:opacity-60" :disabled="saving" type="button" @click="cancelEdit"><X class="h-4 w-4" />取消</button>
                <span v-if="actionError" class="text-[13px] font-semibold text-[#ba1a1a]">请求失败</span>
                <span v-if="message" class="text-[13px] font-semibold text-[#15803d]">{{ message }}</span>
              </div>
            </div>

            <div class="mt-6 grid gap-3 text-[13px] text-[#434655] md:grid-cols-4">
              <div class="rounded-lg bg-[#f8f9ff] px-4 py-3"><span class="font-semibold text-[#121c2a]">资料完整度</span><p class="mt-1">{{ profile?.completion ?? 0 }}%</p></div>
              <div class="rounded-lg bg-[#f8f9ff] px-4 py-3"><span class="font-semibold text-[#121c2a]">联系人</span><p class="mt-1">{{ profile?.contactName || '-' }}</p></div>
              <div class="rounded-lg bg-[#f8f9ff] px-4 py-3"><span class="font-semibold text-[#121c2a]">联系电话</span><p class="mt-1">{{ profile?.contactPhone || '-' }}</p></div>
              <div class="rounded-lg bg-[#f8f9ff] px-4 py-3"><span class="font-semibold text-[#121c2a]">企业规模</span><p class="mt-1">{{ profile?.scale || '-' }}</p></div>
            </div>
          </div>
        </div>
      </section>

      <section class="mt-6 rounded-xl border border-[#c4c5d7] bg-white p-8 shadow-sm">
        <h2 class="mb-6 flex items-center gap-3 text-[24px] font-semibold leading-8"><span class="grid h-10 w-10 place-items-center rounded-full bg-[#1d4ed8] text-white"><Network class="h-5 w-5" /></span>AI 组织基因图谱</h2>
        <div class="border-t border-[#c4c5d7] pt-8">
          <div v-if="hasDna" class="grid min-h-[320px] gap-12 xl:grid-cols-[1fr_1fr] xl:items-center">
            <div class="relative flex h-[320px] items-center justify-center">
              <svg viewBox="0 0 240 240" class="h-full w-full max-w-[360px]">
                <polygon v-for="points in radarGrid" :key="points" :points="points" fill="none" stroke="#d9e3f6" stroke-width="0.7" />
                <line v-for="(_, index) in dna?.values" :key="index" x1="120" y1="120" :x2="pointAt(index, dna?.values.length || 1, 1).x" :y2="pointAt(index, dna?.values.length || 1, 1).y" stroke="#d9e3f6" stroke-width="0.7" />
                <polygon :points="radarPolygon" fill="#1d4ed8" fill-opacity="0.2" stroke="#1d4ed8" stroke-width="1.5" />
                <polygon :points="radarPolygon" fill="url(#gene-gradient)" fill-opacity="0.45" />
                <circle v-for="point in radarPoints" :key="`${point.x}-${point.y}`" :cx="point.x" :cy="point.y" r="2.8" fill="#1d4ed8" />
                <text v-for="point in labelPoints" :key="point.label" :x="point.x" :y="point.y" text-anchor="middle" dominant-baseline="central" class="fill-[#0037b0] text-[10px] font-semibold">{{ point.label }}</text>
                <defs><radialGradient id="gene-gradient" cx="50%" cy="50%" r="50%"><stop offset="0%" stop-color="#1d4ed8" stop-opacity="0.75" /><stop offset="100%" stop-color="#b7c4ff" stop-opacity="0.35" /></radialGradient></defs>
              </svg>
            </div>
            <div>
              <div class="mb-9 rounded-lg border-l-4 border-[#1d4ed8] bg-[#e6eeff] px-6 py-5 text-[14px] leading-[26px] text-[#434655]">
                <p class="flex gap-3"><Info class="mt-1 h-5 w-5 shrink-0 text-[#0037b0]" /><span>{{ dnaDraftActive ? '当前为 AI 生成草稿，保存后会写入企业资料 DNA JSON 字段。' : '组织基因数据来自企业资料中的 DNA JSON 过渡字段；当前仅用于企业资料展示。' }}</span></p>
              </div>
              <div class="flex flex-wrap justify-center gap-6">
                <span v-for="tag in dnaTags" :key="tag" class="rounded-full bg-[#dce1ff] px-6 py-3 text-[16px] font-medium text-[#0037b0] shadow-sm">{{ tag }}</span>
              </div>
            </div>
          </div>
          <div v-else class="grid min-h-[260px] place-items-center rounded-lg bg-[#f8f9ff] text-center">
            <div><p class="text-[18px] font-semibold text-[#121c2a]">暂无组织基因数据</p><p class="mt-2 text-[14px] leading-[22px] text-[#434655]">点击上方 AI 润色，可生成组织基因草稿；确认保存后会展示真实字段内容。</p></div>
          </div>
        </div>
      </section>

      <FooterInfoLinks :links="[
        { label: '隐私政策', type: 'privacy' },
        { label: '服务条款', type: 'terms' },
        { label: '联系支持', type: 'support' }
      ]" />
    </template>

    <ElDialog v-model="polishDialogVisible" align-center width="min(760px, calc(100vw - 32px))" :before-close="handlePolishDialogBeforeClose" :close-on-click-modal="!polishParsing" :close-on-press-escape="!polishParsing" @closed="resetPolishProgress">
      <template #header>
        <div class="flex items-start gap-3">
          <div class="grid h-10 w-10 place-items-center rounded-lg bg-[#eff4ff] text-[#0037b0]">
            <Sparkles class="h-5 w-5" />
          </div>
          <div>
            <h3 class="text-[18px] font-bold leading-6 text-[#121c2a]">AI 润色雇主品牌故事</h3>
            <p class="mt-1 text-[13px] leading-5 text-[#585f6c]">粘贴企业介绍、招聘亮点或已有品牌故事，系统会提取企业字段并生成组织基因草稿。</p>
          </div>
        </div>
      </template>

      <div class="space-y-4">
        <div class="rounded-xl border border-[#d9e3f6] bg-[#f8f9ff] p-4">
          <div class="mb-3 flex items-center justify-between gap-3">
            <label class="text-[14px] font-semibold text-[#121c2a]">企业资料原文</label>
            <span class="font-mono text-[12px] text-[#747686]">{{ polishText.trim().length }} 字</span>
          </div>
          <textarea
            v-model="polishText"
            class="h-[300px] w-full resize-none rounded-lg border border-[#c4c5d7] bg-white p-4 text-[14px] leading-6 text-[#121c2a] outline-none transition focus:border-[#0037b0] focus:ring-2 focus:ring-[#0037b0]/15"
            placeholder="请粘贴企业介绍、所在行业、城市、企业规模、统一社会信用代码、联系人、联系方式、福利亮点、团队文化等。未识别到的字段不会被自动填充。"
          />
          <p class="mt-3 text-[12px] leading-5 text-[#585f6c]">AI 结果只会先填入当前表单，不会自动保存到后端。</p>
        </div>

        <div v-if="showPolishProgress" class="rounded-xl border border-[#d9e3f6] bg-white p-4">
          <div class="mb-2 flex items-center justify-between gap-3">
            <span class="min-w-0 truncate text-[13px] font-semibold leading-5 text-[#121c2a]">{{ polishProgressTitle }}</span>
            <span class="shrink-0 font-mono text-[13px] font-bold leading-5" :class="polishError ? 'text-[#ba1a1a]' : 'text-[#0037b0]'">{{ polishStatusProgress }}%</span>
          </div>
          <div class="h-2 w-full overflow-hidden rounded-full bg-[#d9e3f6]">
            <div
              class="relative h-2 overflow-hidden rounded-full transition-all duration-500"
              :class="polishError ? 'bg-[#ba1a1a]' : 'bg-[#0037b0]'"
              :style="{ width: `${polishStatusProgress}%` }"
            >
              <div v-if="polishParsing" class="absolute inset-0 -translate-x-full animate-[polish-shimmer_2s_infinite] bg-gradient-to-r from-transparent via-white/30 to-transparent" />
            </div>
          </div>
          <p class="mt-2 text-[12px] leading-[18px]" :class="polishError ? 'text-[#ba1a1a]' : 'text-[#434655]'">{{ polishProgressHint }}</p>
        </div>

        <div v-if="polishError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3 text-[14px] font-semibold text-[#ba1a1a]">请求失败</div>
      </div>

      <template #footer>
        <div class="flex items-center justify-end gap-3">
          <button class="rounded-lg border border-[#c4c5d7] bg-white px-5 py-2.5 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff]" type="button" @click="closePolishDialog">{{ polishParsing ? '取消生成' : '取消' }}</button>
          <button class="inline-flex items-center gap-2 rounded-lg bg-[#0037b0] px-5 py-2.5 text-[14px] font-semibold text-white shadow-sm transition hover:bg-[#0039b5] disabled:cursor-not-allowed disabled:opacity-60" :disabled="!canParsePolishText" type="button" @click="parsePolishText">
            <LoaderCircle v-if="polishParsing" class="h-4 w-4 animate-spin" />
            <Sparkles v-else class="h-4 w-4" />
            {{ polishParsing ? '生成中' : '开始生成并填充' }}
          </button>
        </div>
      </template>
    </ElDialog>
  </div>
</template>

<style scoped>
@keyframes polish-shimmer {
  100% {
    transform: translateX(100%);
  }
}
</style>

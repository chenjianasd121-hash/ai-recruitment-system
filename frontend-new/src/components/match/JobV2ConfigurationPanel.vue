<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import VChart from 'vue-echarts'
import { use } from 'echarts/core'
import { PieChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'
import { TooltipComponent } from 'echarts/components'
import { ElInput, ElInputNumber, ElOption, ElSelect, ElSlider, ElTooltip } from 'element-plus'
import { BriefcaseBusiness, Check, CircleAlert, CircleHelp, GraduationCap, Plus, RefreshCw, Scale, Trash2, Users, X } from 'lucide-vue-next'
import { jobApi } from '@/services/api/jobApi'
import type { JobDimensionWeightsV2, JobRequirementCategory, JobRequirementImportanceV2, JobRequirementV2 } from '@/types/job'

use([PieChart, TooltipComponent, CanvasRenderer])

const props = defineProps<{ jobId: number | string }>()
const emit = defineEmits<{
  'configuration-change': [payload: { requirements: JobRequirementV2[]; weights: JobDimensionWeightsV2; dirty: boolean; status: string }]
}>()

type ConfigurationSnapshot = {
  requirements: JobRequirementV2[]
  weights: JobDimensionWeightsV2
}

const requirements = ref<JobRequirementV2[]>([])
const weights = ref<JobDimensionWeightsV2>(defaultWeights())
const status = ref('DRAFT')
const loading = ref(false)
const errorText = ref('')
const chartCategory = ref<JobRequirementCategory>('SKILL')
const hydrating = ref(false)
const loadedSignature = ref('')
const requirementRows = ref<Array<HTMLElement | null>>([])
const requirementInputs = ref<Array<{ focus?: () => void } | null>>([])
const requirementPendingDeleteIndex = ref<number | null>(null)

const categories: Array<{ key: JobRequirementCategory; label: string; weightKey: keyof JobDimensionWeightsV2; color: string }> = [
  { key: 'SKILL', label: '专业技能', weightKey: 'skillWeight', color: '#246bfd' },
  { key: 'PRACTICE', label: '项目实践', weightKey: 'projectWeight', color: '#00b89c' },
  { key: 'EXPERIENCE', label: '工作经历', weightKey: 'experienceWeight', color: '#8b5cf6' },
  { key: 'EDUCATION', label: '学历背景', weightKey: 'educationWeight', color: '#ff9f0a' },
  { key: 'CITY', label: '城市适配', weightKey: 'cityWeight', color: '#00a8d6' },
  { key: 'QUALIFICATION', label: '证书奖项', weightKey: 'qualificationWeight', color: '#f43f5e' }
]

const importanceOptions: Array<{ value: JobRequirementImportanceV2; label: string; title: string }> = [
  { value: 'HARD', label: '未满足时直接淘汰', title: '硬门槛失败后仍计算诊断分，但不进入正常推荐排序' },
  { value: 'CORE', label: '未满足时降级推荐', title: '核心要求失败不会直接淘汰，但会产生核心缺口并降低推荐层级' },
  { value: 'NORMAL', label: '参与岗位评分', title: '按所在维度的内部权重参与总分计算' },
  { value: 'BONUS', label: '命中后额外加分', title: '从独立加分池中按证据得分比例增加分数，未命中不扣分' }
]

const audienceOptions = [
  { value: 'UNRESTRICTED', label: '不限阶段', description: '面向所有工作阶段的候选人', icon: Users, tone: 'neutral' },
  { value: 'GRADUATE', label: '校招 / 应届', description: '在校生及毕业年限内候选人', icon: GraduationCap, tone: 'graduate' },
  { value: 'EXPERIENCED', label: '社会招聘', description: '具备正式工作经历的候选人', icon: BriefcaseBusiness, tone: 'experienced' }
] as const

const totalWeight = computed(() => categories.reduce((sum, item) => sum + numericWeight(item.weightKey), 0))
const hasBonusRequirements = computed(() => requirements.value.some(item => item.importance === 'BONUS'))
const bonusWeightTotal = computed(() => bonusRows().reduce((sum, item) => sum + Number(item.localWeight || 0), 0))
const confirmed = computed(() => status.value === 'CONFIRMED')
const formulaProfiles = computed(() => weights.value.formulaProfiles || [])
const selectedFormulaProfile = computed(() => formulaProfiles.value.find((item) => item.code === weights.value.formulaProfile))
const selectedAudienceOption = computed(() => audienceOptions.find((item) => item.value === weights.value.candidateAudience) || audienceOptions[0])
const audienceLimited = computed(() => weights.value.candidateAudience !== 'UNRESTRICTED')
const requirementPendingDelete = computed(() => requirementPendingDeleteIndex.value == null
  ? null
  : requirements.value[requirementPendingDeleteIndex.value] || null)
const requirementPendingDeleteCategory = computed(() => categories.find(
  item => item.key === requirementPendingDelete.value?.category
)?.label || '岗位要求')
const chartRows = computed(() => {
  return requirements.value.filter(item => item.category === chartCategory.value && item.importance !== 'HARD' && item.importance !== 'BONUS')
})
const chartTotal = computed(() => chartRows.value.reduce((sum, item) => sum + Number(item.localWeight || 0), 0))
const chartColors = ['#246bfd', '#00b89c', '#ff9f0a', '#8b5cf6', '#f43f5e', '#00a8d6', '#84cc16', '#ff5a36']
const requirementChartOption = computed(() => ({
  animationDuration: 260,
  tooltip: {
    trigger: 'item',
    renderMode: 'richText',
    formatter: (params: any) => `${params.name}\n内部权重 ${params.value}%`
  },
  series: [{
    type: 'pie',
    radius: ['42%', '70%'],
    center: ['50%', '48%'],
    minAngle: 3,
    label: {
      show: true,
      color: '#434655',
      fontSize: 11,
      width: 100,
      overflow: 'truncate',
      formatter: (params: any) => `${params.name}\n${params.value}%`
    },
    labelLine: {
      length: 12,
      length2: 8,
      lineStyle: { color: '#a8b2c1', width: 1 }
    },
    emphasis: {
      scaleSize: 5,
      itemStyle: { shadowBlur: 10, shadowColor: 'rgba(18, 28, 42, 0.16)' }
    },
    data: chartRows.value.map((item, index) => ({
      name: item.canonicalTarget || item.requirementText || `要求${index + 1}`,
      value: Number(item.localWeight || 0),
      itemStyle: { color: chartColors[index % chartColors.length], borderColor: '#f8f9ff', borderWidth: 3 }
    }))
  }]
}))

watch(() => props.jobId, () => void load(), { immediate: true })
watch([requirements, weights], () => {
  if (hydrating.value || loading.value) return
  emitConfiguration(currentSignature() !== loadedSignature.value)
}, { deep: true })

async function load() {
  loading.value = true
  hydrating.value = true
  errorText.value = ''
  try {
    const [requirementData, weightData] = await Promise.all([
      jobApi.getV2Requirements(props.jobId),
      jobApi.getV2Weights(props.jobId)
    ])
    requirements.value = (requirementData.requirements || []).map(normalizeRequirement)
    const migratedLegacyAudience = usesLegacyGraduateDefaults(weightData)
    weights.value = normalizeLegacyAudienceDefaults({ ...defaultWeights(), ...weightData })
    const normalizedRequirementWeights = normalizeAllRequirementWeights()
    const normalizedInactiveDimensions = normalizeDimensionWeights()
    status.value = requirementData.status === 'CONFIRMED' && weightData.status === 'CONFIRMED' ? 'CONFIRMED' : 'DRAFT'
    chartCategory.value = requirements.value.find(item => item.importance !== 'HARD')?.category || 'SKILL'
    await nextTick()
    loadedSignature.value = currentSignature()
    emitConfiguration(migratedLegacyAudience || normalizedRequirementWeights || normalizedInactiveDimensions)
  } catch {
    errorText.value = '岗位标准加载失败'
  } finally {
    loading.value = false
    hydrating.value = false
  }
}

function normalizeLegacyAudienceDefaults(input: JobDimensionWeightsV2): JobDimensionWeightsV2 {
  if (usesLegacyGraduateDefaults(input)) {
    return { ...input, minFormalWorkMonths: 0 }
  }
  return input
}

function usesLegacyGraduateDefaults(input: Partial<JobDimensionWeightsV2>) {
  return input.candidateAudience === 'GRADUATE'
    && Number(input.minFormalWorkMonths) === 12
    && Number(input.maxFormalWorkMonths) === 12
}

function validateConfiguration(): ConfigurationSnapshot {
  normalizeAllRequirementWeights()
  normalizeDimensionWeights()
  requirements.value.forEach(item => { item.threshold = internalThreshold(item) })
  errorText.value = ''
  if (!requirements.value.length) throw new Error('至少保留一条岗位要求')
  if (!categories.some(category => hasScoringRequirements(category.key))) throw new Error('至少保留一条参与岗位评分的要求')
  if (totalWeight.value !== 100) throw new Error(`岗位维度权重必须等于100%，当前为${totalWeight.value}%`)
  if (weights.value.minFormalWorkMonths != null && weights.value.maxFormalWorkMonths != null
    && weights.value.minFormalWorkMonths > weights.value.maxFormalWorkMonths) throw new Error('最小正式工龄不能大于最大正式工龄')
  if (weights.value.graduationYearFrom != null && weights.value.graduationYearTo != null
    && weights.value.graduationYearFrom > weights.value.graduationYearTo) throw new Error('毕业年份起始值不能大于结束值')
  for (const category of categories) {
    const rows = scoringRows(category.key)
    if (numericWeight(category.weightKey) > 0 && !rows.length) throw new Error(`${category.label}权重大于0，但没有参与评分的要求`)
    if (rows.length && rows.reduce((sum, item) => sum + Number(item.localWeight || 0), 0) !== 100) {
      throw new Error(`${category.label}内部权重必须等于100%`)
    }
    if (rows.some(item => Number(item.localWeight || 0) < 1)) {
      throw new Error(`${category.label}中每条核心或普通要求的内部权重至少为1%`)
    }
  }
  const bonus = bonusRows()
  if (bonus.length) {
    if (Number(weights.value.bonusCap) < 1 || Number(weights.value.bonusCap) > 20) throw new Error('加分总上限必须在1-20分之间')
    if (bonus.reduce((sum, item) => sum + Number(item.localWeight || 0), 0) !== 100) throw new Error('所有加分项的加分池占比必须等于100%')
    if (bonus.some(item => Number(item.localWeight || 0) < 1)) throw new Error('每条加分项的加分池占比至少为1%')
  }
  return configurationSnapshot()
}

function onFormulaProfileChange() {
  const recommended = selectedFormulaProfile.value?.recommendedDimensionWeights
  if (!recommended) return
  categories.forEach(category => { weights.value[category.weightKey] = Number(recommended[category.key] || 0) as never })
  normalizeDimensionWeights()
}

function onAudienceChange() {
  const currentYear = new Date().getFullYear()
  if (weights.value.candidateAudience === 'UNRESTRICTED') {
    weights.value.minFormalWorkMonths = null
    weights.value.maxFormalWorkMonths = null
    weights.value.graduationYearFrom = null
    weights.value.graduationYearTo = null
  } else if (weights.value.candidateAudience === 'GRADUATE') {
    weights.value.minFormalWorkMonths = 0
    weights.value.maxFormalWorkMonths = 12
    weights.value.graduationYearFrom ??= currentYear - 1
    weights.value.graduationYearTo ??= currentYear + 1
  } else if (weights.value.candidateAudience === 'EXPERIENCED') {
    weights.value.maxFormalWorkMonths = null
    weights.value.graduationYearFrom = null
    weights.value.graduationYearTo = null
    weights.value.minFormalWorkMonths ??= 12
  }
}

function updateDimensionWeight(changedKey: keyof JobDimensionWeightsV2, value: number) {
  const changedItem = categories.find(item => item.weightKey === changedKey)
  if (!changedItem || !hasScoringRequirements(changedItem.key)) return
  const target = clamp(value, 0, 100)
  const activeItems = categories.filter(item => hasScoringRequirements(item.key))
  const otherItems = activeItems.filter(item => item.weightKey !== changedKey)
  const redistributed = allocateTotal(otherItems.map(item => numericWeight(item.weightKey)), 100 - target, 0)
  categories.filter(item => !hasScoringRequirements(item.key)).forEach(item => { weights.value[item.weightKey] = 0 as never })
  weights.value[changedKey] = target as never
  otherItems.forEach((item, index) => { weights.value[item.weightKey] = redistributed[index] as never })
}

function normalizeDimensionWeights() {
  const before = categories.map(item => numericWeight(item.weightKey))
  const activeItems = categories.filter(item => hasScoringRequirements(item.key))
  if (!activeItems.length) return false
  const normalized = allocateTotal(activeItems.map(item => numericWeight(item.weightKey)), 100, 0)
  categories.forEach(item => { weights.value[item.weightKey] = 0 as never })
  activeItems.forEach((item, index) => { weights.value[item.weightKey] = normalized[index] as never })
  return categories.some((item, index) => numericWeight(item.weightKey) !== before[index])
}

async function addRequirement() {
  requirements.value.push(normalizeRequirement({
    requirementText: '新岗位要求',
    category: chartCategory.value,
    importance: 'NORMAL',
    localWeight: 0,
    threshold: 60,
    canonicalTarget: '',
    allowRelatedSkill: true,
    allowAiInference: false
  }))
  redistributeRequirementGroup(chartCategory.value)
  normalizeDimensionWeights()
  const index = requirements.value.length - 1
  await nextTick()
  requirementRows.value[index]?.scrollIntoView({ behavior: 'smooth', block: 'center' })
  requirementInputs.value[index]?.focus?.()
}

function removeRequirement(index: number) {
  if (!requirements.value[index]) return
  requirementPendingDeleteIndex.value = index
}

function closeRequirementDeleteDialog() {
  requirementPendingDeleteIndex.value = null
}

function confirmRequirementDeletion() {
  const index = requirementPendingDeleteIndex.value
  if (index == null) return
  const removed = requirements.value[index]
  requirements.value.splice(index, 1)
  closeRequirementDeleteDialog()
  if (removed) {
    redistributeRequirementGroup(removed.category)
    if (removed.importance === 'BONUS') redistributeBonusItems()
    normalizeDimensionWeights()
  }
}

function onRequirementStructureChange(item: JobRequirementV2) {
  if (item.importance === 'HARD' || item.importance === 'BONUS') {
    item.allowAiInference = false
    if (item.importance === 'HARD') item.localWeight = 0
  }
  item.threshold = internalThreshold(item)
  normalizeAllRequirementWeights()
  normalizeDimensionWeights()
  chartCategory.value = item.category
}

function updateRequirementWeight(item: JobRequirementV2, value: number) {
  if (item.importance === 'HARD') return
  const rows = item.importance === 'BONUS' ? bonusRows() : scoringRows(item.category)
  if (rows.length === 1) {
    item.localWeight = 100
    return
  }
  const target = clamp(value, 1, maxRequirementWeight(item))
  const others = rows.filter(row => row !== item)
  const redistributed = allocateTotal(others.map(row => Number(row.localWeight || 0)), 100 - target, 1)
  item.localWeight = target
  others.forEach((row, index) => { row.localWeight = redistributed[index] })
}

function normalizeAllRequirementWeights() {
  const before = requirements.value.map(item => Number(item.localWeight || 0))
  requirements.value.filter(item => item.importance === 'HARD')
    .forEach(item => { item.localWeight = 0 })
  categories.forEach(category => redistributeRequirementGroup(category.key))
  redistributeBonusItems()
  return requirements.value.some((item, index) => Number(item.localWeight || 0) !== before[index])
}

function redistributeRequirementGroup(category: JobRequirementCategory) {
  const rows = scoringRows(category)
  const normalized = allocateTotal(rows.map(item => Number(item.localWeight || 0)), 100, 1)
  rows.forEach((item, index) => { item.localWeight = normalized[index] })
}

function scoringRows(category: JobRequirementCategory) {
  return requirements.value.filter(item => item.category === category && item.importance !== 'HARD' && item.importance !== 'BONUS')
}

function bonusRows() {
  return requirements.value.filter(item => item.importance === 'BONUS')
}

function redistributeBonusItems() {
  const rows = bonusRows()
  const normalized = allocateTotal(rows.map(item => Number(item.localWeight || 0)), 100, 1)
  rows.forEach((item, index) => { item.localWeight = normalized[index] })
}

function hasScoringRequirements(category: JobRequirementCategory) {
  return scoringRows(category).length > 0
}

function allocateTotal(rawValues: unknown[], total: number, minimum: number) {
  if (!rawValues.length) return []
  if (rawValues.length === 1) return [total]
  const parsed = rawValues.map(value => {
    const number = Number(value)
    return Number.isFinite(number) && number > 0 ? number : 0
  })
  if (parsed.every(value => value >= minimum) && parsed.reduce((sum, value) => sum + value, 0) === total) return parsed
  const values = parsed.some(value => value > 0) ? parsed : parsed.map(() => 1)
  const result = Array<number>(values.length).fill(minimum)
  const distributable = Math.max(0, total - minimum * values.length)
  const sum = values.reduce((current, value) => current + value, 0)
  const shares = values.map((value, index) => ({ index, exact: distributable * value / sum }))
  shares.forEach(({ index, exact }) => { result[index] += Math.floor(exact) })
  let remainder = total - result.reduce((current, value) => current + value, 0)
  shares.sort((a, b) => (b.exact - Math.floor(b.exact)) - (a.exact - Math.floor(a.exact)) || a.index - b.index)
  shares.forEach(({ index }) => {
    if (remainder <= 0) return
    result[index] += 1
    remainder -= 1
  })
  return result
}

function maxRequirementWeight(item: JobRequirementV2) {
  const count = item.importance === 'BONUS' ? bonusRows().length : scoringRows(item.category).length
  return count <= 1 ? 100 : 100 - (count - 1)
}

function normalizeRequirement(input: Partial<JobRequirementV2>): JobRequirementV2 {
  const importance = input.importance || 'NORMAL'
  return {
    ...input,
    requirementText: String(input.requirementText || '未命名要求'),
    category: input.category || 'SKILL',
    importance,
    localWeight: importance === 'HARD' ? 0 : Number(input.localWeight || 0),
    threshold: Number(input.threshold ?? internalThreshold(input)),
    canonicalTarget: localizeCanonicalTarget(String(input.canonicalTarget || ''), input.category, String(input.requirementText || '')),
    allowRelatedSkill: input.allowRelatedSkill !== false,
    allowAiInference: Boolean(input.allowAiInference)
  }
}

function internalThreshold(item: Partial<JobRequirementV2>) {
  if (item.importance === 'HARD') {
    if (item.category === 'CITY') return 85
    if (item.category === 'EDUCATION' || item.category === 'EXPERIENCE') return 100
    return 70
  }
  if (item.importance === 'CORE') return 70
  if (item.importance === 'BONUS') return 40
  return 60
}

function localizeCanonicalTarget(value: string, category?: JobRequirementCategory, requirementText = '') {
  const normalized = value.trim().toLowerCase()
  const aliases: Record<string, string> = {
    'computer science related major': '计算机及软件相关专业',
    'college degree or above': '大专及以上',
    'java programming': 'Java',
    'spring framework': 'Spring Boot',
    'vue.js': 'Vue',
    'restful api integration': 'RESTful 接口开发',
    'guangzhou/foshan/shenzhen': '广州 / 佛山 / 深圳',
    'backend management system project': '后台管理系统项目',
    'jwt authentication': 'JWT 认证与权限控制',
    'linux deployment': 'Linux 部署',
    'redis/nginx/git/linux': 'Redis / Nginx / Git / Linux',
    'programming competition award': '程序设计竞赛或相关证书'
  }
  if (aliases[normalized]) return aliases[normalized]
  if (!value.trim()) return requirementText.trim()
  if (category === 'EDUCATION' && /degree|college|bachelor|master|phd/.test(normalized)) return requirementText.trim()
  return value.trim()
}

function currentSignature() {
  return JSON.stringify({
    requirements: requirements.value.map(item => ({ ...item, requirementId: item.requirementId ?? null })),
    weights: Object.fromEntries(Object.entries(weights.value).filter(([key]) => !['formulaProfiles', 'configurationWarnings', 'status', 'confirmedBy', 'confirmedAt'].includes(key)))
  })
}

function emitConfiguration(dirty: boolean) {
  const snapshot = configurationSnapshot()
  emit('configuration-change', {
    ...snapshot,
    dirty,
    status: status.value
  })
}

function configurationSnapshot(): ConfigurationSnapshot {
  return {
    requirements: requirements.value.map(item => ({ ...item })),
    weights: { ...weights.value }
  }
}

function setRequirementRowRef(element: unknown, index: number) {
  requirementRows.value[index] = element instanceof HTMLElement ? element : null
}

function setRequirementInputRef(element: unknown, index: number) {
  requirementInputs.value[index] = element as { focus?: () => void } | null
}

defineExpose({
  validateConfiguration,
  reload: load
})

function numericWeight(key: keyof JobDimensionWeightsV2) {
  const value = Number(weights.value[key])
  return Number.isFinite(value) ? value : 0
}

function importanceTitle(value: JobRequirementImportanceV2) {
  return importanceOptions.find(option => option.value === value)?.title || ''
}

function categoryColor(category: JobRequirementCategory) {
  return categories.find(item => item.key === category)?.color || '#246bfd'
}

function defaultWeights(): JobDimensionWeightsV2 {
  return {
    skillWeight: 45,
    projectWeight: 20,
    experienceWeight: 10,
    educationWeight: 10,
    cityWeight: 10,
    qualificationWeight: 5,
    bonusCap: 5,
    formulaProfile: 'TECHNOLOGY',
    candidateAudience: 'UNRESTRICTED',
    audienceImportance: 'HARD',
    minFormalWorkMonths: null,
    maxFormalWorkMonths: null,
    graduationYearFrom: null,
    graduationYearTo: null,
    formulaProfiles: [],
    configurationWarnings: []
  }
}

function clamp(value: unknown, min: number, max: number) {
  const number = Number(value)
  if (!Number.isFinite(number)) return min
  return Math.max(min, Math.min(max, Math.round(number)))
}
</script>

<template>
  <section class="v2-config-panel rounded-lg border border-[#c4c5d7] bg-white p-6 shadow-sm">
    <div class="flex flex-wrap items-start justify-between gap-4">
      <div class="flex items-start gap-3">
        <div class="grid h-10 w-10 shrink-0 place-items-center rounded-lg bg-[#eff4ff] text-[#0037b0]"><Scale class="h-5 w-5" /></div>
        <div>
          <div class="flex flex-wrap items-center gap-2">
            <h3 class="text-[20px] font-semibold leading-7 text-[#121c2a]">岗位标准与评分权重</h3>
            <span class="rounded px-2 py-1 text-[11px] font-semibold" :class="confirmed ? 'bg-emerald-50 text-emerald-700' : 'bg-amber-50 text-amber-700'">{{ confirmed ? '已确认' : '待企业确认' }}</span>
          </div>
          <p class="mt-1 text-[12px] leading-5 text-[#585f6c]">企业确认后的要求、门槛和权重将直接用于岗位推荐评分。</p>
        </div>
      </div>
      <div class="flex gap-2">
        <button class="inline-flex h-9 w-9 items-center justify-center rounded-md border border-[#c4c5d7] bg-white text-[#434655] hover:bg-[#eff4ff]" title="刷新岗位标准" type="button" @click="load"><RefreshCw class="h-4 w-4" /></button>
      </div>
    </div>

    <div v-if="loading" class="mt-5 rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-5 text-[13px] text-[#585f6c]">正在读取岗位标准...</div>
    <template v-else>
      <div class="mt-6 grid gap-5 border-y border-[#d9e3f6] py-5 lg:grid-cols-2">
        <div class="space-y-3">
          <div class="flex items-center gap-2 text-[13px] font-semibold text-[#121c2a]">
            <Scale class="h-4 w-4 text-[#0037b0]" />岗位评分模板
            <ElTooltip content="管理员为不同岗位族维护的基础评分规则。企业选择最接近的模板，再调整下方六个维度的占比。" placement="top" popper-class="v2-config-tooltip" :show-after="180">
              <button class="help-trigger" title="说明" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
            </ElTooltip>
          </div>
          <ElSelect v-model="weights.formulaProfile" class="w-full" popper-class="v2-config-select-popper" @change="onFormulaProfileChange">
            <ElOption v-for="profile in formulaProfiles" :key="profile.code" :label="profile.name" :value="profile.code" />
          </ElSelect>
          <p class="text-[12px] leading-5 text-[#585f6c]">{{ selectedFormulaProfile?.description || '由平台管理员维护评分公式。' }}</p>
        </div>

        <div class="space-y-3">
          <div class="flex items-center gap-2 text-[13px] font-semibold text-[#121c2a]">
            <Users class="h-4 w-4 text-[#006b5f]" />候选人范围
            <ElTooltip content="限制岗位主要面向校招、应届生或有正式工作经验的人群，可结合工龄和毕业年份进行准入判断。" placement="top" popper-class="v2-config-tooltip" :show-after="180">
              <button class="help-trigger" title="说明" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
            </ElTooltip>
          </div>
          <div class="grid gap-2 sm:grid-cols-2">
            <ElSelect v-model="weights.candidateAudience" class="audience-select w-full" popper-class="v2-config-select-popper v2-audience-select-popper" @change="onAudienceChange">
              <template #prefix>
                <component :is="selectedAudienceOption.icon" class="audience-select__prefix h-4 w-4" />
              </template>
              <ElOption v-for="option in audienceOptions" :key="option.value" :label="option.label" :value="option.value">
                <div class="audience-option">
                  <span class="audience-option__icon" :class="`audience-option__icon--${option.tone}`">
                    <component :is="option.icon" class="h-4 w-4" />
                  </span>
                  <span class="audience-option__copy">
                    <span class="audience-option__label">{{ option.label }}</span>
                    <span class="audience-option__description">{{ option.description }}</span>
                  </span>
                  <Check v-if="weights.candidateAudience === option.value" class="audience-option__check h-4 w-4" />
                </div>
              </ElOption>
            </ElSelect>
            <ElSelect v-model="weights.audienceImportance" class="w-full" popper-class="v2-config-select-popper">
              <ElOption label="必须符合，否则不推荐" value="HARD" />
              <ElOption label="优先符合，不符时降低排序" value="CORE" />
            </ElSelect>
          </div>
          <div v-if="audienceLimited" class="grid grid-cols-2 gap-2 xl:grid-cols-4">
            <label class="space-y-1"><span class="text-[11px] text-[#585f6c]">最小正式工龄（月）</span><ElInputNumber v-model="weights.minFormalWorkMonths" class="!w-full" :min="0" controls-position="right" /></label>
            <label class="space-y-1"><span class="text-[11px] text-[#585f6c]">最大正式工龄（月）</span><ElInputNumber v-model="weights.maxFormalWorkMonths" class="!w-full" :min="0" controls-position="right" /></label>
            <label class="space-y-1"><span class="text-[11px] text-[#585f6c]">毕业年份起</span><ElInputNumber v-model="weights.graduationYearFrom" class="!w-full" :min="1900" :max="2100" controls-position="right" /></label>
            <label class="space-y-1"><span class="text-[11px] text-[#585f6c]">毕业年份止</span><ElInputNumber v-model="weights.graduationYearTo" class="!w-full" :min="1900" :max="2100" controls-position="right" /></label>
          </div>
        </div>
      </div>

      <div v-if="weights.configurationWarnings?.length" class="mt-4 space-y-2">
        <p v-for="warning in weights.configurationWarnings" :key="warning" class="flex items-start gap-2 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-[12px] text-amber-800"><CircleAlert class="mt-0.5 h-4 w-4 shrink-0" />{{ warning }}</p>
      </div>

      <div class="mt-6 grid gap-4 lg:grid-cols-3 2xl:grid-cols-6">
        <label v-for="item in categories" :key="item.key" class="dimension-weight-card space-y-2 rounded-lg border border-[#d9e3f6] p-3" :class="hasScoringRequirements(item.key) ? 'bg-[#f8f9ff]' : 'bg-[#f5f6f8] opacity-65'" :title="hasScoringRequirements(item.key) ? `${item.label}参与基础评分` : '该维度目前只有硬门槛或仅记录的要求，不参与基础评分'" :style="{ '--slider-color': item.color }">
          <span class="flex items-center justify-between text-[12px] font-medium text-[#434655]">
            <span class="flex items-center gap-1.5"><i class="h-2 w-2 rounded-full" :style="{ backgroundColor: item.color }" />{{ item.label }}
              <ElTooltip :content="`${item.label}占最终基础匹配分的比例。调整任意一个维度时，其余维度会自动重新分配，合计始终保持100%。`" placement="top" popper-class="v2-config-tooltip" :show-after="180">
                <span class="help-trigger"><CircleHelp class="h-3 w-3" /></span>
              </ElTooltip>
            </span>
            <strong :style="hasScoringRequirements(item.key) ? { color: item.color } : undefined" :class="hasScoringRequirements(item.key) ? '' : 'text-[#747686]'">{{ numericWeight(item.weightKey) }}%</strong>
          </span>
          <ElSlider :disabled="!hasScoringRequirements(item.key)" :model-value="numericWeight(item.weightKey)" :max="100" :min="0" :show-tooltip="false" @input="updateDimensionWeight(item.weightKey, Number($event))" />
          <span v-if="!hasScoringRequirements(item.key)" class="block text-[10px] leading-4 text-[#747686]">仅硬门槛或独立加分项，不占基础权重</span>
        </label>
      </div>

      <div class="mt-3 flex items-center gap-3 border-y border-[#d9e3f6] px-1 py-3 text-[12px]" :class="totalWeight === 100 ? 'text-[#006b5f]' : 'text-[#ba1a1a]'">
        <CircleAlert v-if="totalWeight !== 100" class="h-4 w-4" />
        <span>总权重</span><strong class="text-[16px]">{{ totalWeight }}%</strong><span class="text-[#747686]">保存时必须为 100%</span>
        <ElTooltip content="这里的100%用于基础评分。加分项使用独立加分池，基础分与加分合计后最高封顶100分。" placement="top" popper-class="v2-config-tooltip" :show-after="180">
          <button class="help-trigger" title="说明" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
        </ElTooltip>
      </div>

      <div v-if="hasBonusRequirements" class="mt-3 flex flex-wrap items-center justify-between gap-3 rounded-md border border-emerald-200 bg-emerald-50 px-4 py-3">
        <div>
          <p class="text-[13px] font-semibold text-emerald-800">加分项设置</p>
          <p class="mt-0.5 text-[11px] leading-4 text-emerald-700">各项占比合计 {{ bonusWeightTotal }}%；实际加分按证据得分比例计算，最终总分封顶100分。</p>
        </div>
        <label class="flex items-center gap-2 text-[12px] text-emerald-900"><span>加分总上限</span><ElInputNumber v-model="weights.bonusCap" class="!w-28" :min="1" :max="20" :step="1" controls-position="right" /><span>分</span></label>
      </div>

      <div class="mt-6 flex flex-wrap items-center justify-between gap-3">
        <div><h4 class="text-[15px] font-semibold text-[#121c2a]">岗位要求</h4><p class="mt-1 text-[12px] text-[#585f6c]">每条要求只在所属维度内分配权重。</p></div>
        <button class="inline-flex items-center gap-2 rounded-md border border-[#0037b0] px-3 py-2 text-[13px] font-semibold text-[#0037b0] hover:bg-[#eff4ff]" type="button" @click="addRequirement"><Plus class="h-4 w-4" />新增要求</button>
      </div>

      <div class="mt-3 grid items-start gap-4 2xl:grid-cols-[minmax(0,1fr)_360px]">
        <div class="space-y-3">
          <div v-for="(item, index) in requirements" :key="item.requirementId || index" :ref="(element) => setRequirementRowRef(element, index)" class="grid gap-3 rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4 lg:grid-cols-12">
            <label class="space-y-1 lg:col-span-5"><span class="text-[11px] text-[#585f6c]">要求内容</span><ElInput :ref="(element) => setRequirementInputRef(element, index)" v-model="item.requirementText" :autosize="{ minRows: 2, maxRows: 4 }" resize="vertical" type="textarea" /></label>
            <label class="space-y-1 lg:col-span-2">
              <span class="flex items-center gap-1 text-[11px] text-[#585f6c]">评分维度<ElTooltip content="决定这条要求归入专业技能、项目实践、工作经历等哪一个评分维度。" placement="top" popper-class="v2-config-tooltip" :show-after="180"><span class="help-trigger"><CircleHelp class="h-3 w-3" /></span></ElTooltip></span>
              <ElSelect v-model="item.category" class="w-full" popper-class="v2-config-select-popper" @change="onRequirementStructureChange(item)"><ElOption v-for="category in categories" :key="category.key" :label="category.label" :value="category.key" /></ElSelect>
            </label>
            <label class="space-y-1 lg:col-span-3" :title="importanceTitle(item.importance)">
              <span class="flex items-center gap-1 text-[11px] text-[#585f6c]">未满足时<ElTooltip content="控制不满足这条要求时的处理：直接淘汰、降级推荐、参与普通评分，或仅保留记录而不影响分数。" placement="top" popper-class="v2-config-tooltip" :show-after="180"><span class="help-trigger"><CircleHelp class="h-3 w-3" /></span></ElTooltip></span>
              <ElSelect v-model="item.importance" class="w-full" popper-class="v2-config-select-popper" @change="onRequirementStructureChange(item)"><ElOption v-for="option in importanceOptions" :key="option.value" :label="option.label" :value="option.value" /></ElSelect>
            </label>
            <button class="self-end rounded-md border border-[#ffdad6] bg-white p-2 text-[#ba1a1a] hover:bg-[#fff8f7] lg:col-span-2" title="删除要求" type="button" @click="removeRequirement(index)"><Trash2 class="mx-auto h-4 w-4" /></button>

            <label class="space-y-1 lg:col-span-5"><span class="text-[11px] text-[#585f6c]">标准目标</span><ElInput v-model="item.canonicalTarget" placeholder="如 Java、大专及以上、广州 / 佛山" /></label>
            <label class="requirement-weight-control space-y-1 lg:col-span-7" :class="item.importance === 'HARD' ? 'opacity-55' : ''" :style="{ '--slider-color': categoryColor(item.category) }">
              <span class="flex items-center justify-between text-[11px] text-[#585f6c]"><span class="flex items-center gap-1">{{ item.importance === 'BONUS' ? '加分池占比' : item.importance === 'HARD' ? '硬门槛' : '维度内权重' }}<ElTooltip :content="item.importance === 'BONUS' ? '表示这条加分项在独立加分池中的占比；所有加分项合计100%。' : item.importance === 'HARD' ? '硬门槛不参与加权总分，未通过时影响推荐资格。' : '表示这条要求在当前评分维度内部的重要程度；同维度合计100%。'" placement="top" popper-class="v2-config-tooltip" :show-after="180"><span class="help-trigger"><CircleHelp class="h-3 w-3" /></span></ElTooltip></span><strong>{{ item.importance === 'HARD' ? 0 : item.localWeight }}%</strong></span>
              <ElSlider :disabled="item.importance === 'HARD'" :model-value="item.importance === 'HARD' ? 0 : item.localWeight" :max="maxRequirementWeight(item)" :min="item.importance === 'HARD' ? 0 : 1" :show-tooltip="false" @input="updateRequirementWeight(item, Number($event))" />
            </label>

            <div class="flex flex-wrap items-center gap-5 text-[12px] text-[#434655] lg:col-span-12">
              <label class="option-check"><input v-model="item.allowRelatedSkill" type="checkbox" /><span>允许相关技能替代</span><ElTooltip content="当简历没有完全相同的技能名称时，可按岗位族配置的技能关系使用相近技能进行折算。" placement="top" popper-class="v2-config-tooltip" :show-after="180"><span class="help-trigger"><CircleHelp class="h-3 w-3" /></span></ElTooltip></label>
              <label class="option-check" :class="item.importance === 'HARD' || item.importance === 'BONUS' ? 'text-[#9a9ca8]' : ''"><input v-model="item.allowAiInference" :disabled="item.importance === 'HARD' || item.importance === 'BONUS'" type="checkbox" /><span>允许 AI 推断有限参与</span><ElTooltip content="只有明确证据和相关技能都无法命中时，才允许AI根据原文作有限推断；推断不能通过硬门槛，得分上限由管理员控制。" placement="top" popper-class="v2-config-tooltip" :show-after="180"><span class="help-trigger"><CircleHelp class="h-3 w-3" /></span></ElTooltip></label>
              <span v-if="item.sourceStatus" class="rounded bg-white px-2 py-1 text-[11px] text-[#747686]">来源 {{ item.sourceStatus }}</span>
            </div>
          </div>
        </div>

        <aside class="sticky top-4 rounded-lg border border-[#c7d7f4] bg-white p-4 shadow-[0_12px_30px_rgba(18,28,42,0.10)]">
          <div class="flex items-start justify-between gap-3">
            <div><h4 class="text-[15px] font-semibold text-[#121c2a]">要求权重分布</h4><p class="mt-1 text-[11px] text-[#747686]">当前维度内合计 {{ chartTotal }}%</p></div>
            <ElSelect v-model="chartCategory" class="!w-32" popper-class="v2-config-select-popper"><ElOption v-for="category in categories" :key="category.key" :label="category.label" :value="category.key" /></ElSelect>
          </div>
          <div v-if="chartRows.length" class="relative mt-3 h-[320px]">
            <VChart class="h-full w-full" :option="requirementChartOption" autoresize />
            <div class="pointer-events-none absolute inset-0 grid place-items-center text-center"><div><strong class="block text-[22px] text-[#121c2a]">{{ chartTotal }}%</strong><span class="text-[10px] text-[#747686]">维度内合计</span></div></div>
          </div>
          <div v-else class="mt-3 grid h-[260px] place-items-center text-[13px] text-[#747686]">该维度暂无评分要求</div>
        </aside>
      </div>

      <p v-if="errorText" class="mt-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-[12px] text-red-700">{{ errorText }}</p>
    </template>

    <Teleport to="body">
      <div
        v-if="requirementPendingDelete"
        class="fixed inset-0 z-[80] flex items-center justify-center bg-[#121c2a]/45 px-4 py-8 backdrop-blur-[2px]"
        role="dialog"
        aria-modal="true"
        aria-labelledby="delete-requirement-title"
        @click.self="closeRequirementDeleteDialog"
      >
        <section class="w-full max-w-[480px] overflow-hidden rounded-lg border border-[#ffdad6] bg-white shadow-2xl">
          <div class="flex items-start gap-4 border-b border-[#ffdad6] bg-[#fff8f7] px-6 py-5">
            <div class="grid h-11 w-11 shrink-0 place-items-center rounded-lg bg-[#ffdad6] text-[#ba1a1a]">
              <Trash2 class="h-5 w-5" />
            </div>
            <div class="min-w-0 flex-1">
              <h3 id="delete-requirement-title" class="text-[18px] font-bold leading-7 text-[#121c2a]">删除岗位要求</h3>
              <p class="mt-1 text-[13px] leading-5 text-[#434655]">该要求将从当前岗位标准中移除。</p>
            </div>
            <button
              type="button"
              class="grid h-8 w-8 shrink-0 place-items-center rounded text-[#747686] transition hover:bg-white hover:text-[#121c2a]"
              title="关闭"
              @click="closeRequirementDeleteDialog"
            >
              <X class="h-5 w-5" />
            </button>
          </div>

          <div class="space-y-4 px-6 py-5">
            <div class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-4">
              <p class="text-[12px] font-semibold leading-5 text-[#585f6c]">即将删除</p>
              <p class="mt-1 break-words text-[15px] font-bold leading-6 text-[#121c2a]">
                {{ requirementPendingDelete.requirementText || requirementPendingDelete.canonicalTarget || '该岗位要求' }}
              </p>
              <span class="mt-3 inline-flex rounded-md bg-white px-2.5 py-1 text-[12px] font-semibold text-[#0037b0] ring-1 ring-[#d9e3f6]">
                {{ requirementPendingDeleteCategory }}
              </span>
            </div>

            <div class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-3">
              <p class="text-[13px] font-semibold leading-5 text-[#ba1a1a]">删除后仍需点击页面顶部“保存全部修改”，才会正式生效。</p>
            </div>
          </div>

          <div class="flex justify-end gap-3 border-t border-[#c4c5d7]/50 bg-[#f9fafb] px-6 py-4">
            <button
              type="button"
              class="rounded-lg border border-[#c4c5d7] bg-white px-5 py-2.5 text-[14px] font-semibold text-[#434655] transition hover:bg-[#f8f9ff]"
              @click="closeRequirementDeleteDialog"
            >
              取消
            </button>
            <button
              type="button"
              class="inline-flex items-center gap-2 rounded-lg bg-[#ba1a1a] px-5 py-2.5 text-[14px] font-semibold text-white shadow-sm transition hover:bg-[#9f1111]"
              @click="confirmRequirementDeletion"
            >
              <Trash2 class="h-4 w-4" />
              确认删除
            </button>
          </div>
        </section>
      </div>
    </Teleport>
  </section>
</template>

<style scoped>
.help-trigger {
  display: inline-grid;
  width: 20px;
  height: 20px;
  flex: none;
  place-items: center;
  border: 0;
  border-radius: 50%;
  color: #6b7280;
  background: transparent;
  transition: color 160ms ease, background-color 160ms ease;
}

.help-trigger:hover {
  color: #174ea6;
  background: #e8f0ff;
}

.v2-config-panel :deep(.el-select__wrapper),
.v2-config-panel :deep(.el-input__wrapper) {
  min-height: 38px;
  border-radius: 7px;
  background: #ffffff;
  box-shadow: 0 0 0 1px #cbd5e1 inset, 0 1px 2px rgba(18, 28, 42, 0.04);
  transition: box-shadow 160ms ease, background-color 160ms ease;
}

.v2-config-panel :deep(.el-select__wrapper:hover),
.v2-config-panel :deep(.el-input__wrapper:hover) {
  box-shadow: 0 0 0 1px #7fa2eb inset, 0 2px 7px rgba(23, 78, 166, 0.08);
}

.v2-config-panel :deep(.el-select__wrapper.is-focused),
.v2-config-panel :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 2px #246bfd inset, 0 0 0 3px rgba(36, 107, 253, 0.12);
}

.audience-select :deep(.el-select__wrapper) {
  padding-left: 11px;
}

.audience-select :deep(.el-select__prefix) {
  margin-right: 7px;
}

.audience-select__prefix {
  color: #52709f;
  transition: color 160ms ease;
}

.audience-select :deep(.el-select__wrapper.is-focused) .audience-select__prefix {
  color: #246bfd;
}

.v2-config-panel :deep(.el-textarea__inner) {
  border: 0;
  border-radius: 7px;
  color: #121c2a;
  background: #ffffff;
  box-shadow: 0 0 0 1px #cbd5e1 inset, 0 1px 2px rgba(18, 28, 42, 0.04);
  transition: box-shadow 160ms ease;
}

.v2-config-panel :deep(.el-textarea__inner:hover) {
  box-shadow: 0 0 0 1px #7fa2eb inset, 0 2px 7px rgba(23, 78, 166, 0.08);
}

.v2-config-panel :deep(.el-textarea__inner:focus) {
  box-shadow: 0 0 0 2px #246bfd inset, 0 0 0 3px rgba(36, 107, 253, 0.12);
}

.v2-config-panel :deep(.el-input-number__decrease),
.v2-config-panel :deep(.el-input-number__increase) {
  color: #526174;
  background: #f4f7fc;
  border-color: #d8e1ef;
}

.dimension-weight-card :deep(.el-slider),
.requirement-weight-control :deep(.el-slider) {
  --el-slider-main-bg-color: var(--slider-color, #246bfd);
  --el-slider-runway-bg-color: #d8e1ef;
  --el-slider-stop-bg-color: #d8e1ef;
  --el-slider-disabled-color: #aeb9c9;
}

.dimension-weight-card :deep(.el-slider__runway),
.requirement-weight-control :deep(.el-slider__runway),
.dimension-weight-card :deep(.el-slider__bar),
.requirement-weight-control :deep(.el-slider__bar) {
  height: 6px;
  border-radius: 999px;
}

.dimension-weight-card :deep(.el-slider__bar),
.requirement-weight-control :deep(.el-slider__bar) {
  box-shadow: 0 2px 6px color-mix(in srgb, var(--slider-color, #246bfd) 32%, transparent);
}

.dimension-weight-card :deep(.el-slider__button),
.requirement-weight-control :deep(.el-slider__button) {
  width: 16px;
  height: 16px;
  border: 3px solid var(--slider-color, #246bfd);
  background: #ffffff;
  box-shadow: 0 2px 7px rgba(18, 28, 42, 0.2);
}

.dimension-weight-card :deep(.el-slider__button-wrapper),
.requirement-weight-control :deep(.el-slider__button-wrapper) {
  top: -14px;
}

.option-check {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  user-select: none;
}

.option-check input[type='checkbox'] {
  display: grid;
  width: 16px;
  height: 16px;
  flex: none;
  appearance: none;
  cursor: pointer;
  place-content: center;
  border: 1px solid #aab7c8;
  border-radius: 4px;
  background: #ffffff;
  transition: border-color 150ms ease, background-color 150ms ease, box-shadow 150ms ease;
}

.option-check input[type='checkbox']::before {
  width: 8px;
  height: 5px;
  content: '';
  transform: rotate(-45deg) scale(0);
  transform-origin: center;
  border-bottom: 2px solid #ffffff;
  border-left: 2px solid #ffffff;
  transition: transform 120ms ease;
}

.option-check input[type='checkbox']:checked {
  border-color: #246bfd;
  background: #246bfd;
  box-shadow: 0 0 0 3px rgba(36, 107, 253, 0.12);
}

.option-check input[type='checkbox']:checked::before {
  transform: rotate(-45deg) scale(1);
}

.option-check input[type='checkbox']:disabled {
  cursor: not-allowed;
  border-color: #cbd5e1;
  background: #e5e7eb;
  box-shadow: none;
}

:global(.v2-config-select-popper.el-popper) {
  overflow: hidden;
  border: 1px solid #d3deef;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 14px 34px rgba(37, 52, 78, 0.14), 0 3px 8px rgba(37, 52, 78, 0.08);
}

:global(.v2-config-select-popper .el-select-dropdown__list) {
  padding: 6px;
}

:global(.v2-config-select-popper .el-select-dropdown__item) {
  height: 38px;
  margin: 2px 0;
  padding: 0 12px;
  border-radius: 6px;
  color: #434655;
  font-size: 13px;
  font-weight: 500;
  line-height: 38px;
}

:global(.v2-config-select-popper .el-select-dropdown__item:hover),
:global(.v2-config-select-popper .el-select-dropdown__item.is-hovering) {
  color: #174ea6;
  background: #f1f5fc;
}

:global(.v2-config-select-popper .el-select-dropdown__item.is-selected) {
  color: #174ea6;
  background: #eaf2ff;
  font-weight: 700;
}

:global(.v2-audience-select-popper.el-popper) {
  min-width: 310px;
  max-width: calc(100vw - 24px);
  margin-top: 4px;
}

:global(.v2-audience-select-popper .el-select-dropdown__list) {
  padding: 7px;
}

:global(.v2-audience-select-popper .el-select-dropdown__item) {
  height: auto;
  min-height: 58px;
  margin: 2px 0;
  padding: 7px 9px;
  border: 1px solid transparent;
  line-height: normal;
  transition: border-color 150ms ease, background-color 150ms ease, box-shadow 150ms ease;
}

:global(.v2-audience-select-popper .el-select-dropdown__item:hover),
:global(.v2-audience-select-popper .el-select-dropdown__item.is-hovering) {
  color: #174ea6;
  border-color: transparent;
  background: #f1f5fc;
}

:global(.v2-audience-select-popper .el-select-dropdown__item.is-selected) {
  color: #174ea6;
  border-color: transparent;
  background: #eaf2ff;
  font-weight: 700;
}

.audience-option {
  display: flex;
  width: 100%;
  min-width: 0;
  align-items: center;
  gap: 10px;
}

.audience-option__icon {
  display: inline-grid;
  width: 32px;
  height: 32px;
  flex: none;
  place-items: center;
  border-radius: 7px;
  color: #52709f;
  background: #edf2f9;
  transition: color 150ms ease, background-color 150ms ease;
}

.audience-option__icon--graduate {
  color: #0f6b62;
  background: #e7f7f3;
}

.audience-option__icon--experienced {
  color: #6a4cac;
  background: #f1edfb;
}

:global(.v2-audience-select-popper .el-select-dropdown__item.is-selected) .audience-option__icon {
  color: #174ea6;
  background: #dce9ff;
}

.audience-option__copy {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 3px;
}

.audience-option__label {
  overflow: hidden;
  color: inherit;
  font-size: 13px;
  font-weight: 650;
  line-height: 18px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.audience-option__description {
  overflow: hidden;
  color: #778397;
  font-size: 11px;
  font-weight: 400;
  line-height: 16px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.audience-option__check {
  flex: none;
  margin-right: 2px;
  color: #246bfd;
  stroke-width: 2.5;
}

:global(.v2-config-select-popper .el-popper__arrow) {
  display: none;
}

:global(.v2-config-tooltip.el-popper.is-dark) {
  max-width: 320px;
  padding: 10px 12px;
  border: 1px solid #b9c9e6;
  border-radius: 7px;
  color: #263244;
  background: #ffffff;
  box-shadow: 0 12px 30px rgba(18, 28, 42, 0.16);
  font-size: 12px;
  font-weight: 500;
  line-height: 1.65;
}

:global(.v2-config-tooltip.el-popper.is-dark .el-popper__arrow::before) {
  border-color: #b9c9e6;
  background: #ffffff;
}
</style>

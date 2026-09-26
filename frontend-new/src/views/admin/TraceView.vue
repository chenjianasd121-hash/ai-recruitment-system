<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElOption, ElSelect, ElSlider } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import {
  CircleHelp,
  Plus,
  RotateCcw,
  Save,
  SlidersHorizontal,
  Trash2
} from 'lucide-vue-next'
import HelpTooltip from '@/components/common/HelpTooltip.vue'
import { adminApi } from '@/services/api/adminApi'

type WeightGroupKey = 'evidenceQualityWeights' | 'recommendedDimensionWeights'

const algorithm = ref<Record<string, any>>({
  inferredEvidenceMaxScore: 35,
  defaultProfileCode: '',
  profiles: []
})
const selectedProfileCode = ref('')
const algorithmLoading = ref(false)
const algorithmSaving = ref(false)
const algorithmResetting = ref(false)

const selectedProfile = computed<Record<string, any> | null>(() =>
  (algorithm.value.profiles || []).find((item: Record<string, any>) => item.code === selectedProfileCode.value) || null
)
const selectedEvidenceWeightTotal = computed(() => totalOf(selectedProfile.value?.evidenceQualityWeights))
const selectedDimensionWeightTotal = computed(() => totalOf(selectedProfile.value?.recommendedDimensionWeights))

const sectionHelp = {
  evidence: '证据质量占比决定系统如何评价一条简历证据本身是否可靠、深入且有价值。五项合计固定为100%，拖动任意一项时，其余项目会自动重新分配。它不会直接替代岗位权重，而是先算出每条技能或经历证据的质量分。',
  dimension: '模板推荐维度是管理员为不同岗位族提供的默认总分结构，例如技术岗位通常更看重技能和项目。企业创建岗位时会以此作为初始值，之后仍可根据具体岗位调整。六项合计固定为100%。',
  source: '证据来源上限用于限制不同来源能够获得的最高分，防止只有技能栏自述或课程练习的证据获得与正式工作、完整项目相同的可信度。该值是得分天花板，不代表证据一定能达到这个分数。',
  relation: '通用关系系数用于折算岗位要求技能与候选人技能之间的关系。最终技能证据分会乘以该系数，例如同族技能系数0.8表示最多保留原证据分的80%。岗位族定向关系可以覆盖这里的通用值。',
  directed: '岗位族定向技能关系用于描述有方向的技能迁移，格式为“岗位要求技能<-候选人已有技能”。例如“postgresql<-mysql=0.6”表示岗位要求PostgreSQL时，MySQL证据可按60%折算；反方向需要单独配置。',
  inference: '只有明确字段、同义词、相关技能和图关系都没有找到证据时，AI推断才可以有限参与。这里设置AI推断证据的最高得分；硬门槛永远不能由AI推断通过。',
  practiceCap: '开启后，项目实践证据除了按项目相关性、完整度、职责、复杂度和成果计算，还会受到“证据来源上限”限制。关闭时，完整项目可以直接按项目公式获得0到100分。',
  practiceStacking: '开启后，同一项目实践要求可以组合多条相关证据，最强证据提供主体分，后续证据只提供有限增益。关闭时只采用最强的一条实践证据，避免重复项目把分数叠得过高。'
}

const sectionSummary = {
  evidence: '决定每条简历证据本身的质量与可信程度。',
  dimension: '决定该岗位族默认更看重哪些匹配维度。',
  source: '限制不同证据来源能够获得的最高分。',
  relation: '折算相近技能对岗位要求的实际支持程度。'
}

const evidenceMetrics = [
  { key: 'useDepth', label: '使用深度', description: '衡量候选人只是了解或使用过，还是能够独立完成、优化设计或主导标准化。占比越高，实际掌握深度越影响证据质量。' },
  { key: 'responsibility', label: '个人职责', description: '衡量候选人在经历中的角色是协助、参与、独立负责、核心开发还是主导。用于避免把团队成果全部算到个人身上。' },
  { key: 'outcome', label: '成果', description: '衡量证据是否有完成、上线、稳定运行、效率提升或量化业务结果。明确且可衡量的成果会获得更高评价。' },
  { key: 'recency', label: '时间', description: '衡量这项能力最近是否仍在使用。近期证据通常更能代表当前能力，较久远的经历会适度降低影响。' },
  { key: 'verification', label: '可验证性', description: '衡量信息来自普通自述、简历原文、用户确认、测评结果还是人工审核。越容易核验，证据可信度越高。' }
]
const dimensionMetrics = [
  { key: 'SKILL', label: '专业技能', description: '岗位明确要求的知识、工具、方法或专业能力，例如Java、会计核算、临床护理或数控编程。' },
  { key: 'PRACTICE', label: '项目实践', description: '候选人在项目、作品、业务场景、实习或正式工作中实际运用能力的完整程度与成果。' },
  { key: 'EXPERIENCE', label: '工作经历', description: '正式工作或岗位允许计入的实习经历，包括相关方向、有效时长和经历性质。' },
  { key: 'EDUCATION', label: '学历专业', description: '学历层级与专业方向的适配程度。岗位不要求学历或专业时，可由企业将该维度设为0。' },
  { key: 'CITY', label: '地点意向', description: '候选人的期望城市、当前城市、搬迁意愿与岗位地点的适配程度，也可以只作为硬门槛而不参与总分。' },
  { key: 'QUALIFICATION', label: '资格证书', description: '岗位相关证书、执业资格、职称、奖项或测评结果。受监管行业通常会提高这一维度。' }
]
const sourceCaps = [
  { key: 'AI_INFERRED', label: 'AI 推断', description: '系统根据已有原文作出的有限推断，不等同于候选人明确声明，且不能通过硬门槛。' },
  { key: 'SKILL_CLAIM', label: '技能栏', description: '只在技能清单或自我评价中出现名称，缺少项目、职责和成果上下文的自述证据。' },
  { key: 'COURSE', label: '课程练习', description: '来自课程作业、课堂练习、培训实验或入门练习，能证明接触和基础应用，但通常缺少真实业务复杂度。' },
  { key: 'PROJECT', label: '完整项目', description: '来自结构完整、职责明确、可运行或已交付的项目、作品、竞赛或业务实践。' },
  { key: 'WORK', label: '工作/实习', description: '来自正式工作或实习中的真实职责与业务交付，通常具有较高场景真实性。' },
  { key: 'ASSESSMENT', label: '测评/人工确认', description: '来自专业测评、材料核验、用户确认或管理员审核的证据，可信度最高。' },
  { key: 'DEFAULT', label: '其他证据', description: '无法归入以上来源的证据使用此默认上限，避免未知来源获得过高分数。' }
]
const relationCoefficients = [
  { key: 'EXACT', label: '精确', description: '岗位要求与候选人技能为同一标准技能，例如岗位要求Java，证据也是Java。通常不折损。' },
  { key: 'ALIAS', label: '同义', description: '名称不同但实际指向同一能力，例如RESTful API与REST接口开发。通常接近精确匹配。' },
  { key: 'FAMILY', label: '同族', description: '属于同一技术或专业能力族，知识基础相近但并非完全相同，需要一定折算。' },
  { key: 'TRANSFERABLE', label: '可迁移', description: '能力具有明确迁移基础，但候选人仍需学习岗位目标技能，因此只保留部分证据分。' },
  { key: 'RELATED', label: '相关', description: '仅存在业务、概念或工具链上的弱相关，不能视为已经掌握岗位要求。' },
  { key: 'NONE', label: '无关系', description: '没有可解释的技能关系，不应由该证据支持岗位要求，系数应保持为0。' }
]

function totalOf(source?: Record<string, unknown>) {
  return Object.values(source || {}).reduce<number>((sum, item) => sum + Number(item || 0), 0)
}

function numericValue(value: unknown) {
  const number = Number(value || 0)
  return Number.isFinite(number) ? number : 0
}

function formatCoefficient(value: unknown) {
  return numericValue(value).toFixed(2).replace(/0+$/, '').replace(/\.$/, '')
}

function updateBalancedWeight(groupKey: WeightGroupKey, changedKey: string, value: number, keys: string[]) {
  const profile = selectedProfile.value
  if (!profile) return
  const group = profile[groupKey] ||= {}
  const target = Math.max(0, Math.min(100, Math.round(value)))
  const otherKeys = keys.filter(key => key !== changedKey)
  const remaining = 100 - target
  const currentTotal = otherKeys.reduce((sum, key) => sum + numericValue(group[key]), 0)
  const rawValues = otherKeys.map((key) => ({
    key,
    value: currentTotal > 0 ? numericValue(group[key]) / currentTotal * remaining : remaining / otherKeys.length
  }))
  const nextValues = rawValues.map(item => ({ ...item, rounded: Math.floor(item.value) }))
  let remainder = remaining - nextValues.reduce((sum, item) => sum + item.rounded, 0)
  nextValues
    .slice()
    .sort((left, right) => (right.value - right.rounded) - (left.value - left.rounded))
    .forEach((item) => {
      if (remainder <= 0) return
      const targetItem = nextValues.find(candidate => candidate.key === item.key)
      if (targetItem) targetItem.rounded += 1
      remainder -= 1
    })
  group[changedKey] = target
  nextValues.forEach(item => { group[item.key] = item.rounded })
}

function setProfileValue(groupKey: 'sourceCaps' | 'relationCoefficients', key: string, value: number) {
  if (!selectedProfile.value) return
  const group = selectedProfile.value[groupKey] ||= {}
  group[key] = groupKey === 'sourceCaps'
    ? Math.max(0, Math.min(100, Math.round(value)))
    : Math.max(0, Math.min(1, Math.round(value * 100) / 100))
}

async function loadAlgorithm() {
  algorithmLoading.value = true
  try {
    algorithm.value = await adminApi.v2AlgorithmConfig() as Record<string, any>
    selectedProfileCode.value = String(
      algorithm.value.defaultProfileCode || algorithm.value.profiles?.[0]?.code || ''
    )
  } catch {
    ElMessage.error('算法治理配置加载失败')
  } finally {
    algorithmLoading.value = false
  }
}

async function saveAlgorithm() {
  const inferredMax = Number(algorithm.value.inferredEvidenceMaxScore)
  if (!Number.isFinite(inferredMax) || inferredMax < 0 || inferredMax > 100) {
    ElMessage.error('AI 推断证据最高得分必须在 0-100 之间')
    return
  }
  for (const profile of algorithm.value.profiles || []) {
    if (totalOf(profile.evidenceQualityWeights) !== 100 || totalOf(profile.recommendedDimensionWeights) !== 100) {
      ElMessage.error(`${profile.name || profile.code}的证据占比和推荐维度必须分别合计 100%`)
      return
    }
  }
  algorithmSaving.value = true
  try {
    algorithm.value.inferredEvidenceMaxScore = Math.round(inferredMax)
    algorithm.value = await adminApi.updateV2AlgorithmConfig(algorithm.value) as Record<string, any>
    selectedProfileCode.value = String(
      algorithm.value.profiles?.find((item: Record<string, any>) => item.code === selectedProfileCode.value)?.code
      || algorithm.value.defaultProfileCode
      || ''
    )
    ElMessage.success('算法治理配置已保存')
  } catch {
    ElMessage.error('算法治理配置保存失败')
  } finally {
    algorithmSaving.value = false
  }
}

async function resetAlgorithm() {
  algorithmResetting.value = true
  try {
    algorithm.value = await adminApi.resetV2AlgorithmConfig() as Record<string, any>
    selectedProfileCode.value = String(
      algorithm.value.defaultProfileCode || algorithm.value.profiles?.[0]?.code || ''
    )
    ElMessage.success('算法治理配置已恢复默认')
  } catch {
    ElMessage.error('算法治理配置恢复失败')
  } finally {
    algorithmResetting.value = false
  }
}

function addDirectedRelation() {
  if (!selectedProfile.value) return
  const relations = selectedProfile.value.directedRelationOverrides ||= {}
  let index = 1
  let key = '岗位技能<-候选技能'
  while (key in relations) key = `岗位技能${++index}<-候选技能${index}`
  relations[key] = 0.4
}

function renameDirectedRelation(oldKey: string, event: Event) {
  if (!selectedProfile.value) return
  const nextKey = String((event.target as HTMLInputElement).value || '').trim()
  if (!nextKey || nextKey === oldKey) return
  const relations = selectedProfile.value.directedRelationOverrides ||= {}
  relations[nextKey] = relations[oldKey]
  delete relations[oldKey]
}

function setDirectedRelationValue(key: string, value: number) {
  if (!selectedProfile.value?.directedRelationOverrides) return
  selectedProfile.value.directedRelationOverrides[key] = Math.max(0, Math.min(1, Math.round(value * 100) / 100))
}

function removeDirectedRelation(key: string) {
  if (selectedProfile.value?.directedRelationOverrides) {
    delete selectedProfile.value.directedRelationOverrides[key]
  }
}

onMounted(() => { void loadAlgorithm() })
</script>

<template>
  <div class="trace-governance min-h-full bg-gray-50 px-4 py-6 sm:px-6 lg:px-8">
    <div class="mx-auto max-w-[1500px]">
      <header>
        <h2 class="text-3xl font-extrabold leading-tight text-slate-950">匹配规则配置</h2>
        <p class="mt-1 text-[13px] font-medium text-slate-600">统一管理证据公式与岗位族模板。</p>
      </header>

      <section class="mt-6 rounded-lg border border-gray-100 bg-white p-6 shadow-sm">
        <div class="flex flex-wrap items-start justify-between gap-4">
          <div class="flex min-w-0 items-start gap-3">
            <div class="grid h-10 w-10 place-items-center rounded-lg bg-blue-50 text-primary">
              <SlidersHorizontal class="h-5 w-5" />
            </div>
            <div>
              <h3 class="text-lg font-extrabold text-slate-950">算法治理</h3>
              <p class="mt-1 text-xs leading-5 text-slate-600">平台控制底层证据质量与岗位族模板；企业只确认岗位标准和岗位内权重。</p>
            </div>
          </div>
          <div class="flex w-full flex-wrap gap-2 sm:w-auto">
            <button type="button" class="inline-flex flex-1 items-center justify-center gap-2 rounded-md border border-gray-200 px-3 py-2 text-xs font-bold text-slate-700 hover:bg-gray-50 disabled:opacity-60 sm:flex-none" :disabled="algorithmResetting" @click="resetAlgorithm">
              <RotateCcw class="h-4 w-4" />{{ algorithmResetting ? '恢复中' : '恢复默认' }}
            </button>
            <button type="button" class="inline-flex flex-1 items-center justify-center gap-2 rounded-md bg-primary px-3 py-2 text-xs font-bold text-white hover:opacity-90 disabled:opacity-60 sm:flex-none" :disabled="algorithmSaving || algorithmLoading" @click="saveAlgorithm">
              <Save class="h-4 w-4" />{{ algorithmSaving ? '保存中' : '保存配置' }}
            </button>
          </div>
        </div>

        <div class="mt-6 grid items-center gap-4 border-t border-gray-100 pt-5 md:grid-cols-[250px_minmax(0,1fr)_70px]">
          <div>
            <div class="flex items-center gap-1.5">
              <p class="text-sm font-bold text-slate-950">AI 推断证据最高得分</p>
              <HelpTooltip :content="sectionHelp.inference">
                <button aria-label="查看AI推断证据说明" class="help-trigger" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
              </HelpTooltip>
            </div>
            <p class="mt-1 text-[11px] text-slate-500">硬门槛始终不能由 AI 推断通过</p>
          </div>
          <ElSlider v-model="algorithm.inferredEvidenceMaxScore" class="metric-slider inference-slider" :max="100" :min="0" :show-tooltip="false" />
          <span class="parameter-value">{{ Math.round(numericValue(algorithm.inferredEvidenceMaxScore)) }} 分</span>
        </div>

        <div class="mt-5 grid gap-3 border-t border-gray-100 pt-5 md:grid-cols-2">
          <label class="space-y-1.5">
            <span class="text-[11px] font-bold text-slate-500">正在编辑</span>
            <ElSelect v-model="selectedProfileCode" class="governance-select w-full" popper-class="trace-governance-select-popper">
              <ElOption v-for="profile in algorithm.profiles || []" :key="profile.code" :label="`${profile.name} (${profile.code})`" :value="profile.code" />
            </ElSelect>
          </label>
          <label class="space-y-1.5">
            <span class="text-[11px] font-bold text-slate-500">平台默认模板</span>
            <ElSelect v-model="algorithm.defaultProfileCode" class="governance-select w-full" popper-class="trace-governance-select-popper">
              <ElOption v-for="profile in algorithm.profiles || []" :key="profile.code" :label="profile.name" :value="profile.code" />
            </ElSelect>
          </label>
        </div>

        <template v-if="selectedProfile">
          <div class="mt-6 grid gap-x-10 gap-y-8 border-t border-gray-100 pt-6 xl:grid-cols-2">
            <section class="parameter-section">
              <div class="section-heading">
                <div class="section-title">
                  <div class="flex items-center gap-1.5">
                    <h4>证据质量占比</h4>
                    <HelpTooltip :content="sectionHelp.evidence">
                      <button aria-label="查看证据质量占比说明" class="help-trigger" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
                    </HelpTooltip>
                  </div>
                  <p>{{ sectionSummary.evidence }}</p>
                </div>
                <span :class="selectedEvidenceWeightTotal === 100 ? 'text-emerald-700' : 'text-red-600'">合计 {{ selectedEvidenceWeightTotal }}%</span>
              </div>
              <div class="parameter-list">
                <div v-for="metric in evidenceMetrics" :key="metric.key" class="parameter-row">
                  <div class="parameter-name"><span>{{ metric.label }}</span><HelpTooltip :content="metric.description"><button :aria-label="`查看${metric.label}说明`" class="help-trigger help-trigger--small" type="button"><CircleHelp class="h-3 w-3" /></button></HelpTooltip></div>
                  <ElSlider class="metric-slider evidence-slider" :model-value="numericValue(selectedProfile.evidenceQualityWeights[metric.key])" :max="100" :min="0" :show-tooltip="false" @input="updateBalancedWeight('evidenceQualityWeights', metric.key, Number($event), evidenceMetrics.map(item => item.key))" />
                  <span class="parameter-value">{{ Math.round(numericValue(selectedProfile.evidenceQualityWeights[metric.key])) }}%</span>
                </div>
              </div>
            </section>

            <section class="parameter-section">
              <div class="section-heading">
                <div class="section-title">
                  <div class="flex items-center gap-1.5">
                    <h4>模板推荐维度</h4>
                    <HelpTooltip :content="sectionHelp.dimension">
                      <button aria-label="查看模板推荐维度说明" class="help-trigger" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
                    </HelpTooltip>
                  </div>
                  <p>{{ sectionSummary.dimension }}</p>
                </div>
                <span :class="selectedDimensionWeightTotal === 100 ? 'text-emerald-700' : 'text-red-600'">合计 {{ selectedDimensionWeightTotal }}%</span>
              </div>
              <div class="parameter-list">
                <div v-for="metric in dimensionMetrics" :key="metric.key" class="parameter-row">
                  <div class="parameter-name"><span>{{ metric.label }}</span><HelpTooltip :content="metric.description"><button :aria-label="`查看${metric.label}说明`" class="help-trigger help-trigger--small" type="button"><CircleHelp class="h-3 w-3" /></button></HelpTooltip></div>
                  <ElSlider class="metric-slider dimension-slider" :model-value="numericValue(selectedProfile.recommendedDimensionWeights[metric.key])" :max="100" :min="0" :show-tooltip="false" @input="updateBalancedWeight('recommendedDimensionWeights', metric.key, Number($event), dimensionMetrics.map(item => item.key))" />
                  <span class="parameter-value">{{ Math.round(numericValue(selectedProfile.recommendedDimensionWeights[metric.key])) }}%</span>
                </div>
              </div>
            </section>

            <section class="parameter-section">
              <div class="section-heading">
                <div class="section-title">
                  <div class="flex items-center gap-1.5">
                    <h4>证据来源上限</h4>
                    <HelpTooltip :content="sectionHelp.source">
                      <button aria-label="查看证据来源上限说明" class="help-trigger" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
                    </HelpTooltip>
                  </div>
                  <p>{{ sectionSummary.source }}</p>
                </div>
              </div>
              <div class="parameter-list">
                <div v-for="item in sourceCaps" :key="item.key" class="parameter-row">
                  <div class="parameter-name"><span>{{ item.label }}</span><HelpTooltip :content="item.description"><button :aria-label="`查看${item.label}说明`" class="help-trigger help-trigger--small" type="button"><CircleHelp class="h-3 w-3" /></button></HelpTooltip></div>
                  <ElSlider class="metric-slider source-slider" :model-value="numericValue(selectedProfile.sourceCaps[item.key])" :max="100" :min="0" :show-tooltip="false" @input="setProfileValue('sourceCaps', item.key, Number($event))" />
                  <span class="parameter-value">{{ Math.round(numericValue(selectedProfile.sourceCaps[item.key])) }}</span>
                </div>
              </div>
            </section>

            <section class="parameter-section">
              <div class="section-heading">
                <div class="section-title">
                  <div class="flex items-center gap-1.5">
                    <h4>通用关系系数</h4>
                    <HelpTooltip :content="sectionHelp.relation">
                      <button aria-label="查看通用关系系数说明" class="help-trigger" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
                    </HelpTooltip>
                  </div>
                  <p>{{ sectionSummary.relation }}</p>
                </div>
              </div>
              <div class="parameter-list">
                <div v-for="item in relationCoefficients" :key="item.key" class="parameter-row">
                  <div class="parameter-name"><span>{{ item.label }}</span><HelpTooltip :content="item.description"><button :aria-label="`查看${item.label}说明`" class="help-trigger help-trigger--small" type="button"><CircleHelp class="h-3 w-3" /></button></HelpTooltip></div>
                  <ElSlider class="metric-slider relation-slider" :model-value="numericValue(selectedProfile.relationCoefficients[item.key])" :max="1" :min="0" :step="0.05" :show-tooltip="false" @input="setProfileValue('relationCoefficients', item.key, Number($event))" />
                  <span class="parameter-value">{{ formatCoefficient(selectedProfile.relationCoefficients[item.key]) }}</span>
                </div>
              </div>
            </section>
          </div>

          <section class="mt-6 border-t border-gray-100 pt-6">
            <div class="mb-3 flex items-center justify-between gap-3">
              <div>
                <div class="flex items-center gap-1.5">
                  <h4 class="text-sm font-extrabold text-slate-950">岗位族定向技能关系</h4>
                  <HelpTooltip :content="sectionHelp.directed">
                    <button aria-label="查看岗位族定向技能关系说明" class="help-trigger" type="button"><CircleHelp class="h-3.5 w-3.5" /></button>
                  </HelpTooltip>
                </div>
                <p class="mt-1 text-[11px] text-slate-500">格式：岗位要求技能&lt;-候选技能</p>
              </div>
              <button type="button" class="inline-flex items-center gap-1 rounded-md border border-gray-200 px-2.5 py-1.5 text-xs font-bold text-slate-700 hover:bg-gray-50" @click="addDirectedRelation">
                <Plus class="h-3.5 w-3.5" />新增
              </button>
            </div>
            <div class="grid gap-x-8 gap-y-2 lg:grid-cols-2">
              <div v-for="(_, key) in selectedProfile.directedRelationOverrides || {}" :key="String(key)" class="directed-relation-row">
                <input :value="String(key)" class="min-w-0 rounded-md border border-gray-200 px-3 py-2 text-xs outline-none focus:border-primary" @change="renameDirectedRelation(String(key), $event)" />
                <ElSlider class="metric-slider relation-slider" :model-value="numericValue(selectedProfile.directedRelationOverrides[key])" :max="1" :min="0" :step="0.05" :show-tooltip="false" @input="setDirectedRelationValue(String(key), Number($event))" />
                <span class="parameter-value">{{ formatCoefficient(selectedProfile.directedRelationOverrides[key]) }}</span>
                <button type="button" class="grid h-9 w-9 place-items-center rounded-md border border-red-100 text-red-600 hover:bg-red-50" title="删除定向关系" @click="removeDirectedRelation(String(key))">
                  <Trash2 class="h-4 w-4" />
                </button>
              </div>
            </div>
          </section>

          <div class="mt-5 flex flex-wrap gap-6 border-t border-gray-100 pt-5 text-xs font-bold text-slate-700">
            <label class="option-check"><input v-model="selectedProfile.practiceSourceCapEnabled" type="checkbox" /><span>项目实践启用来源上限</span><HelpTooltip :content="sectionHelp.practiceCap"><button aria-label="查看项目实践来源上限说明" class="help-trigger help-trigger--small" type="button"><CircleHelp class="h-3 w-3" /></button></HelpTooltip></label>
            <label class="option-check"><input v-model="selectedProfile.practiceEvidenceStackingEnabled" type="checkbox" /><span>项目实践启用多证据叠加</span><HelpTooltip :content="sectionHelp.practiceStacking"><button aria-label="查看项目实践多证据叠加说明" class="help-trigger help-trigger--small" type="button"><CircleHelp class="h-3 w-3" /></button></HelpTooltip></label>
          </div>
        </template>
      </section>
    </div>
  </div>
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
  color: #667085;
  background: transparent;
  transition: color 160ms ease, background-color 160ms ease;
}

.help-trigger--small {
  width: 18px;
  height: 18px;
}

.help-trigger:hover {
  color: #174ea6;
  background: #e8f0ff;
}

.trace-governance :deep(.el-select__wrapper) {
  min-height: 40px;
  border-radius: 7px;
  background: #ffffff;
  box-shadow: 0 0 0 1px #cbd5e1 inset, 0 1px 2px rgba(18, 28, 42, 0.04);
  transition: box-shadow 160ms ease, background-color 160ms ease;
}

.trace-governance :deep(.el-select__wrapper:hover) {
  box-shadow: 0 0 0 1px #7fa2eb inset, 0 2px 7px rgba(23, 78, 166, 0.08);
}

.trace-governance :deep(.el-select__wrapper.is-focused) {
  box-shadow: 0 0 0 2px #246bfd inset, 0 0 0 3px rgba(36, 107, 253, 0.12);
}

.parameter-section {
  min-width: 0;
}

.section-heading {
  display: flex;
  min-height: 46px;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}

.section-heading h4 {
  color: #0f172a;
  font-size: 14px;
  font-weight: 800;
}

.section-title p {
  margin-top: 3px;
  color: #7a8494;
  font-size: 11px;
  font-weight: 500;
  line-height: 17px;
}

.section-heading > span {
  margin-top: 2px;
  font-size: 12px;
  font-weight: 800;
}

.parameter-list {
  border-top: 1px solid #e7ecf3;
}

.parameter-row {
  display: grid;
  min-height: 48px;
  grid-template-columns: minmax(118px, 0.75fr) minmax(170px, 1.7fr) 56px;
  align-items: center;
  gap: 14px;
  border-bottom: 1px solid #edf1f6;
}

.parameter-name {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 3px;
  color: #475569;
  font-size: 12px;
  font-weight: 700;
}

.parameter-value {
  display: inline-flex;
  min-width: 52px;
  height: 30px;
  align-items: center;
  justify-content: center;
  border: 1px solid #d9e2ef;
  border-radius: 6px;
  color: #174ea6;
  background: #f7f9fc;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
  font-weight: 800;
}

.metric-slider {
  --trace-slider-color: #246bfd;
}

.inference-slider { --trace-slider-color: #246bfd; }
.evidence-slider { --trace-slider-color: #00a67e; }
.dimension-slider { --trace-slider-color: #246bfd; }
.source-slider { --trace-slider-color: #f59e0b; }
.relation-slider { --trace-slider-color: #7c3aed; }

.trace-governance :deep(.el-slider) {
  --el-slider-main-bg-color: var(--trace-slider-color);
  --el-slider-runway-bg-color: #d8e1ef;
  --el-slider-stop-bg-color: #d8e1ef;
}

.trace-governance :deep(.el-slider__runway),
.trace-governance :deep(.el-slider__bar) {
  height: 6px;
  border-radius: 999px;
}

.trace-governance :deep(.el-slider__bar) {
  box-shadow: 0 2px 7px color-mix(in srgb, var(--trace-slider-color) 30%, transparent);
}

.trace-governance :deep(.el-slider__button) {
  width: 16px;
  height: 16px;
  border: 3px solid var(--trace-slider-color);
  background: #ffffff;
  box-shadow: 0 2px 7px rgba(18, 28, 42, 0.2);
}

.trace-governance :deep(.el-slider__button-wrapper) {
  top: -14px;
}

.directed-relation-row {
  display: grid;
  min-height: 48px;
  grid-template-columns: minmax(150px, 1.5fr) minmax(120px, 1fr) 52px 36px;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid #edf1f6;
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

:global(.trace-governance-select-popper.el-popper) {
  overflow: hidden;
  border: 1px solid #d3deef;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 14px 34px rgba(37, 52, 78, 0.14), 0 3px 8px rgba(37, 52, 78, 0.08);
}

:global(.trace-governance-select-popper .el-select-dropdown__list) {
  padding: 6px;
}

:global(.trace-governance-select-popper .el-select-dropdown__item) {
  height: 38px;
  margin: 2px 0;
  padding: 0 12px;
  border-radius: 6px;
  color: #434655;
  font-size: 13px;
  font-weight: 500;
  line-height: 38px;
}

:global(.trace-governance-select-popper .el-select-dropdown__item:hover),
:global(.trace-governance-select-popper .el-select-dropdown__item.is-hovering) {
  color: #174ea6;
  background: #f1f5fc;
}

:global(.trace-governance-select-popper .el-select-dropdown__item.is-selected) {
  color: #174ea6;
  background: #eaf2ff;
  font-weight: 700;
}

:global(.trace-governance-select-popper .el-popper__arrow) {
  display: none;
}

@media (max-width: 720px) {
  .parameter-row {
    grid-template-columns: minmax(100px, 0.8fr) minmax(110px, 1.4fr) 52px;
    gap: 9px;
  }

  .directed-relation-row {
    grid-template-columns: minmax(0, 1fr) 52px 36px;
  }

  .directed-relation-row :deep(.el-slider) {
    grid-column: 1 / -1;
    grid-row: 2;
  }
}
</style>

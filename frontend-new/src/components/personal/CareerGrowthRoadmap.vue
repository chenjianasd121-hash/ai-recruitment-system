<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  ArrowRight,
  BookOpen,
  CheckCircle2,
  FlaskConical,
  Route,
  Sparkles,
  Target,
  TrendingUp,
  X
} from 'lucide-vue-next'
import type { MatchGap, MatchReasoningChain, MatchReasoningDimension, MatchReasoningPath } from '@/types/job'

interface CoverageOpportunity {
  skill: string
  jobCount: number
  jobNames?: string[]
}

const props = withDefaults(defineProps<{
  jobName: string
  currentScore: number
  matchedSkills: string[]
  missingSkills: string[]
  gapAnalysis: MatchGap[]
  reasoningChain?: MatchReasoningChain
  coverageOpportunities?: CoverageOpportunity[]
}>(), {
  coverageOpportunities: () => []
})

type GrowthStageKind = 'skill' | 'evidence'

interface GrowthStageBase {
  kind: GrowthStageKind
  title: string
  subject: string
  metricText: string
  importance: string
  reason: string
  learningTopics: string[]
  project: string
  recoverableScore: number
  formula: string
}

interface GrowthStage extends GrowthStageBase {
  beforeScore: number
  afterScore: number
}

const open = ref(false)

const skillPaths = computed(() => (props.reasoningChain?.paths || []).filter((path) => !path.group || path.group === 'skill'))
const gapMap = computed(() => {
  const result = new Map<string, MatchGap>()
  for (const gap of props.gapAnalysis || []) result.set(skillKey(gapTitle(gap)), gap)
  return result
})
const missingSkillKeys = computed(() => new Set((props.missingSkills || []).map(skillKey)))

const currentSkills = computed(() => {
  const result: string[] = []
  const seen = new Set<string>()
  const add = (skill: string) => {
    const key = skillKey(skill)
    if (!skill || !key || seen.has(key)) return
    seen.add(key)
    result.push(skill)
  }
  props.matchedSkills.forEach(add)
  for (const path of skillPaths.value) {
    if (path.status === 'MATCHED') add(path.label)
  }
  return result.slice(0, 6)
})

const baseStages = computed<GrowthStageBase[]>(() => {
  const skillStages = skillPaths.value
    .map((path) => skillStageCandidate(path))
    .filter((item): item is GrowthStageBase => Boolean(item))
    .sort((left, right) => importanceRank(left.importance) - importanceRank(right.importance)
      || right.recoverableScore - left.recoverableScore)

  const evidenceStages = buildEvidenceStages()
  return [...skillStages, ...evidenceStages].slice(0, 3)
})

const stages = computed<GrowthStage[]>(() => {
  let score = clampScore(props.currentScore)
  return baseStages.value.map((item) => {
    const beforeScore = score
    const afterScore = clampScore(beforeScore + item.recoverableScore)
    score = afterScore
    return { ...item, beforeScore, afterScore }
  })
})

const projectedScore = computed(() => stages.value.length ? stages.value[stages.value.length - 1].afterScore : clampScore(props.currentScore))
const routeGridWidth = computed(() => 500 + stages.value.length * 250)
const skillStageCount = computed(() => stages.value.filter((stage) => stage.kind === 'skill').length)
const evidenceStageCount = computed(() => stages.value.filter((stage) => stage.kind === 'evidence').length)
const coverageItems = computed(() => props.coverageOpportunities.slice(0, 3))
const hasGrowthContent = computed(() => stages.value.length > 0 || coverageItems.value.length > 0)
const totalCoverageJobs = computed(() => new Set(coverageItems.value.flatMap((item) => item.jobNames || [])).size
  || coverageItems.value.reduce((total, item) => total + item.jobCount, 0))

const compactTitle = computed(() => {
  if (skillStageCount.value && evidenceStageCount.value) return '技能补齐与证据强化同步推进'
  if (skillStageCount.value) return `优先补齐 ${stages.value.filter((stage) => stage.kind === 'skill').map((stage) => stage.subject).join('、')}`
  if (evidenceStageCount.value) return '核心技能已达标，重点补强项目与图谱证据'
  return '核心技能已达标，可继续拓展岗位覆盖'
})

function skillStageCandidate(path: MatchReasoningPath): GrowthStageBase | undefined {
  const skillNode = path.nodes.find((node) => node.stage === 'skill')
  const requirementNode = path.nodes.find((node) => node.stage === 'requirement')
  const contributionNode = path.nodes.find((node) => node.stage === 'contribution')
  const skill = path.label || skillNode?.title || '待提升技能'
  const properties = skillNode?.properties || {}
  const requirementProperties = requirementNode?.properties || {}
  const currentLevel = numeric(properties.candidateLevel)
  const requiredLevel = numeric(properties.requiredLevel, numeric(requirementProperties.requiredLevel, 60))
  const relatedGap = gapMap.value.get(skillKey(skill))
  const genuineGap = path.status === 'MISSING'
    || missingSkillKeys.value.has(skillKey(skill))
    || Boolean(relatedGap)
    || (requiredLevel > 0 && currentLevel < requiredLevel)
  if (!genuineGap) return undefined

  const lost = numeric(path.lostContribution, Math.max(0, numeric(path.potentialContribution) - numeric(path.contribution)))
  const importance = String(relatedGap?.importance || requirementProperties.importance || '岗位技能')
  const reason = String(relatedGap?.reason || relatedGap?.suggestion || contributionNode?.description || `岗位要求 ${skill}，当前能力或项目证据尚未达到要求`)
  const guide = learningGuide(skill, relatedGap?.suggestion)
  return {
    kind: 'skill',
    title: `补齐 ${skill}`,
    subject: skill,
    metricText: `当前 ${displayNumber(currentLevel)} · 要求 ${displayNumber(requiredLevel)} · 差距 ${displayNumber(Math.max(0, requiredLevel - currentLevel))}`,
    importance,
    reason,
    learningTopics: guide.topics,
    project: guide.project,
    recoverableScore: roundScore(Math.max(0, lost)),
    formula: path.formula || `追回 ${skill} 评分路径中尚未获得的贡献分`
  }
}

function buildEvidenceStages(): GrowthStageBase[] {
  const result: GrowthStageBase[] = []
  const dimensions = props.reasoningChain?.dimensions || []
  const project = dimensions.find((dimension) => dimension.key === 'project')
  const graph = dimensions.find((dimension) => dimension.key === 'graph')

  const projectStage = project && dimensionEvidenceStage(project, 85, 'project')
  if (projectStage) result.push(projectStage)

  const graphStage = graph && dimensionEvidenceStage(graph, 70, 'graph')
  if (graphStage) result.push(graphStage)

  if (!result.length) {
    const relatedPaths = skillPaths.value.filter((path) => {
      const lost = numeric(path.lostContribution, Math.max(0, numeric(path.potentialContribution) - numeric(path.contribution)))
      return !skillStageCandidate(path) && lost > 0.05
    })
    const recoverableScore = roundScore(relatedPaths.reduce((sum, path) => sum
      + numeric(path.lostContribution, Math.max(0, numeric(path.potentialContribution) - numeric(path.contribution))), 0))
    if (recoverableScore > 0) {
      const subjects = relatedPaths.map((path) => path.label).filter(Boolean).slice(0, 3)
      result.push({
        kind: 'evidence',
        title: '补强技能项目证据',
        subject: subjects.join('、') || '关键技能',
        metricText: `${relatedPaths.length} 项技能已达标，但证据贡献尚未拿满`,
        importance: '证据完整度',
        reason: '技能等级已经满足岗位要求，剩余提升来自项目场景、本人职责和成果证据的完整度。',
        learningTopics: ['将关键技能绑定到具体项目', '写清本人职责和技术动作', '补充可验证的量化结果'],
        project: `整理一份面向${props.jobName}的项目证据包`,
        recoverableScore,
        formula: `汇总 ${relatedPaths.length} 条技能路径中尚未获得的贡献分`
      })
    }
  }

  return result.sort((left, right) => right.recoverableScore - left.recoverableScore)
}

function dimensionEvidenceStage(dimension: MatchReasoningDimension, targetScore: number, type: 'project' | 'graph'): GrowthStageBase | undefined {
  const currentLevel = numeric(dimension.score)
  const currentContribution = numeric(dimension.contribution)
  const maxContribution = numeric(dimension.maxContribution)
  if (currentLevel >= targetScore || maxContribution <= 0) return undefined

  const targetContribution = maxContribution * targetScore / 100
  const recoverableScore = roundScore(Math.max(0, targetContribution - currentContribution))
  if (recoverableScore <= 0.05) return undefined

  if (type === 'graph') {
    const graphGap = props.gapAnalysis.find((gap) => /图谱|路径|能力方向/.test(`${gapTitle(gap)}${gap.importance || ''}${gap.reason || ''}`))
    return {
      kind: 'evidence',
      title: '补强图谱证据链',
      subject: '项目与能力方向关联',
      metricText: `当前图谱命中分 ${displayNumber(currentLevel)} · 达标线 ${targetScore}`,
      importance: '图谱支撑',
      reason: graphGap?.reason || '当前有效匹配路径偏少，需要让项目、技能和能力方向形成更完整的岗位支撑链。',
      learningTopics: ['将岗位关键技能绑定到具体项目', '补充本人职责、技术动作和量化结果', '形成“项目 → 技能 → 能力方向 → 岗位要求”路径'],
      project: `完成一项可验证的${props.jobName}岗位场景项目`,
      recoverableScore,
      formula: `图谱命中分 ${displayNumber(currentLevel)} → ${targetScore}，按 ${displayNumber(dimension.weight)}% 权重预计追回 ${displayScore(recoverableScore)} 分`
    }
  }

  const projectGap = props.gapAnalysis.find((gap) => /项目|实践|经历/.test(`${gapTitle(gap)}${gap.importance || ''}${gap.reason || ''}`))
  return {
    kind: 'evidence',
    title: '完善岗位项目证据',
    subject: '项目经历与成果证明',
    metricText: `当前项目维度 ${displayNumber(currentLevel)} · 达标线 ${targetScore}`,
    importance: '项目证据',
    reason: projectGap?.reason || '项目经历与岗位要求的对应关系仍可加强，需要补充可核验的场景、职责和结果。',
    learningTopics: ['选择与岗位要求直接相关的项目场景', '写清本人负责的模块与技术决策', '补充性能、质量或效率等量化成果'],
    project: `完善一段${props.jobName}相关项目经历`,
    recoverableScore,
    formula: `项目维度 ${displayNumber(currentLevel)} → ${targetScore}，预计追回 ${displayScore(recoverableScore)} 分`
  }
}

function learningGuide(skill: string, suggestion?: string) {
  const key = skill.toLowerCase()
  if (/redis|缓存/.test(key)) return { topics: ['缓存模型与淘汰策略', '持久化与高可用', '分布式锁与热点治理'], project: '订单缓存与库存一致性系统' }
  if (/达梦|dm8|dameng/.test(key)) return { topics: ['DM8 安装与用户管理', 'SQL 兼容与性能诊断', 'MySQL 数据迁移与验证'], project: 'MySQL 到达梦数据库迁移实践' }
  if (/docker|容器/.test(key)) return { topics: ['镜像与容器生命周期', 'Dockerfile 与 Compose', '日志、网络与部署排障'], project: 'Spring Boot 容器化部署项目' }
  if (/spring boot|springboot/.test(key)) return { topics: ['接口与分层设计', '事务、校验与异常处理', '权限认证与工程配置'], project: '企业级订单服务后端' }
  if (/mysql|sql|数据库/.test(key)) return { topics: ['表结构与索引设计', 'SQL 执行计划分析', '事务与并发控制'], project: '订单数据库性能优化实践' }
  if (/selenium/.test(key)) return { topics: ['元素定位与等待机制', 'Page Object 设计', '失败截图与回归报告'], project: 'Web UI 自动化回归测试项目' }
  if (/postman|apifox|接口测试/.test(key)) return { topics: ['环境与变量管理', '断言和数据驱动', '接口集合与自动化执行'], project: '核心业务接口回归测试集合' }
  if (/pytest/.test(key)) return { topics: ['fixture 与参数化', '分层测试结构', 'Allure 报告与持续集成'], project: 'pytest 接口自动化测试框架' }
  if (/jenkins|ci\/cd/.test(key)) return { topics: ['Pipeline 基础', '自动构建与测试', '制品发布和失败回滚'], project: '自动化测试持续集成流水线' }
  if (/jira|禅道/.test(key)) return { topics: ['缺陷生命周期', '优先级与严重度', '迭代跟踪与质量复盘'], project: '完整缺陷跟踪与质量分析实践' }
  if (/python/.test(key)) return { topics: ['语言与标准库基础', '工程结构与依赖管理', '脚本自动化与测试实践'], project: 'Python 自动化工具项目' }
  if (/java/.test(key)) return { topics: ['集合、异常与并发', 'JVM 与工程化基础', '接口服务与测试实践'], project: 'Java 业务服务开发项目' }
  return {
    topics: suggestion ? [suggestion, '结合岗位要求完成专项练习', '整理可验证的项目成果'] : [`学习 ${skill} 核心概念`, '完成岗位场景专项练习', '沉淀可展示的项目证据'],
    project: `${skill} 岗位场景实践项目`
  }
}

function gapTitle(gap: MatchGap) {
  return String(gap.skillName || gap.name || '').trim()
}

function skillKey(value: string) {
  return value.toLowerCase().replace(/[\s_.\-/\\]+/g, '')
}

function importanceRank(value: string) {
  const text = value.toUpperCase()
  if (text.includes('CORE') || text.includes('核心') || text.includes('必备')) return 0
  if (text.includes('IMPORTANT') || text.includes('重要')) return 1
  return 2
}

function numeric(value: unknown, fallback = 0) {
  const result = Number(value)
  return Number.isFinite(result) ? result : fallback
}

function roundScore(value: number) {
  return Math.round(value * 10) / 10
}

function clampScore(value: number) {
  return roundScore(Math.max(0, Math.min(100, numeric(value))))
}

function displayScore(value: number) {
  const rounded = roundScore(value)
  return Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1)
}

function displayNumber(value: number) {
  const rounded = Math.round(value * 10) / 10
  return Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1)
}
</script>

<template>
  <section v-if="hasGrowthContent" class="w-full min-w-0 overflow-hidden rounded-lg border border-[#c8d8ef] bg-white">
    <div class="flex flex-wrap items-center justify-between gap-4 bg-[#f4f8ff] px-5 py-4">
      <div class="min-w-0">
        <div class="flex items-center gap-2 text-[12px] font-semibold text-[#1d4ed8]"><Route class="h-4 w-4" />个人成长路线图</div>
        <p class="mt-1 text-[14px] font-semibold leading-5 text-[#111827]">{{ compactTitle }}</p>
        <p class="mt-1 text-[11px] leading-4 text-[#64748b]">当前岗位提分与岗位覆盖拓展分别计算，所有预计值均来自现有评分拆解或本次推荐结果</p>
      </div>
      <div class="flex items-center gap-4">
        <div v-if="stages.length" class="text-right">
          <p class="text-[10px] text-[#64748b]">当前岗位预计</p>
          <p class="font-mono text-[20px] font-bold text-[#047857]">{{ displayScore(currentScore) }} → {{ displayScore(projectedScore) }}</p>
        </div>
        <div v-else class="text-right">
          <p class="text-[10px] text-[#64748b]">可拓展技能</p>
          <p class="font-mono text-[20px] font-bold text-[#1d4ed8]">{{ coverageItems.length }} 项</p>
        </div>
        <button type="button" class="inline-flex h-9 items-center gap-2 rounded-md bg-[#1d4ed8] px-3 text-[12px] font-semibold text-white transition hover:bg-[#0037b0]" @click="open = true">
          <Sparkles class="h-4 w-4" />查看成长路径
        </button>
      </div>
    </div>

    <Teleport to="body">
      <div v-if="open" class="fixed inset-0 z-[80] bg-[#0b1220]/75 p-3 sm:p-5">
        <section class="mx-auto flex h-full w-full max-w-[1540px] flex-col overflow-hidden rounded-lg border border-[#cbd5e1] bg-[#f8fafc] shadow-2xl">
          <header class="flex shrink-0 items-center justify-between gap-4 border-b border-[#dbe3f0] bg-white px-5 py-4 text-[#111827] sm:px-7">
            <div class="min-w-0">
              <div class="flex items-center gap-2 text-[12px] font-semibold text-[#1d4ed8]"><Route class="h-4 w-4" />个人成长路线图</div>
              <h3 class="mt-1 truncate text-[20px] font-semibold leading-7">当前能力 → {{ jobName }}</h3>
              <p class="mt-1 text-[11px] leading-4 text-[#6b7280]">技能缺口、证据强化和岗位覆盖三条路线独立说明</p>
            </div>
            <div class="flex shrink-0 items-center gap-4">
              <div v-if="stages.length" class="hidden text-right sm:block">
                <p class="text-[11px] text-[#6b7280]">当前岗位预计提升</p>
                <p class="font-mono text-[22px] font-bold text-[#047857]">+{{ displayScore(projectedScore - currentScore) }} 分</p>
              </div>
              <button type="button" title="关闭" class="grid h-10 w-10 place-items-center rounded-md border border-[#cbd5e1] text-[#64748b] transition hover:border-[#9db2d9] hover:bg-[#f3f7ff] hover:text-[#111827]" @click="open = false"><X class="h-5 w-5" /></button>
            </div>
          </header>

          <main class="min-h-0 flex-1 overflow-y-auto">
            <section class="grid gap-3 border-b border-[#dbe3f0] bg-white px-5 py-5 sm:grid-cols-3 sm:px-7">
              <div class="rounded-md border px-4 py-3" :class="skillStageCount ? 'border-[#fecaca] bg-[#fff7f7]' : 'border-[#bbf7d0] bg-[#f0fdf4]'">
                <p class="flex items-center gap-2 text-[11px] font-semibold" :class="skillStageCount ? 'text-[#b91c1c]' : 'text-[#047857]'"><BookOpen class="h-4 w-4" />技能补齐</p>
                <p class="mt-2 text-[16px] font-semibold text-[#111827]">{{ skillStageCount ? `${skillStageCount} 项明确缺口` : '核心技能已达标' }}</p>
                <p class="mt-1 text-[11px] leading-4 text-[#64748b]">{{ skillStageCount ? '来源于缺失技能或能力等级差距' : '不再把已达标技能包装成能力缺口' }}</p>
              </div>
              <div class="rounded-md border px-4 py-3" :class="evidenceStageCount ? 'border-[#fcd34d] bg-[#fffbeb]' : 'border-[#dbe3f0] bg-[#f8fafc]'">
                <p class="flex items-center gap-2 text-[11px] font-semibold" :class="evidenceStageCount ? 'text-[#b45309]' : 'text-[#64748b]'"><FlaskConical class="h-4 w-4" />证据强化</p>
                <p class="mt-2 text-[16px] font-semibold text-[#111827]">{{ evidenceStageCount ? `${evidenceStageCount} 项可量化提升` : '当前证据较完整' }}</p>
                <p class="mt-1 text-[11px] leading-4 text-[#64748b]">项目经历、职责成果与图谱路径支持</p>
              </div>
              <div class="rounded-md border border-[#bfdbfe] bg-[#eff6ff] px-4 py-3">
                <p class="flex items-center gap-2 text-[11px] font-semibold text-[#1d4ed8]"><Target class="h-4 w-4" />岗位覆盖拓展</p>
                <p class="mt-2 text-[16px] font-semibold text-[#111827]">{{ coverageItems.length ? `${coverageItems.length} 项高价值技能` : '暂无可统计拓展项' }}</p>
                <p class="mt-1 text-[11px] leading-4 text-[#64748b]">{{ coverageItems.length ? `可增强本次推荐中的 ${totalCoverageJobs} 个岗位覆盖` : '等待更多岗位样本后重新统计' }}</p>
              </div>
            </section>

            <section v-if="stages.length" class="px-5 py-6 sm:px-7">
              <div class="mb-4 flex flex-wrap items-end justify-between gap-4">
                <div>
                  <h4 class="text-[16px] font-semibold text-[#111827]">当前岗位提升路径</h4>
                  <p class="mt-1 text-[11px] leading-4 text-[#64748b]">红色为能力缺口，黄色为证据强化，蓝色为目标岗位</p>
                </div>
                <div class="text-right">
                  <p class="text-[10px] text-[#64748b]">预计匹配度</p>
                  <p class="font-mono text-[18px] font-bold text-[#047857]">{{ displayScore(currentScore) }} → {{ displayScore(projectedScore) }}</p>
                </div>
              </div>
              <div class="overflow-x-auto pb-3">
                <div class="flex items-stretch gap-3" :style="{ minWidth: `${routeGridWidth}px` }">
                  <div class="flex w-[220px] shrink-0 flex-col justify-between rounded-md border border-[#86efac] bg-[#f0fdf4] p-4">
                    <div class="flex items-center gap-2 text-[12px] font-semibold text-[#047857]"><CheckCircle2 class="h-4 w-4" />当前能力</div>
                    <div class="my-4 flex flex-wrap gap-1.5">
                      <span v-for="skill in currentSkills" :key="skill" class="rounded border border-[#bbf7d0] bg-white px-2 py-1 text-[11px] font-semibold text-[#166534]">{{ skill }}</span>
                    </div>
                    <p class="font-mono text-[18px] font-bold text-[#111827]">{{ displayScore(currentScore) }} 分</p>
                  </div>

                  <template v-for="stage in stages" :key="`${stage.kind}-${stage.subject}`">
                    <div class="grid w-7 shrink-0 place-items-center"><ArrowRight class="h-5 w-5" :class="stage.kind === 'skill' ? 'text-[#ef4444]' : 'text-[#f59e0b]'" /></div>
                    <div class="flex w-[220px] shrink-0 flex-col justify-between rounded-md border p-4 text-left" :class="stage.kind === 'skill' ? 'border-[#fecaca] bg-[#fff7f7]' : 'border-[#fcd34d] bg-[#fffbeb]'">
                      <div>
                        <div class="flex items-center justify-between gap-2 text-[11px] font-semibold" :class="stage.kind === 'skill' ? 'text-[#b91c1c]' : 'text-[#b45309]'">
                          <span>{{ stage.kind === 'skill' ? '技能补齐' : '证据强化' }}</span>
                          <span>+{{ displayScore(stage.recoverableScore) }} 分</span>
                        </div>
                        <h5 class="mt-3 text-[17px] font-semibold leading-6 text-[#111827]">{{ stage.title }}</h5>
                        <p class="mt-1 text-[11px] leading-4 text-[#64748b]">{{ stage.metricText }}</p>
                      </div>
                      <div class="mt-5">
                        <p class="text-[10px] text-[#64748b]">预计匹配度</p>
                        <p class="mt-1 font-mono text-[16px] font-bold text-[#111827]">{{ displayScore(stage.beforeScore) }} → {{ displayScore(stage.afterScore) }}</p>
                      </div>
                    </div>
                  </template>

                  <div class="grid w-7 shrink-0 place-items-center"><ArrowRight class="h-5 w-5 text-[#1d4ed8]" /></div>
                  <div class="flex w-[220px] shrink-0 flex-col justify-between rounded-md border border-[#93c5fd] bg-[#eff6ff] p-4">
                    <div class="flex items-center gap-2 text-[12px] font-semibold text-[#1d4ed8]"><Target class="h-4 w-4" />目标岗位</div>
                    <h5 class="my-4 text-[18px] font-semibold leading-6 text-[#111827]">{{ jobName }}</h5>
                    <p class="font-mono text-[18px] font-bold text-[#1d4ed8]">{{ displayScore(projectedScore) }} 分</p>
                  </div>
                </div>
              </div>
            </section>

            <section v-if="stages.length" class="border-t border-[#dbe3f0] bg-white px-5 py-6 sm:px-7">
              <div class="mb-4 flex items-center justify-between gap-4">
                <div>
                  <h4 class="text-[16px] font-semibold text-[#111827]">阶段任务</h4>
                  <p class="mt-1 text-[11px] text-[#64748b]">每个阶段都要产出可写入简历、可进入能力图谱的真实证据</p>
                </div>
                <div class="inline-flex items-center gap-2 text-[12px] font-semibold text-[#047857]"><TrendingUp class="h-4 w-4" />当前岗位预计提升 {{ displayScore(projectedScore - currentScore) }} 分</div>
              </div>

              <div class="grid gap-3 lg:grid-cols-3">
                <article v-for="(stage, index) in stages" :key="`detail-${stage.kind}-${stage.subject}`" class="rounded-md border border-[#dbe3f0] bg-[#f8fafc] p-4">
                  <div class="flex items-start justify-between gap-3">
                    <div>
                      <p class="text-[11px] font-semibold" :class="stage.kind === 'skill' ? 'text-[#b91c1c]' : 'text-[#b45309]'">第 {{ index + 1 }} 阶段 · {{ stage.kind === 'skill' ? '技能补齐' : '证据强化' }}</p>
                      <h5 class="mt-1 text-[17px] font-semibold text-[#111827]">{{ stage.title }}</h5>
                      <p class="mt-1 text-[11px] leading-4 text-[#64748b]">{{ stage.metricText }}</p>
                    </div>
                    <span class="shrink-0 font-mono text-[13px] font-bold text-[#047857]">+{{ displayScore(stage.recoverableScore) }}</span>
                  </div>

                  <div class="mt-4">
                    <p class="flex items-center gap-2 text-[11px] font-semibold text-[#64748b]"><BookOpen class="h-4 w-4" />行动重点</p>
                    <ul class="mt-2 space-y-1 text-[12px] leading-5 text-[#374151]">
                      <li v-for="topic in stage.learningTopics" :key="topic">{{ topic }}</li>
                    </ul>
                  </div>

                  <div class="mt-4 border-t border-[#dbe3f0] pt-4">
                    <p class="flex items-center gap-2 text-[11px] font-semibold text-[#64748b]"><FlaskConical class="h-4 w-4" />推荐实践</p>
                    <p class="mt-2 text-[13px] font-semibold leading-5 text-[#111827]">{{ stage.project }}</p>
                    <p class="mt-2 text-[11px] leading-4 text-[#64748b]">{{ stage.reason }}</p>
                    <p class="mt-2 rounded bg-white px-2 py-1.5 text-[10px] leading-4 text-[#64748b]">计算依据：{{ stage.formula }}</p>
                  </div>
                </article>
              </div>
            </section>

            <section v-if="coverageItems.length" class="border-t border-[#dbe3f0] bg-[#f4f8ff] px-5 py-6 sm:px-7">
              <div class="mb-4">
                <h4 class="text-[16px] font-semibold text-[#111827]">岗位覆盖拓展</h4>
                <p class="mt-1 text-[11px] leading-4 text-[#64748b]">根据本次真实岗位推荐结果统计，不计入当前岗位预计分数</p>
              </div>
              <div class="grid gap-3 lg:grid-cols-3">
                <article v-for="item in coverageItems" :key="item.skill" class="rounded-md border border-[#bfdbfe] bg-white p-4">
                  <div class="flex items-start justify-between gap-3">
                    <div>
                      <p class="text-[11px] font-semibold text-[#1d4ed8]">高价值拓展技能</p>
                      <h5 class="mt-1 text-[18px] font-semibold text-[#111827]">{{ item.skill }}</h5>
                    </div>
                    <span class="shrink-0 rounded border border-[#bfdbfe] bg-[#eff6ff] px-2 py-1 text-[11px] font-semibold text-[#1d4ed8]">{{ item.jobCount }} 个岗位</span>
                  </div>
                  <p class="mt-3 text-[12px] leading-5 text-[#374151]">补充该技能后，可增强 {{ item.jobCount }} 个当前推荐岗位的技能覆盖。</p>
                  <p v-if="item.jobNames?.length" class="mt-2 line-clamp-2 text-[11px] leading-4 text-[#64748b]">涉及：{{ item.jobNames.slice(0, 3).join('、') }}</p>
                </article>
              </div>
            </section>
          </main>
        </section>
      </div>
    </Teleport>
  </section>

  <section v-else class="flex w-full min-w-0 items-center justify-between gap-4 rounded-lg border border-[#dbe3f0] bg-[#f8fafc] px-5 py-4">
    <div class="min-w-0">
      <div class="flex items-center gap-2 text-[12px] font-semibold text-[#475569]"><CheckCircle2 class="h-4 w-4" />当前暂无可量化的成长路线</div>
      <p class="mt-1 text-[13px] font-semibold leading-5 text-[#111827]">核心技能与现有证据已经满足当前岗位分析基准</p>
      <p class="mt-1 text-[11px] leading-4 text-[#64748b]">补充更多项目经历或获取更多岗位样本后，系统会重新计算证据强化和覆盖拓展机会。</p>
    </div>
    <div class="shrink-0 text-right">
      <p class="text-[10px] text-[#64748b]">当前匹配度</p>
      <p class="font-mono text-[20px] font-bold text-[#047857]">{{ displayScore(currentScore) }} 分</p>
    </div>
  </section>
</template>

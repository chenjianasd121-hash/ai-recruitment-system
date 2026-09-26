<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import VChart from 'vue-echarts'
import { use } from 'echarts/core'
import { GraphChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'
import { LegendComponent, TooltipComponent } from 'echarts/components'
import {
  AlertTriangle,
  BriefcaseBusiness,
  CheckCircle2,
  ChevronDown,
  CircleDollarSign,
  Cpu,
  FileText,
  FolderKanban,
  GitBranch,
  Info,
  LoaderCircle,
  Maximize2,
  Network,
  Sparkles,
  X
} from 'lucide-vue-next'
import type { MatchReasoningChain, MatchReasoningDimension, MatchReasoningNode, MatchReasoningPath, MatchRequirementEvidenceV2 } from '@/types/job'
import type { ResumeGraph } from '@/types/resume'

use([GraphChart, TooltipComponent, LegendComponent, CanvasRenderer])

const props = defineProps<{
  chain: MatchReasoningChain
  candidateLabel?: string
  jobLabel?: string
  matchPathGraph?: ResumeGraph
  loading?: boolean
}>()

type DetailMode = 'summary' | 'dimension' | 'node'
type ReasoningGroupKey = 'skill' | 'condition' | 'graph'

const GROUP_STAGES: Record<ReasoningGroupKey, Array<{ key: string; label: string }>> = {
  skill: [
    { key: 'evidence', label: '可追溯证据' },
    { key: 'project', label: '项目经历' },
    { key: 'skill', label: '技能节点' },
    { key: 'ability', label: '能力方向' },
    { key: 'requirement', label: '岗位要求' },
    { key: 'contribution', label: '分数贡献' }
  ],
  condition: [
    { key: 'evidence', label: '评分依据' },
    { key: 'candidate', label: '候选条件' },
    { key: 'requirement', label: '岗位条件' },
    { key: 'contribution', label: '分数贡献' }
  ],
  graph: [
    { key: 'evidence', label: 'V2 路径证据' },
    { key: 'source', label: '评分证据' },
    { key: 'relation', label: 'SUPPORTS 关系' },
    { key: 'requirement', label: '岗位要求' },
    { key: 'contribution', label: '关系说明' }
  ]
}

const open = ref(false)
const detailMode = ref<DetailMode>('summary')
const selectedNodeId = ref('')
const selectedDimensionKey = ref('')
const activeGroup = ref<ReasoningGroupKey>('graph')
const graphPathsExpanded = ref(false)
const graphRenderKey = ref(0)
const selectedGraphNodeId = ref('')
let previousBodyOverflow = ''
let previousBodyPaddingRight = ''
let previousHtmlOverflow = ''
let pageScrollLocked = false

const summary = computed(() => props.chain.summary)
const paths = computed(() => props.chain.paths || [])
const dimensions = computed(() => props.chain.dimensions || [])
const groupedPaths = computed<Record<ReasoningGroupKey, MatchReasoningPath[]>>(() => ({
  skill: paths.value.filter((path) => !path.group || path.group === 'skill'),
  condition: paths.value.filter((path) => path.group === 'condition'),
  graph: paths.value.filter((path) => path.group === 'graph')
}))
const groupItems = computed(() => [
  { key: 'skill' as const, label: '技能证据链', description: '命中、关联与缺失技能逐项追溯', count: groupedPaths.value.skill.length },
  { key: 'condition' as const, label: '综合条件证据链', description: '项目、学历、经验、城市与证书', count: groupedPaths.value.condition.length },
  { key: 'graph' as const, label: '图谱关联链', description: 'V2 评分证据与岗位要求的 Neo4j 支持关系', count: groupedPaths.value.graph.length }
])
const activePaths = computed(() => groupedPaths.value[activeGroup.value])
const activeStages = computed(() => GROUP_STAGES[activeGroup.value])
const activeGroupItem = computed(() => groupItems.value.find((item) => item.key === activeGroup.value) || groupItems.value[0])
const activeGridMinWidth = computed(() => activeGroup.value === 'skill' ? 1100 : activeGroup.value === 'graph' ? 920 : 760)
const reasoningGraph = computed<ResumeGraph>(() => {
  if (props.matchPathGraph?.nodes?.length) return props.matchPathGraph

  const nodes = new Map<string, ResumeGraph['nodes'][number]>()
  const links: ResumeGraph['links'] = []
  groupedPaths.value.graph.forEach((path) => {
    path.nodes.forEach((node, index) => {
      if (!nodes.has(node.id)) {
        nodes.set(node.id, {
          id: node.id,
          name: node.title,
          label: node.subtitle || stageLabel(node.stage),
          category: graphCategoryForStage(node.stage),
          symbolSize: node.stage === 'requirement' ? 54 : 44,
          properties: node.properties
        })
      }
      const nextNode = path.nodes[index + 1]
      if (nextNode) {
        links.push({
          source: node.id,
          target: nextNode.id,
          type: node.stage === 'relation' ? node.title : path.matchType,
          label: node.stage === 'relation' ? node.title : undefined
        })
      }
    })
  })
  return {
    rootId: groupedPaths.value.graph[0]?.nodes[0]?.id,
    nodes: Array.from(nodes.values()),
    links
  }
})
const hasReasoningGraph = computed(() => reasoningGraph.value.nodes.length > 0)
const graphNodeCount = computed(() => reasoningGraph.value.nodes.length)
const graphLinkCount = computed(() => reasoningGraph.value.links.length)
const reasoningGraphChartOption = computed(() => buildReasoningGraphOption())
const selectedNode = computed<MatchReasoningNode | undefined>(() => {
  for (const path of paths.value) {
    const node = path.nodes.find((item) => item.id === selectedNodeId.value)
    if (node) return node
  }
  return undefined
})
const selectedPath = computed<MatchReasoningPath | undefined>(() => paths.value.find((path) => path.nodes.some((node) => node.id === selectedNodeId.value)))
const selectedDimension = computed<MatchReasoningDimension | undefined>(() => dimensions.value.find((item) => item.key === selectedDimensionKey.value))
const scoreDegrees = computed(() => `${Math.max(0, Math.min(100, summary.value.finalScore || 0)) * 3.6}deg`)

watch(open, (value) => {
  if (value) {
    lockPageScroll()
    activeGroup.value = 'graph'
    graphPathsExpanded.value = false
    resetReasoningGraphView()
    selectSummary()
    window.addEventListener('keydown', handleWindowKeydown)
  } else {
    unlockPageScroll()
    window.removeEventListener('keydown', handleWindowKeydown)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleWindowKeydown)
  unlockPageScroll()
  open.value = false
})

function lockPageScroll() {
  if (pageScrollLocked) return
  const scrollbarWidth = Math.max(0, window.innerWidth - document.documentElement.clientWidth)
  previousHtmlOverflow = document.documentElement.style.overflow
  previousBodyOverflow = document.body.style.overflow
  previousBodyPaddingRight = document.body.style.paddingRight
  document.documentElement.style.overflow = 'hidden'
  document.body.style.overflow = 'hidden'
  if (scrollbarWidth > 0) document.body.style.paddingRight = `${scrollbarWidth}px`
  pageScrollLocked = true
}

function unlockPageScroll() {
  if (!pageScrollLocked) return
  document.documentElement.style.overflow = previousHtmlOverflow
  document.body.style.overflow = previousBodyOverflow
  document.body.style.paddingRight = previousBodyPaddingRight
  pageScrollLocked = false
}

function closeReasoning() {
  open.value = false
}

function handleWindowKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') closeReasoning()
}

function selectSummary() {
  detailMode.value = 'summary'
  selectedNodeId.value = ''
  selectedDimensionKey.value = ''
}

function selectDimension(item: MatchReasoningDimension) {
  detailMode.value = 'dimension'
  selectedDimensionKey.value = item.key
  selectedNodeId.value = ''
}

function selectNode(node: MatchReasoningNode) {
  detailMode.value = 'node'
  selectedNodeId.value = node.id
  selectedDimensionKey.value = ''
}

function selectGroup(group: ReasoningGroupKey) {
  activeGroup.value = group
  if (group === 'graph') {
    graphPathsExpanded.value = false
    resetReasoningGraphView()
  }
  selectSummary()
}

function resetReasoningGraphView() {
  selectedGraphNodeId.value = reasoningGraph.value.rootId || ''
  graphRenderKey.value += 1
}

function handleReasoningGraphClick(params: unknown) {
  const event = asRecord(params)
  const data = asRecord(event.data)
  if (event.dataType === 'node' && data.id) selectedGraphNodeId.value = String(data.id)
}

function buildReasoningGraphOption() {
  const graph = reasoningGraph.value
  const selectedId = selectedGraphNodeId.value
  const neighborIds = new Set<string>()
  graph.links.forEach((link) => {
    const source = String(link.source)
    const target = String(link.target)
    if (source === selectedId) neighborIds.add(target)
    if (target === selectedId) neighborIds.add(source)
  })
  const categories = reasoningGraphCategories(graph)
  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'item',
      formatter: (params: Record<string, unknown>) => {
        const data = asRecord(params.data)
        if (params.dataType === 'edge') return graphRelationLabel(data)
        const category = String(data.rawCategory || '')
        return `${String(params.name || data.name || '')}<br/>类型：${String(data.label || graphCategoryLabel(category))}`
      }
    },
    legend: {
      top: 14,
      right: 16,
      itemWidth: 10,
      itemHeight: 10,
      textStyle: { color: '#475569', fontSize: 11 },
      data: categories.map((item) => item.name)
    },
    series: [
      {
        type: 'graph',
        layout: 'force',
        cursor: 'grab',
        roam: true,
        draggable: true,
        categories,
        data: graph.nodes.map((node) => {
          const category = normalizeGraphCategory(node.category)
          const selected = selectedId === node.id
          const neighbor = neighborIds.has(node.id)
          const baseSize = Math.max(40, Number(node.symbolSize || 42))
          return {
            ...node,
            name: node.name || node.label || node.id,
            rawCategory: category,
            category: reasoningGraphCategoryIndex(categories, category),
            symbolSize: selected ? Math.round(baseSize * 1.3) : neighbor ? Math.round(baseSize * 1.12) : baseSize,
            draggable: node.draggable ?? true,
            cursor: 'move',
            itemStyle: {
              color: graphCategoryColor(category),
              borderColor: selected ? '#f59e0b' : '#ffffff',
              borderWidth: selected ? 5 : 2,
              shadowBlur: selected ? 18 : neighbor ? 8 : 0,
              shadowColor: selected ? 'rgba(245, 158, 11, 0.36)' : 'rgba(15, 118, 110, 0.18)'
            }
          }
        }),
        links: graph.links.map((link) => {
          const selected = selectedId && (String(link.source) === selectedId || String(link.target) === selectedId)
          return {
            ...link,
            name: graphRelationLabel(link),
            lineStyle: {
              color: selected ? '#f59e0b' : '#94a3b8',
              width: selected ? 3.2 : 1.7,
              opacity: selected ? 0.92 : 0.68,
              curveness: 0.14
            }
          }
        }),
        edgeSymbol: ['none', 'arrow'],
        edgeSymbolSize: 7,
        force: {
          initLayout: 'circular',
          repulsion: graph.nodes.length > 28 ? 900 : 720,
          gravity: 0.04,
          edgeLength: graph.nodes.length > 28 ? [170, 300] : [135, 235],
          friction: 0.32,
          layoutAnimation: true
        },
        label: { show: true, position: 'right', formatter: '{b}', color: '#121c2a', fontSize: 11, overflow: 'truncate', width: 130 },
        emphasis: { focus: 'adjacency', lineStyle: { width: 3, color: '#f59e0b' } }
      }
    ]
  }
}

function reasoningGraphCategories(graph: ResumeGraph) {
  const nodeCategories = Array.from(new Set(graph.nodes.map((node) => normalizeGraphCategory(node.category))))
  const explicitLabels = new Map((graph.categories || []).map((item) => [normalizeGraphCategory(item.name), item.label]))
  return nodeCategories.map((category) => ({
    name: explicitLabels.get(category) || graphCategoryLabel(category),
    rawName: category,
    itemStyle: { color: graphCategoryColor(category) }
  }))
}

function reasoningGraphCategoryIndex(categories: Array<{ rawName: string }>, category?: string) {
  const index = categories.findIndex((item) => item.rawName === normalizeGraphCategory(category))
  return index >= 0 ? index : 0
}

function graphCategoryForStage(stage?: string) {
  if (stage === 'evidence') return 'PROJECT'
  if (stage === 'source') return 'SKILL'
  if (stage === 'relation') return 'ABILITY'
  if (stage === 'requirement') return 'JOB'
  return 'RESUME'
}

function normalizeGraphCategory(category?: string) {
  const normalized = String(category || '').toUpperCase()
  return ['PERSON', 'RESUME', 'EVIDENCE', 'REQUIREMENT', 'SKILL', 'ABILITY', 'PROJECT', 'CITY', 'JOB'].includes(normalized) ? normalized : normalized || 'SKILL'
}

function graphCategoryLabel(category?: string) {
  const labels: Record<string, string> = {
    PERSON: '人才',
    RESUME: '简历',
    EVIDENCE: '评分证据',
    REQUIREMENT: '岗位要求',
    SKILL: '技能',
    ABILITY: '能力方向',
    PROJECT: '项目',
    CITY: '城市',
    JOB: '岗位'
  }
  return labels[normalizeGraphCategory(category)] || category || '节点'
}

function graphCategoryColor(category?: string) {
  const colors: Record<string, string> = {
    PERSON: '#1d4ed8',
    RESUME: '#0f766e',
    EVIDENCE: '#2563eb',
    REQUIREMENT: '#d97706',
    SKILL: '#059669',
    ABILITY: '#0891b2',
    PROJECT: '#8b5cf6',
    CITY: '#f97316',
    JOB: '#db2777'
  }
  return colors[normalizeGraphCategory(category)] || '#0f766e'
}

function graphRelationLabel(link: ResumeGraph['links'][number] | Record<string, unknown>) {
  const explicit = String(link.label || '').trim()
  if (explicit) return explicit
  const raw = String(link.type || link.relation || link.name || '').trim()
  const labels: Record<string, string> = {
    HAS_SKILL: '掌握技能',
    HAS_PROJECT: '项目经历',
    USED_SKILL: '使用技术',
    BELONGS_TO: '能力方向',
    MATCHES: '岗位匹配',
    HAS_EVIDENCE: '包含评分证据',
    SUPPORTS: '证据支持要求',
    HAS_REQUIREMENT: '包含岗位要求',
    EXPECT_CITY: '意向城市',
    CURRENT_CITY: '当前城市',
    REQUIRES_SKILL: '必需技能',
    PREFERS_SKILL: '加分技能',
    LOCATED_IN: '工作城市'
  }
  return labels[raw] || raw || '关联'
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {}
}

function statusLabel(status?: string) {
  if (status === 'MATCHED') return '完全匹配'
  if (status === 'RELATED') return '关联匹配'
  if (status === 'MISSING') return '证据缺失'
  return '原始证据'
}

function statusClass(status?: string) {
  if (status === 'MATCHED') return 'reasoning-node--matched'
  if (status === 'RELATED') return 'reasoning-node--related'
  if (status === 'MISSING') return 'reasoning-node--missing'
  return 'reasoning-node--source'
}

function statusTextClass(status?: string) {
  if (status === 'MATCHED') return 'text-[#047857]'
  if (status === 'RELATED') return 'text-[#b45309]'
  if (status === 'MISSING') return 'text-[#b91c1c]'
  return 'text-[#1d4ed8]'
}

function statusBarClass(status?: string) {
  if (status === 'MATCHED') return 'bg-[#10b981]'
  if (status === 'RELATED') return 'bg-[#f59e0b]'
  if (status === 'MISSING') return 'bg-[#ef4444]'
  return 'bg-[#3b82f6]'
}

function stageIcon(stage?: string) {
  if (stage === 'evidence') return FileText
  if (stage === 'project') return FolderKanban
  if (stage === 'skill') return Cpu
  if (stage === 'ability') return Network
  if (stage === 'candidate') return FileText
  if (stage === 'source') return FolderKanban
  if (stage === 'relation') return GitBranch
  if (stage === 'requirement') return BriefcaseBusiness
  return CircleDollarSign
}

function stageLabel(stage?: string) {
  for (const stages of Object.values(GROUP_STAGES)) {
    const matched = stages.find((item) => item.key === stage)
    if (matched) return matched.label
  }
  return '推理节点'
}

function groupIcon(group: ReasoningGroupKey) {
  if (group === 'skill') return Cpu
  if (group === 'condition') return BriefcaseBusiness
  return Network
}

function groupEmptyText() {
  if (activeGroup.value === 'condition') return '暂无可展示的综合条件评分路径'
  if (activeGroup.value === 'graph') return '本次匹配未生成有效的 Neo4j 关联路径'
  return '暂无可展示的技能推理路径'
}

function pathResultText(path: MatchReasoningPath) {
  if (path.group === 'graph') return '关系辅助'
  const contribution = numeric(path.contribution)
  const potentialContribution = numeric(path.potentialContribution)
  const contributionNode = path.nodes.find((item) => item.stage === 'contribution')
  const importance = String(path.nodes.find((item) => item.properties?.importance)?.properties?.importance || '').toUpperCase()
  if (importance === 'BONUS') {
    if (contribution > 0) return `+${displayNumber(contribution)} 分`
    return path.status === 'MISSING' ? '加分项未命中' : '加分项 0 分'
  }
  if (contribution <= 0 && contributionNode?.title === '未分配权重') return '不计入总分'
  if (path.status === 'MISSING' && contribution <= 0) {
    return potentialContribution > 0 ? `0 / ${displayNumber(potentialContribution)} 分` : '0 分'
  }
  return `+${displayNumber(contribution)} 分`
}

function numeric(value: unknown) {
  const number = Number(value)
  return Number.isFinite(number) ? number : 0
}

function displayNumber(value: unknown) {
  const number = numeric(value)
  return Number.isInteger(number) ? String(number) : number.toFixed(1)
}

function propertyLabel(key: string) {
  const labels: Record<string, string> = {
    candidateLevel: '候选能力等级',
    requiredLevel: '岗位要求等级',
    matchType: '匹配方式',
    itemScore: '技能项得分',
    abilityName: '能力方向',
    importance: '岗位重要度',
    contribution: '实际贡献',
    potentialContribution: '最高可贡献',
    lostContribution: '未获得分值',
    missingReason: '缺失原因',
    source: '证据来源',
    found: '项目证据',
    candidateValue: '候选条件',
    requiredValue: '岗位条件',
    dimensionScore: '维度得分',
    weight: '维度权重',
    relationType: '关联方式',
    evidenceType: '证据类型',
    matchField: '命中位置',
    confidence: '证据置信度',
    localWeight: '要求内部权重',
    dimensionWeight: '维度权重',
    effectiveWeight: '实际权重',
    threshold: '通过阈值',
    jobName: '目标岗位',
    projectName: '项目名称',
    skillName: '简历技能',
    jobSkillName: '岗位技能',
    canonicalName: '标准技能名称',
    cityName: '匹配城市',
    evidenceId: '证据编号',
    evidenceName: '评分证据',
    requirementId: '要求编号',
    requirementName: '岗位要求',
    requirementCategory: '要求分类',
    canonicalTarget: '标准目标',
    graphVersion: '图谱版本',
    runId: '匹配批次'
  }
  return labels[key] || key
}

function propertyValue(key: string, value: unknown) {
  if (key === 'found') return value ? '已绑定' : '未绑定'
  if (key === 'importance') {
    const importanceLabels: Record<string, string> = {
      HARD: '硬性门槛',
      CORE: '核心要求',
      IMPORTANT: '重要要求',
      REQUIRED: '必须要求',
      NORMAL: '一般要求',
      OPTIONAL: '可选要求',
      PREFERRED: '优先要求',
      BONUS: '加分项'
    }
    const importance = String(value || '').toUpperCase()
    return importanceLabels[importance] || String(value || '未设置')
  }
  if (['candidateLevel', 'requiredLevel', 'itemScore', 'dimensionScore'].includes(key)) return `${displayNumber(value)} 分`
  if (key === 'weight') return `${displayNumber(value)}%`
  if (['localWeight', 'dimensionWeight', 'effectiveWeight'].includes(key)) return `${displayNumber(value)}%`
  if (key === 'threshold') return `${displayNumber(value)} 分`
  if (key === 'confidence') return `${displayNumber(numeric(value) * 100)}%`
  if (['contribution', 'potentialContribution', 'lostContribution'].includes(key)) return `${displayNumber(value)} 分`
  const matchTypes: Record<string, string> = { EXACT: '完全匹配', ALIAS: '别名归一匹配', FAMILY: '同族能力匹配', RELATED: '关联能力匹配', NONE: '未匹配' }
  if (key === 'matchType') return matchTypes[String(value)] || String(value)
  if (key === 'relationType') {
    const relationTypes: Record<string, string> = {
      REQUIRES_SKILL: '岗位必备技能关系',
      PREFERS_SKILL: '岗位加分技能关系',
      HAS_SKILL: '简历具备技能',
      HAS_PROJECT: '简历包含项目',
      USED_SKILL: '项目使用技能',
      BELONGS_TO: '归属能力方向',
      EXPECT_CITY: '期望城市匹配',
      CURRENT_CITY: '当前城市匹配',
      LOCATED_IN: '岗位所在城市',
      HAS_EVIDENCE: '简历包含评分证据',
      SUPPORTS: '证据支持岗位要求',
      HAS_REQUIREMENT: '岗位包含已确认要求',
      EXACT: '完全匹配支持',
      ALIAS: '别名归一支持',
      EXACT_CONTEXT: '上下文完全支持',
      FAMILY: '同族能力支持',
      RELATED: '关联支持',
      RELATED_CONTEXT: '上下文关联支持',
      GRAPH_ALIAS: 'Neo4j 别名支持',
      GRAPH_FAMILY: 'Neo4j 同族支持',
      GRAPH_TRANSFERABLE: 'Neo4j 可迁移支持',
      skill: '技能关联',
      project: '项目技能关联',
      city: '城市关联',
      ability: '能力方向关联',
      graph: '知识图谱关联'
    }
    return relationTypes[String(value)] || '知识图谱关联'
  }
  if (key === 'source') {
    const source = String(value ?? '').trim()
    const sourceLabels: Record<string, string> = {
      'resumes.experiences_json': '简历项目/工作经历',
      'resumes.skills_json': '简历技能清单',
      'jobs.skills_json': '岗位技能要求',
      'current match evidence': '当前匹配证据',
      '当前匹配证据': '当前匹配证据'
    }
    return sourceLabels[source] || sourceLabels[source.toLowerCase()] || source
  }
  return String(value ?? '')
}

function evidenceBadgeLabel(evidence: MatchRequirementEvidenceV2) {
  if (evidence.matchField === 'SOURCE_TEXT') return '原文明确出现'
  if (evidence.matchField === 'STRUCTURED_SKILLS') return evidence.matchFieldLabel || '结构化技能字段命中'
  if (evidence.matchField === 'AI_INFERENCE') return 'AI 有限推断'
  if (evidence.matchField === 'GRAPH_RELATION') return 'Neo4j 关系辅助'
  if (evidence.matchField === 'EVIDENCE_TITLE') return '证据标题命中'
  return evidence.matchFieldLabel || '结构化提取'
}

function evidenceSourceStatusLabel(status?: string) {
  const labels: Record<string, string> = {
    RESUME_EXPLICIT: '简历明确内容',
    AI_NORMALIZED: 'AI 结构化提取',
    AI_INFERRED: 'AI 有限推断',
    USER_CONFIRMED: '用户确认',
    ASSESSMENT_VERIFIED: '测评确认',
    MISSING: '缺少证据'
  }
  return labels[String(status || '').toUpperCase()] || status || '未标记来源'
}

function evidenceBadgeClass(evidence: MatchRequirementEvidenceV2) {
  if (evidence.matchField === 'SOURCE_TEXT') return 'border-[#86efac] bg-[#f0fdf4] text-[#047857]'
  if (evidence.matchField === 'STRUCTURED_SKILLS') return 'border-[#93c5fd] bg-[#eff6ff] text-[#1d4ed8]'
  if (evidence.matchField === 'AI_INFERENCE') return 'border-[#fde68a] bg-[#fffbeb] text-[#b45309]'
  if (evidence.matchField === 'GRAPH_RELATION') return 'border-[#c4b5fd] bg-[#f5f3ff] text-[#6d28d9]'
  return 'border-[#cbd5e1] bg-[#f8fafc] text-[#475569]'
}

function evidenceTypeLabel(type?: string) {
  const labels: Record<string, string> = {
    SKILL_CLAIM: '技能声明',
    PROJECT: '项目经历',
    COMPETITION: '竞赛经历',
    PORTFOLIO: '作品集',
    COURSE: '课程实践',
    INTERNSHIP: '实习经历',
    WORK: '工作经历',
    EDUCATION: '教育经历',
    CERTIFICATE: '证书',
    AWARD: '奖项',
    ASSESSMENT: '能力测评'
  }
  return labels[String(type || '').toUpperCase()] || type || '简历证据'
}

function evidenceRelationLabel(type?: string) {
  const labels: Record<string, string> = {
    EXACT: '完全匹配',
    ALIAS: '别名归一匹配',
    FAMILY: '同族能力匹配',
    RELATED: '关联能力匹配',
    EXACT_CONTEXT: '上下文直接匹配',
    RELATED_CONTEXT: '上下文关联匹配',
    EXPERIENCE: '工作年限证据',
    EDUCATION: '学历证据',
    EDUCATION_MAJOR: '专业证据',
    QUALIFICATION: '资质证据',
    STRONG_IMPLICATION: 'AI 强关联推断',
    WEAK_SIGNAL: 'AI 弱信号推断',
    GRAPH_EXACT: 'Neo4j 完全匹配',
    GRAPH_ALIAS: 'Neo4j 别名关系',
    GRAPH_FAMILY: 'Neo4j 同族关系',
    GRAPH_TRANSFERABLE: 'Neo4j 可迁移关系'
  }
  return labels[String(type || '').toUpperCase()] || type || '证据支持'
}

function highlightSegments(value: unknown, term?: string) {
  const source = String(value ?? '')
  const target = String(term ?? '').trim()
  if (!source || !target) return [{ text: source, highlighted: false }]
  const lowerSource = source.toLocaleLowerCase()
  const lowerTarget = target.toLocaleLowerCase()
  const result: Array<{ text: string; highlighted: boolean }> = []
  let cursor = 0
  let found = lowerSource.indexOf(lowerTarget)
  while (found >= 0) {
    if (found > cursor) result.push({ text: source.slice(cursor, found), highlighted: false })
    result.push({ text: source.slice(found, found + target.length), highlighted: true })
    cursor = found + target.length
    found = lowerSource.indexOf(lowerTarget, cursor)
  }
  if (cursor < source.length) result.push({ text: source.slice(cursor), highlighted: false })
  return result.length ? result : [{ text: source, highlighted: false }]
}

function detailProperties() {
  const properties = selectedNode.value?.properties || {}
  const hiddenKeys = new Set(['projectId', 'canonicalKey', 'normalizedName', 'resumeId', 'jobId'])
  let entries = Object.entries(properties).filter(([key, value]) => !hiddenKeys.has(key) && value !== '' && value !== null && value !== undefined)

  if (selectedNode.value?.type === 'GRAPH_SOURCE') {
    const sourceKeys = new Set(['projectName', 'skillName', 'cityName', 'abilityName'])
    entries = entries.filter(([key]) => sourceKeys.has(key))
  } else if (selectedNode.value?.type === 'GRAPH_RELATION') {
    entries = entries.filter(([key]) => key === 'relationType')
  }

  const nodeTitle = String(selectedNode.value?.title || '').trim().toLowerCase()
  const seenValues = new Set<string>()
  return entries.filter(([, value]) => {
    const normalized = String(value).trim().toLowerCase()
    if (!normalized || normalized === nodeTitle || seenValues.has(normalized)) return false
    seenValues.add(normalized)
    return true
  })
}
</script>

<template>
  <section class="overflow-hidden rounded-lg border border-[#b9c8e8] bg-white shadow-[0_10px_30px_rgba(15,23,42,0.08)]">
    <div class="grid gap-4 bg-[#f3f7ff] px-5 py-4 md:grid-cols-[1fr_auto] md:items-center">
      <div class="min-w-0">
        <div class="flex items-center gap-2 text-[12px] font-semibold leading-5 text-[#1d4ed8]"><GitBranch class="h-4 w-4" />人岗匹配推理链</div>
        <p class="mt-1 text-[16px] font-semibold leading-6 text-[#111827]">{{ candidateLabel || chain.candidateName || '候选人' }} → {{ jobLabel || chain.jobName || '目标岗位' }}</p>
        <p class="mt-1 text-[12px] leading-[18px] text-[#596274]">{{ summary.formula }}</p>
      </div>
      <div class="flex items-center gap-3">
        <div class="text-right">
          <p class="text-[11px] leading-4 text-[#6b7280]">可解释最终得分</p>
          <p class="font-mono text-[24px] font-bold leading-8 text-[#111827]">{{ displayNumber(summary.finalScore) }}<span class="text-[13px] font-semibold"> 分</span></p>
        </div>
        <button type="button" class="inline-flex h-10 items-center gap-2 rounded-md bg-[#1d4ed8] px-4 text-[13px] font-semibold text-white shadow-sm transition hover:bg-[#0037b0]" @click="open = true">
          <Sparkles class="h-4 w-4" />查看匹配推理
        </button>
      </div>
    </div>
    <div class="grid grid-cols-3 divide-x divide-[#e4e9f4] border-t border-[#dce4f3] bg-white text-center">
      <div class="px-3 py-2.5"><span class="font-mono text-[15px] font-bold text-[#047857]">{{ summary.matchedCount || 0 }}</span><span class="ml-1 text-[11px] text-[#596274]">完全匹配</span></div>
      <div class="px-3 py-2.5"><span class="font-mono text-[15px] font-bold text-[#b45309]">{{ summary.relatedCount || 0 }}</span><span class="ml-1 text-[11px] text-[#596274]">关联匹配</span></div>
      <div class="px-3 py-2.5"><span class="font-mono text-[15px] font-bold text-[#b91c1c]">{{ summary.missingCount || 0 }}</span><span class="ml-1 text-[11px] text-[#596274]">证据缺失</span></div>
    </div>

    <Teleport to="body">
      <div v-if="open" class="fixed inset-0 z-[80] overscroll-none bg-[#0b1220]/75 p-3 sm:p-5">
        <section class="mx-auto flex h-full w-full max-w-[1680px] flex-col overflow-hidden rounded-lg border border-[#cbd5e1] bg-[#f8fafc] shadow-2xl">
          <header class="flex shrink-0 items-center justify-between gap-4 border-b border-[#dbe3f0] bg-white px-5 py-4 text-[#111827] sm:px-7">
            <div class="min-w-0">
              <div class="flex items-center gap-2 text-[12px] font-semibold leading-5 text-[#1d4ed8]"><GitBranch class="h-4 w-4" />人岗匹配推理链 · 可解释评分</div>
              <h3 class="mt-1 truncate text-[20px] font-semibold leading-7">{{ candidateLabel || chain.candidateName || '候选人' }} → {{ jobLabel || chain.jobName || '目标岗位' }}</h3>
              <p class="mt-1 truncate text-[11px] leading-4 text-[#6b7280]">每项得分均可追溯到简历证据与岗位要求</p>
            </div>
            <div class="flex shrink-0 items-center gap-4">
              <div class="hidden text-right sm:block">
                <p class="text-[11px] text-[#6b7280]">最终匹配度</p>
                <p class="font-mono text-[24px] font-bold">{{ displayNumber(summary.finalScore) }}</p>
              </div>
              <button type="button" class="grid h-10 w-10 place-items-center rounded-md border border-[#cbd5e1] text-[#64748b] transition hover:border-[#9db2d9] hover:bg-[#f3f7ff] hover:text-[#111827]" title="关闭" @click="closeReasoning"><X class="h-5 w-5" /></button>
            </div>
          </header>

          <div class="grid min-h-0 flex-1 lg:grid-cols-[minmax(0,1fr)_360px]">
            <main class="min-h-0 overscroll-contain overflow-y-auto">
              <section class="grid gap-5 border-b border-[#dbe3f0] bg-white px-5 py-5 xl:grid-cols-[220px_minmax(0,1fr)] xl:px-7">
                <button type="button" class="group flex items-center gap-4 text-left" @click="selectSummary">
                  <span class="relative grid h-[104px] w-[104px] shrink-0 place-items-center rounded-full" :style="{ background: `conic-gradient(#10b981 ${scoreDegrees}, #e5e7eb 0deg)` }">
                    <span class="grid h-[82px] w-[82px] place-items-center rounded-full bg-white text-center shadow-inner">
                      <span><strong class="block font-mono text-[27px] leading-8 text-[#111827]">{{ displayNumber(summary.finalScore) }}</strong><small class="text-[11px] font-semibold text-[#6b7280]">最终得分</small></span>
                    </span>
                  </span>
                  <span class="min-w-0">
                    <span class="block text-[13px] font-semibold text-[#1d4ed8]">评分可追溯</span>
                    <span class="mt-1 block text-[13px] leading-5 text-[#4b5563]">{{ summary.formula }}</span>
                    <span class="mt-2 block text-[11px] leading-4 text-[#6b7280]">{{ summary.pathCount || paths.length }} 条路径 · {{ summary.evidenceCount || paths.length }} 条证据</span>
                  </span>
                </button>

                <div class="grid gap-2 sm:grid-cols-2 xl:grid-cols-4">
                  <button v-for="item in dimensions" :key="item.key" type="button" class="rounded-md border border-[#dbe3f0] bg-[#f8fafc] px-3 py-2.5 text-left transition hover:border-[#9db2d9] hover:bg-white" :class="detailMode === 'dimension' && selectedDimensionKey === item.key ? 'ring-2 ring-[#3b82f6]/30' : ''" @click="selectDimension(item)">
                    <span class="flex items-center justify-between gap-2 text-[11px] font-semibold text-[#4b5563]"><span class="truncate">{{ item.label }}</span><span class="font-mono" :class="statusTextClass(item.status)">+{{ displayNumber(item.contribution) }}</span></span>
                    <span class="mt-2 block h-1.5 overflow-hidden rounded-full bg-[#e5e7eb]"><span class="block h-full rounded-full" :class="statusBarClass(item.status)" :style="{ width: `${Math.max(4, Math.min(100, item.score))}%` }" /></span>
                    <span class="mt-1.5 flex justify-between text-[10px] text-[#6b7280]"><span>得分 {{ displayNumber(item.score) }}</span><span>权重 {{ displayNumber(item.weight) }}%</span></span>
                  </button>
                </div>
              </section>

              <section class="px-5 py-5 xl:px-7">
                <div class="mb-5 grid border-b border-[#dbe3f0] sm:grid-cols-3">
                  <button v-for="item in groupItems" :key="item.key" type="button" class="relative flex min-h-[64px] items-center gap-3 border-b-2 px-4 py-3 text-left transition sm:border-b-2" :class="activeGroup === item.key ? 'border-[#1d4ed8] bg-[#eff6ff] text-[#1d4ed8]' : 'border-transparent text-[#596274] hover:bg-white hover:text-[#111827]'" @click="selectGroup(item.key)">
                    <component :is="groupIcon(item.key)" class="h-5 w-5 shrink-0" />
                    <span class="min-w-0">
                      <span class="flex items-center gap-2 text-[13px] font-semibold">
                        <span class="truncate">{{ item.label }}</span>
                        <LoaderCircle v-if="item.key === 'graph' && loading" class="h-3.5 w-3.5 animate-spin" />
                        <strong v-else class="font-mono text-[12px]">{{ item.count }}</strong>
                      </span>
                      <small class="mt-0.5 line-clamp-1 block text-[10px] leading-4 opacity-80">{{ item.description }}</small>
                    </span>
                  </button>
                </div>

                <div class="mb-4 flex flex-wrap items-center justify-between gap-3">
                  <div>
                    <h4 class="text-[16px] font-semibold leading-6 text-[#111827]">{{ activeGroupItem.label }}</h4>
                    <p class="mt-0.5 text-[11px] leading-4 text-[#6b7280]">{{ activeGroupItem.description }}</p>
                  </div>
                  <div v-if="activeGroup !== 'graph'" class="flex flex-wrap items-center gap-3 text-[11px] text-[#596274]">
                    <span class="inline-flex items-center gap-1.5"><i class="h-2.5 w-5 rounded-sm bg-[#3b82f6]" />原始证据</span>
                    <span class="inline-flex items-center gap-1.5"><i class="h-2.5 w-5 rounded-sm bg-[#10b981]" />完全匹配</span>
                    <span class="inline-flex items-center gap-1.5"><i class="h-2.5 w-5 rounded-sm bg-[#f59e0b]" />关联匹配</span>
                    <span class="inline-flex items-center gap-1.5"><i class="h-2.5 w-5 rounded-sm border border-dashed border-[#ef4444] bg-[#fef2f2]" />证据缺失</span>
                  </div>
                </div>

                <div v-if="activeGroup === 'graph'" class="mb-4 overflow-hidden rounded-lg border border-[#cbd5e1] bg-white shadow-sm">
                  <div class="flex flex-wrap items-center justify-between gap-3 border-b border-[#dbe3f0] px-4 py-3">
                    <div class="flex min-w-0 items-center gap-3">
                      <span class="grid h-9 w-9 shrink-0 place-items-center rounded-md bg-[#eff6ff] text-[#1d4ed8]"><Network class="h-5 w-5" /></span>
                      <span class="min-w-0">
                        <span class="block text-[13px] font-semibold text-[#111827]">V2 匹配路径图谱</span>
                        <span class="mt-0.5 block text-[11px] leading-4 text-[#64748b]">{{ loading ? '图谱数据加载中，请稍候' : `${graphNodeCount} 个节点 · ${graphLinkCount} 条关系，可拖拽节点并缩放查看` }}</span>
                      </span>
                    </div>
                    <button type="button" title="适配全图" :disabled="loading || !hasReasoningGraph" class="grid h-9 w-9 shrink-0 place-items-center rounded-md border border-[#dbe3f0] text-[#475569] transition hover:border-[#9db2d9] hover:bg-[#eff6ff] hover:text-[#1d4ed8] disabled:cursor-wait disabled:opacity-40" @click="resetReasoningGraphView">
                      <Maximize2 class="h-4 w-4" />
                    </button>
                  </div>
                  <div class="reasoning-graph-canvas relative h-[360px] cursor-grab overflow-hidden bg-[#f8fafc] active:cursor-grabbing lg:h-[430px]">
                    <div v-if="loading" class="absolute inset-0 z-10 grid place-items-center bg-[#f8fafc] px-6 text-center">
                      <div class="flex flex-col items-center">
                        <LoaderCircle class="h-9 w-9 animate-spin text-[#1d4ed8]" />
                        <p class="mt-3 text-[14px] font-semibold leading-5 text-[#1d4ed8]">正在加载图谱</p>
                        <p class="mt-1 text-[11px] leading-4 text-[#64748b]">正在读取 V2 评分证据与岗位要求关系</p>
                      </div>
                    </div>
                    <VChart
                      v-else-if="hasReasoningGraph"
                      :key="graphRenderKey"
                      class="reasoning-graph-chart absolute inset-0 h-full w-full"
                      :option="reasoningGraphChartOption"
                      autoresize
                      @click="handleReasoningGraphClick"
                    />
                    <div v-else class="grid h-full place-items-center px-6 text-center text-[13px] text-[#64748b]">本次匹配暂无可展示的图谱节点</div>
                  </div>
                </div>

                <button
                  v-if="activeGroup === 'graph'"
                  type="button"
                  class="mb-4 flex w-full items-center justify-between gap-4 rounded-lg border border-[#dbe3f0] bg-white px-4 py-3 text-left transition hover:border-[#9db2d9] hover:bg-[#f8fafc]"
                  :aria-expanded="graphPathsExpanded"
                  @click="graphPathsExpanded = !graphPathsExpanded"
                >
                  <span class="flex min-w-0 items-center gap-3">
                    <GitBranch class="h-5 w-5 shrink-0 text-[#1d4ed8]" />
                    <span class="min-w-0">
                      <span class="block text-[13px] font-semibold text-[#111827]">图谱关联链明细（{{ activePaths.length }}）</span>
                      <span class="mt-0.5 block text-[11px] leading-4 text-[#64748b]">逐条查看评分证据通过 SUPPORTS 连接岗位要求的关系</span>
                    </span>
                  </span>
                  <ChevronDown class="h-5 w-5 shrink-0 text-[#64748b] transition-transform" :class="graphPathsExpanded ? 'rotate-180' : ''" />
                </button>

                <div v-if="(activeGroup !== 'graph' || graphPathsExpanded) && activePaths.length" class="reasoning-scroll overflow-x-auto pb-3">
                  <div :style="{ minWidth: `${activeGridMinWidth}px` }">
                    <div class="reasoning-grid mb-2 px-3" :style="{ gridTemplateColumns: `repeat(${activeStages.length}, minmax(0, 1fr))` }">
                      <div v-for="stage in activeStages" :key="stage.key" class="flex items-center gap-2 px-2 text-[11px] font-semibold text-[#64748b]">
                        <component :is="stageIcon(stage.key)" class="h-3.5 w-3.5" />{{ stage.label }}
                      </div>
                    </div>

                    <div class="space-y-3">
                      <article v-for="path in activePaths" :key="path.id" class="overflow-hidden rounded-lg border bg-white shadow-sm" :class="path.status === 'MISSING' ? 'border-[#fecaca]' : path.status === 'RELATED' ? 'border-[#fde3a7]' : 'border-[#ccebdc]'">
                        <div class="flex items-center justify-between gap-3 border-b px-3 py-2" :class="path.status === 'MISSING' ? 'border-[#fee2e2] bg-[#fff7f7]' : path.status === 'RELATED' ? 'border-[#fef0c7] bg-[#fffbeb]' : 'border-[#d8f3e6] bg-[#f5fcf8]'">
                          <div class="flex min-w-0 items-center gap-2">
                            <component :is="path.status === 'MISSING' ? AlertTriangle : path.status === 'RELATED' ? Info : CheckCircle2" class="h-4 w-4 shrink-0" :class="statusTextClass(path.status)" />
                            <span class="truncate text-[12px] font-semibold text-[#111827]">{{ path.label }}</span>
                            <span class="rounded border px-1.5 py-0.5 text-[10px] font-semibold" :class="path.status === 'MISSING' ? 'border-[#fecaca] text-[#b91c1c]' : path.status === 'RELATED' ? 'border-[#fde68a] text-[#b45309]' : 'border-[#a7f3d0] text-[#047857]'">{{ statusLabel(path.status) }}</span>
                          </div>
                          <span class="shrink-0 font-mono text-[12px] font-bold" :class="statusTextClass(path.status)">{{ pathResultText(path) }}</span>
                        </div>
                        <div class="reasoning-grid px-3 py-3" :style="{ gridTemplateColumns: `repeat(${activeStages.length}, minmax(0, 1fr))` }">
                          <div v-for="(node, index) in path.nodes" :key="node.id" class="relative px-2">
                            <button type="button" class="reasoning-node relative z-10 flex h-[116px] w-full flex-col justify-between overflow-hidden rounded-md border bg-white p-3 text-left transition hover:-translate-y-0.5 hover:shadow-md" :class="[statusClass(node.status), detailMode === 'node' && selectedNodeId === node.id ? 'reasoning-node--selected' : '']" @click="selectNode(node)">
                              <span class="flex items-start justify-between gap-2">
                                <component :is="stageIcon(node.stage)" class="h-4 w-4 shrink-0" :class="statusTextClass(node.status)" />
                                <span class="rounded px-1.5 py-0.5 text-[9px] font-semibold" :class="statusTextClass(node.status)">{{ statusLabel(node.status) }}</span>
                              </span>
                              <span class="min-w-0">
                                <strong class="line-clamp-2 block text-[12px] font-semibold leading-4 text-[#111827]">{{ node.title }}</strong>
                                <small class="mt-1 line-clamp-1 block text-[10px] leading-4 text-[#6b7280]">{{ node.subtitle }}</small>
                              </span>
                            </button>
                            <span v-if="index < path.nodes.length - 1" class="reasoning-connector pointer-events-none absolute left-[calc(100%-3px)] top-1/2 z-0 h-px w-[28px]" :class="path.status === 'MISSING' ? 'reasoning-connector--missing' : path.status === 'RELATED' ? 'bg-[#f59e0b] text-[#f59e0b]' : 'bg-[#10b981] text-[#10b981]'" />
                          </div>
                        </div>
                      </article>
                    </div>
                  </div>
                </div>
                <div v-else-if="activeGroup !== 'graph' || graphPathsExpanded" class="grid min-h-56 place-items-center rounded-lg border border-[#dbe3f0] bg-white text-[13px] text-[#6b7280]">{{ groupEmptyText() }}</div>
              </section>
            </main>

            <aside class="min-h-0 overscroll-contain overflow-y-auto border-t border-[#dbe3f0] bg-white lg:border-l lg:border-t-0">
              <div class="sticky top-0 border-b border-[#e5e7eb] bg-white px-5 py-4">
                <p class="text-[11px] font-semibold tracking-wide text-[#64748b]">解释详情</p>
                <h4 class="mt-1 text-[18px] font-semibold leading-6 text-[#111827]">
                  <template v-if="detailMode === 'summary'">最终匹配度 {{ displayNumber(summary.finalScore) }} 分</template>
                  <template v-else-if="detailMode === 'dimension'">{{ selectedDimension?.label || '评分维度' }}</template>
                  <template v-else>{{ selectedNode?.title || '推理节点' }}</template>
                </h4>
                <p class="mt-1 text-[11px] font-semibold" :class="statusTextClass(detailMode === 'node' ? selectedNode?.status : detailMode === 'dimension' ? selectedDimension?.status : 'MATCHED')">
                  {{ detailMode === 'node' ? stageLabel(selectedNode?.stage) : detailMode === 'dimension' ? statusLabel(selectedDimension?.status) : '最终得分拆解' }}
                </p>
              </div>

              <div class="space-y-5 px-5 py-5 text-[13px] leading-5 text-[#4b5563]">
                <template v-if="detailMode === 'summary'">
                  <div>
                    <p class="text-[11px] font-semibold text-[#64748b]">计算公式</p>
                    <p class="mt-2 rounded-md border border-[#bfdbfe] bg-[#eff6ff] px-3 py-2.5 font-mono text-[12px] leading-5 text-[#1e40af]">{{ summary.formula }}</p>
                  </div>
                  <div class="grid grid-cols-2 gap-2">
                    <div class="rounded-md border border-[#dbe3f0] px-3 py-2"><span class="block text-[10px] text-[#6b7280]">岗位要求评分</span><strong class="font-mono text-[17px] text-[#111827]">{{ displayNumber(summary.finalScore) }}</strong></div>
                    <div class="rounded-md border border-[#dbe3f0] px-3 py-2"><span class="block text-[10px] text-[#6b7280]">Neo4j 作用</span><strong class="text-[13px] font-semibold text-[#111827]">关系辅助与路径解释</strong></div>
                  </div>
                  <div>
                    <p class="text-[11px] font-semibold text-[#64748b]">维度贡献</p>
                    <div class="mt-2 divide-y divide-[#e5e7eb] border-y border-[#e5e7eb]">
                      <div v-for="item in dimensions" :key="`summary-${item.key}`" class="flex items-center justify-between gap-3 py-2"><span>{{ item.label }}</span><strong class="font-mono text-[#111827]">+{{ displayNumber(item.contribution) }}</strong></div>
                    </div>
                  </div>
                </template>

                <template v-else-if="detailMode === 'dimension' && selectedDimension">
                  <div class="grid grid-cols-2 gap-2">
                    <div class="rounded-md border border-[#dbe3f0] px-3 py-2"><span class="block text-[10px] text-[#6b7280]">维度得分</span><strong class="font-mono text-[18px] text-[#111827]">{{ displayNumber(selectedDimension.score) }}</strong></div>
                    <div class="rounded-md border border-[#dbe3f0] px-3 py-2"><span class="block text-[10px] text-[#6b7280]">最终贡献</span><strong class="font-mono text-[18px]" :class="statusTextClass(selectedDimension.status)">+{{ displayNumber(selectedDimension.contribution) }}</strong></div>
                  </div>
                  <div>
                    <p class="text-[11px] font-semibold text-[#64748b]">计算公式</p>
                    <p class="mt-2 rounded-md border border-[#dbe3f0] bg-[#f8fafc] px-3 py-2.5 font-mono text-[12px] text-[#111827]">{{ selectedDimension.formula }}</p>
                  </div>
                  <div>
                    <p class="text-[11px] font-semibold text-[#64748b]">权重与上限</p>
                    <p class="mt-1">模型权重 {{ displayNumber(selectedDimension.weight) }}%，该维度最高可贡献 {{ displayNumber(selectedDimension.maxContribution) }} 分。</p>
                  </div>
                </template>

                <template v-else-if="selectedNode">
                  <div>
                    <p class="text-[11px] font-semibold text-[#64748b]">解释</p>
                    <p class="mt-1 text-[#374151]">{{ selectedNode.description || '暂无补充说明' }}</p>
                  </div>
                  <div v-if="selectedNode.evidences?.length">
                    <div class="flex items-center justify-between gap-3">
                      <p class="text-[11px] font-semibold text-[#64748b]">{{ selectedNode.evidenceLabel || '可追溯证据' }}</p>
                      <span class="text-[10px] text-[#94a3b8]">最多展示 3 条独立证据</span>
                    </div>
                    <div class="mt-2 space-y-2.5">
                      <article v-for="evidence in selectedNode.evidences" :key="String(evidence.evidenceId || evidence.title || evidence.sourceText)" class="rounded-md border border-[#dbe3f0] bg-[#fbfdff] px-3 py-3">
                        <div class="flex flex-wrap items-center gap-2">
                          <span class="rounded border px-1.5 py-0.5 text-[10px] font-semibold" :class="evidenceBadgeClass(evidence)">{{ evidenceBadgeLabel(evidence) }}</span>
                          <span class="text-[10px] font-medium text-[#64748b]">{{ evidenceTypeLabel(evidence.evidenceType) }}</span>
                          <span class="text-[10px] text-[#94a3b8]">{{ evidenceSourceStatusLabel(evidence.sourceStatus) }}</span>
                          <span v-if="evidence.sourcePage" class="text-[10px] text-[#94a3b8]">第 {{ evidence.sourcePage }} 页</span>
                        </div>
                        <p class="mt-2 text-[12px] font-semibold leading-5 text-[#111827]">{{ evidence.title || evidence.matchedSkill || '简历证据' }}</p>

                        <div v-if="evidence.matchField === 'STRUCTURED_SKILLS'" class="mt-2 rounded border border-[#bfdbfe] bg-[#eff6ff] px-2.5 py-2 text-[11px] leading-5 text-[#1e40af]">
                          <p><span class="font-semibold">命中字段：</span>{{ evidence.structuredPath || 'skills' }}</p>
                          <p><span class="font-semibold">命中值：</span><mark class="rounded bg-[#fde68a] px-1 text-[#713f12]">{{ evidence.matchedSkill || selectedNode.highlightTerm }}</mark></p>
                          <p v-if="evidence.structuredSkills?.length" class="break-words"><span class="font-semibold">字段内容：</span>{{ evidence.structuredSkills.join('、') }}</p>
                        </div>

                        <p v-if="evidence.sourceText" class="mt-2 border-l-2 border-[#93c5fd] pl-2.5 text-[11px] leading-5 text-[#475569]">
                          <span v-for="(segment, index) in highlightSegments(evidence.sourceText, evidence.matchedSkill || selectedNode.highlightTerm)" :key="`${index}-${segment.text}`" :class="segment.highlighted ? 'rounded bg-[#fde68a] px-0.5 font-semibold text-[#713f12]' : ''">{{ segment.text }}</span>
                        </p>
                        <p v-else-if="evidence.description" class="mt-2 text-[11px] leading-5 text-[#475569]">{{ evidence.description }}</p>

                        <div class="mt-2 flex flex-wrap gap-x-3 gap-y-1 border-t border-[#e5e7eb] pt-2 text-[10px] text-[#64748b]">
                          <span>关系：{{ evidenceRelationLabel(evidence.relationType) }}</span>
                          <span v-if="evidence.score != null">证据得分：{{ displayNumber(evidence.score) }}</span>
                          <span v-if="evidence.relationCoefficient != null">关系系数：{{ displayNumber(evidence.relationCoefficient) }}</span>
                          <span v-if="evidence.confidence != null">置信度：{{ displayNumber(numeric(evidence.confidence) * 100) }}%</span>
                        </div>
                      </article>
                    </div>
                  </div>
                  <div v-else-if="selectedNode.evidence">
                    <p class="text-[11px] font-semibold text-[#64748b]">{{ selectedNode.evidenceLabel || '评分依据' }}</p>
                    <blockquote class="mt-2 border-l-4 border-[#3b82f6] bg-[#eff6ff] px-3 py-2.5 text-[12px] leading-5 text-[#1e3a5f]">“{{ selectedNode.evidence }}”</blockquote>
                  </div>
                  <div v-if="detailProperties().length">
                    <p class="text-[11px] font-semibold text-[#64748b]">节点数据</p>
                    <dl class="mt-2 divide-y divide-[#e5e7eb] border-y border-[#e5e7eb]">
                      <div v-for="entry in detailProperties()" :key="entry[0]" class="grid grid-cols-[110px_1fr] gap-3 py-2">
                        <dt class="text-[11px] text-[#6b7280]">{{ propertyLabel(entry[0]) }}</dt>
                        <dd class="break-words text-[12px] font-medium text-[#111827]">{{ propertyValue(entry[0], entry[1]) }}</dd>
                      </div>
                    </dl>
                  </div>
                  <div v-if="selectedNode.formula">
                    <p class="text-[11px] font-semibold text-[#64748b]">贡献公式</p>
                    <p class="mt-2 rounded-md border px-3 py-2.5 font-mono text-[12px] leading-5" :class="selectedNode.status === 'MISSING' ? 'border-[#fecaca] bg-[#fff7f7] text-[#991b1b]' : 'border-[#bbf7d0] bg-[#f0fdf4] text-[#166534]'">{{ selectedNode.formula }}</p>
                  </div>
                  <div v-if="selectedPath" class="rounded-md border border-[#dbe3f0] bg-[#f8fafc] px-3 py-2.5">
                    <p class="text-[10px] font-semibold text-[#64748b]">本路径结果</p>
                    <p class="mt-1 font-mono text-[15px] font-bold" :class="statusTextClass(selectedPath.status)">{{ pathResultText(selectedPath) }}</p>
                  </div>
                </template>
              </div>
            </aside>
          </div>
        </section>
      </div>
    </Teleport>
  </section>
</template>

<style scoped>
.reasoning-grid {
  display: grid;
  column-gap: 28px;
}

.reasoning-node--source {
  border-color: #93c5fd;
  box-shadow: inset 3px 0 0 #3b82f6;
}

.reasoning-node--matched {
  border-color: #86efac;
  box-shadow: inset 3px 0 0 #10b981;
}

.reasoning-node--related {
  border-color: #fcd34d;
  box-shadow: inset 3px 0 0 #f59e0b;
}

.reasoning-node--missing {
  border-style: dashed;
  border-color: #f87171;
  background: #fffafa;
  box-shadow: inset 3px 0 0 #ef4444;
}

.reasoning-node--selected {
  outline: 3px solid rgb(59 130 246 / 20%);
  outline-offset: 2px;
}

.reasoning-connector::after {
  position: absolute;
  top: -3px;
  right: -1px;
  width: 7px;
  height: 7px;
  content: '';
  border-top: 1px solid currentColor;
  border-right: 1px solid currentColor;
  transform: rotate(45deg);
}

.reasoning-connector--missing {
  height: 0;
  border-top: 1px dashed #ef4444;
  color: #ef4444;
}

.reasoning-scroll {
  scrollbar-color: #94a3b8 #e2e8f0;
  scrollbar-width: thin;
}

</style>

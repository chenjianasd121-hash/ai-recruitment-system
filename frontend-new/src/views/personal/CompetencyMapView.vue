<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import VChart from 'vue-echarts'
import { use } from 'echarts/core'
import { GraphChart } from 'echarts/charts'
import { LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { AlertCircle, Check, ChevronDown, Code2, Maximize2, Minus, Network, Plus, RefreshCw, Search, UploadCloud, Zap } from 'lucide-vue-next'
import { resumeApi } from '@/services/api/resumeApi'
import { isResumeRequiredError } from '@/services/adapters/resume-state.adapter'
import FooterInfoLinks from '@/components/layout/FooterInfoLinks.vue'
import type { ResumeGraph, ResumeGraphCategory, ResumeGraphEdge, ResumeGraphNode, ResumeProfile } from '@/types/resume'
import { readViewCache, writeViewCache } from '@/services/cache/viewCache'

const GRAPH_RESUMES_CACHE_KEY = 'personal-graph-resumes-v1'

use([GraphChart, LegendComponent, TooltipComponent, CanvasRenderer])

const route = useRoute()
const graph = ref<ResumeGraph | null>(null)
const resumes = ref<ResumeProfile[]>([])
const selectedGraphKey = ref('')
const graphPickerOpen = ref(false)
const graphMode = computed(() => graph.value?.graphType === 'PERSON' ? 'aggregate' : 'resume')
const loading = ref(false)
const error = ref('')
const needsResume = ref(false)
const query = ref('')
const selectedNodeId = ref('')
const zoomLevel = ref(1)
const chartKey = ref(0)
const chartRef = ref<InstanceType<typeof VChart> | null>(null)
const showAbility = ref(true)

type ChartInstanceLike = {
  getWidth?: () => number
  getHeight?: () => number
  _chartsViews?: Array<{
    type?: string
    _controller?: {
      setPointerChecker?: (checker: (event: unknown, x: number, y: number) => boolean) => void
    }
  }>
}

const categoryColors: Record<string, string> = {
  PERSON: '#1d4ed8',
  RESUME: '#0f766e',
  SKILL: '#059669',
  ABILITY: '#0891b2',
  PROJECT: '#8b5cf6',
  CITY: '#f97316',
  JOB: '#db2777',
  EVIDENCE: '#4f6fae',
  REQUIREMENT: '#7c5caa'
}

const hasGraph = computed(() => Boolean(graph.value?.nodes?.length))
const graphNodes = computed(() => graph.value?.nodes || [])
const graphLinks = computed(() => graph.value?.links || [])
const searchKeyword = computed(() => normalizeKeyword(query.value))
const resumeLookup = computed(() => {
  const map = new Map<string, ResumeProfile>()
  resumes.value.forEach((resume) => {
    if (resume.resumeId != null) map.set(String(resume.resumeId), resume)
  })
  return map
})
const resumeNameCounts = computed(() => {
  const counts = new Map<string, number>()
  graphNodes.value
    .filter((node) => normalizeCategory(node.category) === 'RESUME')
    .forEach((node) => {
      const key = normalizeKeyword(node.name)
      if (!key) return
      counts.set(key, (counts.get(key) || 0) + 1)
    })
  return counts
})

const graphOptions = computed(() => {
  const options: Array<{ value: string; title: string; subtitle: string; badge: string }> = []
  const selfResumes = resumes.value.filter((resume) => !isSampleResume(resume) && resume.includeInProfile !== false)
  if (selfResumes.length) {
    options.push({
      value: 'aggregate',
      title: '综合能力图谱',
      subtitle: `整合 ${selfResumes.length} 份我的简历能力`,
      badge: '综合'
    })
  }
  resumes.value.forEach((resume, index) => {
    options.push({
      value: `resume:${resume.resumeId}`,
      title: graphOptionLabel(resume),
      subtitle: resume.updatedAt ? `更新于 ${formatGraphTime(resume.updatedAt)}` : `简历版本 ${resume.versionNo || index + 1}`,
      badge: isSampleResume(resume) ? '样例' : '我的'
    })
  })
  return options
})

const selectedGraphOption = computed(() =>
  graphOptions.value.find((option) => option.value === selectedGraphKey.value) || graphOptions.value[0]
)

const categories = computed<ResumeGraphCategory[]>(() => {
  const explicit = graph.value?.categories?.length ? graph.value.categories : []
  const seen = new Set(explicit.map((item) => item.name))
  const merged = [...explicit]
  graphNodes.value.forEach((node) => {
    const category = normalizeCategory(node.category)
    if (!seen.has(category)) {
      seen.add(category)
      merged.push({ name: category, label: categoryLabel(category) })
    }
  })
  return merged.length ? merged : [{ name: 'SKILL', label: '技能' }]
})

const directMatchIds = computed(() => {
  const keyword = searchKeyword.value
  if (!keyword) return new Set<string>()
  const exactMatches = graphNodes.value.filter((node) => nodeSearchNames(node).some((name) => normalizeKeyword(name) === keyword))
  if (exactMatches.length) return new Set(exactMatches.map((node) => node.id))

  const nameMatches = graphNodes.value.filter((node) => nodeSearchNames(node).some((name) => normalizeKeyword(name).includes(keyword)))
  if (nameMatches.length) return new Set(nameMatches.map((node) => node.id))

  return new Set(graphNodes.value.filter((node) => searchableText(node).includes(keyword)).map((node) => node.id))
})

const visibleMatchIds = computed(() => {
  if (!searchKeyword.value) return new Set(graphNodes.value.map((node) => node.id))
  const ids = new Set(directMatchIds.value)
  if (!ids.size) return ids
  graphLinks.value.forEach((link) => {
    const source = String(link.source)
    const target = String(link.target)
    if (directMatchIds.value.has(source)) ids.add(target)
    if (directMatchIds.value.has(target)) ids.add(source)
  })
  return ids
})

const chartVisibleIds = computed(() => {
  if (!searchKeyword.value) return new Set(graphNodes.value.map((node) => node.id))
  return visibleMatchIds.value
})

const selectedNeighborIds = computed(() => {
  if (!selectedNodeId.value) return new Set<string>()
  const ids = new Set<string>()
  graphLinks.value.forEach((link) => {
    const source = String(link.source)
    const target = String(link.target)
    if (source === selectedNodeId.value) ids.add(target)
    if (target === selectedNodeId.value) ids.add(source)
  })
  return ids
})

const chartNodes = computed(() =>
  graphNodes.value.filter((node) => chartVisibleIds.value.has(node.id)).map((node) => {
    const matched = !searchKeyword.value || visibleMatchIds.value.has(node.id)
    const direct = directMatchIds.value.has(node.id)
    const selected = selectedNodeId.value === node.id
    const selectedNeighbor = selectedNeighborIds.value.has(node.id)
    const category = normalizeCategory(node.category)
    const importance = node.importance || ''
    const isRoot = node.id === graph.value?.rootId
    const baseSize = node.symbolSize || graphNodeSize(category, importance, Number(node.weight || 1), isRoot)
    return {
      id: node.id,
      name: nodeDisplayName(node),
      value: nodeEvidenceCount(node),
      category: categoryIndex(category),
      symbolSize: selected ? Math.round(baseSize * 1.28) : selectedNeighbor ? Math.round(baseSize * 1.08) : baseSize,
      draggable: node.draggable ?? true,
      properties: node.properties || {},
      itemStyle: {
        color: categoryColor(category),
        opacity: matched ? 1 : 0.16,
        borderColor: selected ? '#f59e0b' : direct ? '#fbbf24' : '#ffffff',
        borderWidth: selected ? 5 : direct ? 4 : 2,
        shadowBlur: selected ? 16 : selectedNeighbor ? 8 : 0,
        shadowColor: selected ? 'rgba(245, 158, 11, 0.35)' : 'rgba(15, 118, 110, 0.18)'
      },
      label: {
        color: matched ? '#121c2a' : '#94a3b8',
        fontWeight: selected || direct ? 700 : 500,
        fontSize: selected ? 14 : 12
      }
    }
  })
)

const chartLinks = computed(() =>
  graphLinks.value.map((link) => {
    const source = String(link.source)
    const target = String(link.target)
    const inVisibleGraph = chartVisibleIds.value.has(source) && chartVisibleIds.value.has(target)
    const selected = selectedNodeId.value && (source === selectedNodeId.value || target === selectedNodeId.value)
    if (!inVisibleGraph) return null
    const matched = !searchKeyword.value || (visibleMatchIds.value.has(source) && visibleMatchIds.value.has(target))
    return {
      source,
      target,
      name: relationLabel(link),
      value: 1,
      lineStyle: {
        width: selected ? 3.2 : 1.4,
        opacity: selected ? 0.88 : matched ? 0.68 : 0.12,
        color: selected ? '#f59e0b' : '#94a3b8'
      }
    }
  }).filter((link): link is NonNullable<typeof link> => Boolean(link))
)

const chartOption = computed(() => ({
  backgroundColor: 'transparent',
  tooltip: {
    trigger: 'item',
    formatter: (params: { dataType?: string; data?: Record<string, unknown>; name?: string; value?: number }) => {
      if (params.dataType === 'edge') {
        return relationLabel(asRecord(params.data))
      }
      const data = params.data || {}
      const node = graphNodes.value.find((item) => item.id === String(data.id || ''))
      return node ? nodeTooltip(node) : String(params.name || '')
    }
  },
  legend: {
    show: false
  },
  series: [
    {
      type: 'graph',
      layout: 'force',
      cursor: 'grab',
      roam: true,
      zoom: zoomLevel.value,
      draggable: true,
      data: chartNodes.value,
      links: chartLinks.value,
      categories: categories.value.map((item) => ({
        name: item.label || categoryLabel(item.name),
        itemStyle: { color: categoryColor(item.name) }
      })),
      force: {
        initLayout: 'circular',
        repulsion: 760,
        gravity: 0.035,
        edgeLength: [135, 240],
        friction: 0.32,
        layoutAnimation: true
      },
      label: {
        show: true,
        position: 'right',
        formatter: '{b}',
        fontSize: 12,
        overflow: 'truncate',
        width: 120
      },
      edgeSymbol: ['none', 'arrow'],
      edgeSymbolSize: 7,
      emphasis: {
        focus: 'adjacency',
        lineStyle: { width: 4, opacity: 0.9 }
      }
    }
  ]
}))

const selectedNode = computed(() => {
  if (!graphNodes.value.length) return null
  return graphNodes.value.find((node) => node.id === selectedNodeId.value) || graphNodes.value[0]
})
const selectedNodeName = computed(() => selectedNode.value ? nodeDisplayName(selectedNode.value) : '')
const selectedNodeSubtitle = computed(() => {
  if (!selectedNode.value || normalizeCategory(selectedNode.value.category) !== 'RESUME') return ''
  const original = textValue(selectedNode.value.name)
  return normalizeKeyword(original) === normalizeKeyword(selectedNodeName.value) ? '' : original
})

const selectedProperties = computed(() => asRecord(selectedNode.value?.properties))
const selectedCategory = computed(() => categoryLabel(selectedNode.value?.category))
const selectedEvidenceCount = computed(() => {
  if (!selectedNode.value) return 0
  const category = normalizeCategory(selectedNode.value.category)
  if (category === 'PERSON' || category === 'RESUME') return Number(graph.value?.summary?.evidenceCount || 0)
  return nodeEvidenceCount(selectedNode.value)
})
const selectedProjectCount = computed(() => {
  if (!selectedNode.value) return 0
  const category = normalizeCategory(selectedNode.value.category)
  if (category === 'PERSON' || category === 'RESUME') return Number(graph.value?.summary?.projectCount || 0)
  return nodeRelatedCount(selectedNode.value.id, 'PROJECT')
})
const selectedResumeCount = computed(() => {
  if (!selectedNode.value) return 0
  if (normalizeCategory(selectedNode.value.category) === 'PERSON') return Number(graph.value?.summary?.resumeCount || 0)
  if (normalizeCategory(selectedNode.value.category) === 'RESUME') return 1
  return nodeRelatedCount(selectedNode.value.id, 'RESUME')
})
const selectedSupportStatus = computed(() => {
  if (selectedEvidenceCount.value > 0) return '有直接依据'
  if (selectedProjectCount.value > 0 || relatedNodes.value.length > 0) return '有关联信息'
  return '待补充依据'
})
const selectedDescription = computed(() =>
  textValue(selectedProperties.value.evidence)
  || textValue(selectedProperties.value.description)
  || textValue(selectedProperties.value.note)
  || textValue(selectedProperties.value.summary)
)

const relatedNodes = computed(() => {
  if (!selectedNode.value) return []
  const nodeMap = new Map(graphNodes.value.map((node) => [node.id, node]))
  const rows: Array<{ id: string; name: string; note: string; color: string }> = []
  graphLinks.value.forEach((link) => {
    const source = String(link.source)
    const target = String(link.target)
    const selectedId = selectedNode.value?.id
    if (source !== selectedId && target !== selectedId) return
    const otherId = source === selectedId ? target : source
    const node = nodeMap.get(otherId)
    if (!node) return
    rows.push({
      id: node.id,
      name: nodeDisplayName(node),
      note: relationNote(link),
      color: categoryColor(node.category)
    })
  })
  return rows.slice(0, 6)
})

const competencyRows = computed(() => {
  const fromApi = graph.value?.competencies || []
  const rows = fromApi.length
    ? fromApi.map((item) => ({
        id: item.id || item.name || '',
        name: item.name || '未命名能力',
        evidenceCount: Number(item.evidenceCount || (item.evidence ? 1 : 0)),
        projectCount: Number(item.projectCount || nodeRelatedCount(String(item.id || ''), 'PROJECT')),
        resumeCount: Number(item.resumeCount || nodeRelatedCount(String(item.id || ''), 'RESUME')),
        evidence: item.evidence || '',
        skillType: item.skillType || '技能'
      }))
    : graphNodes.value
        .filter((node) => normalizeCategory(node.category) === 'SKILL')
        .map((node) => ({
          id: node.id,
          name: node.name,
          evidenceCount: nodeEvidenceCount(node),
          projectCount: nodeRelatedCount(node.id, 'PROJECT'),
          resumeCount: nodeRelatedCount(node.id, 'RESUME'),
          evidence: textValue(asRecord(node.properties).evidence),
          skillType: textValue(asRecord(node.properties).skillType) || '技能'
        }))
  const keyword = searchKeyword.value
  const sorted = rows.sort((a, b) => b.evidenceCount - a.evidenceCount || b.projectCount - a.projectCount || a.name.localeCompare(b.name, 'zh-CN'))
  if (!keyword) return sorted

  const exactMatches = sorted.filter((item) => normalizeKeyword(item.name) === keyword)
  if (exactMatches.length) return exactMatches

  const nameMatches = sorted.filter((item) => normalizeKeyword(item.name).includes(keyword))
  if (nameMatches.length) return nameMatches

  return sorted.filter((item) => normalizeKeyword(`${item.name} ${item.skillType}`).includes(keyword))
})

const skillNodeCount = computed(() => graphNodes.value.filter((node) => normalizeCategory(node.category) === 'SKILL').length)
const summaryCards = computed(() => {
  if (graphMode.value === 'aggregate') {
    const resumeCount = graph.value?.summary?.resumeCount || 0
    const skillCount = graph.value?.summary?.skillCount || skillNodeCount.value
    const projectCount = graph.value?.summary?.projectCount || graphNodes.value.filter((node) => normalizeCategory(node.category) === 'PROJECT').length
    const evidenceCount = graph.value?.summary?.evidenceCount ?? competencyRows.value.reduce((sum, item) => sum + item.evidenceCount, 0)
    return [
      { label: '简历数量', value: String(resumeCount) },
      { label: '技能总数', value: String(skillCount) },
      { label: '项目总数', value: String(projectCount) },
      { label: '直接依据', value: `${evidenceCount} 条` }
    ]
  }
  const skillCount = searchKeyword.value
    ? competencyRows.value.length
    : graph.value?.summary?.skillCount || graph.value?.summary?.competencyCount || skillNodeCount.value || graph.value?.summary?.nodeCount || graphNodes.value.length
  const projectCount = graph.value?.summary?.projectCount || graphNodes.value.filter((node) => normalizeCategory(node.category) === 'PROJECT').length
  const evidenceCount = graph.value?.summary?.evidenceCount ?? competencyRows.value.reduce((sum, item) => sum + item.evidenceCount, 0)
  const documentedSkillCount = graph.value?.summary?.documentedSkillCount ?? competencyRows.value.filter((item) => item.evidenceCount > 0).length
  return [
    { label: '技能数量', value: String(skillCount) },
    { label: '有依据技能', value: String(documentedSkillCount) },
    { label: '直接依据', value: `${evidenceCount} 条` },
    { label: '项目数量', value: String(projectCount) }
  ]
})

onMounted(() => {
  loadInitialGraph()
})

watch(searchKeyword, () => {
  if (!graphNodes.value.length) return
  const firstMatchId = directMatchIds.value.values().next().value
  selectedNodeId.value = firstMatchId || graph.value?.rootId || graphNodes.value[0]?.id || ''
})

async function loadInitialGraph() {
  const cachedResumes = readViewCache<ResumeProfile[]>(GRAPH_RESUMES_CACHE_KEY)
  if (cachedResumes?.length) {
    resumes.value = cachedResumes
    selectInitialGraphKey()
    applyCachedGraph()
  }
  loading.value = !graph.value
  error.value = ''
  needsResume.value = false
  try {
    resumes.value = await resumeApi.getMyResumes()
    writeViewCache(GRAPH_RESUMES_CACHE_KEY, resumes.value)
    if (!resumes.value.length) {
      needsResume.value = true
      graph.value = null
      return
    }
    selectInitialGraphKey()
    applyCachedGraph()
    await loadSelectedGraph()
  } catch (loadError) {
    handleGraphError(loadError)
  } finally {
    loading.value = false
  }
}

async function loadGraph() {
  loading.value = !graph.value
  error.value = ''
  needsResume.value = false
  try {
    await loadSelectedGraph()
  } catch (loadError) {
    handleGraphError(loadError)
  } finally {
    loading.value = false
  }
}

async function loadSelectedGraph() {
  if (selectedGraphKey.value === 'aggregate') {
    applyGraphAndCache(await resumeApi.getCurrentPersonGraph({ includeAbility: showAbility.value }))
    return
  }
  const resumeId = selectedGraphKey.value.replace('resume:', '')
  if (!resumeId) {
    applyGraphAndCache(await resumeApi.getResumeGraph(undefined, { includeAbility: showAbility.value }))
    return
  }
  try {
    applyGraphAndCache(await resumeApi.getResumeGraph(resumeId, { includeAbility: showAbility.value }))
  } catch (loadError) {
    if (isGraphNotSyncedError(loadError)) {
      applyGraphAndCache(await resumeApi.syncResumeGraph(resumeId, { includeAbility: showAbility.value }))
      return
    }
    throw loadError
  }
}

function toggleAbility() {
  if (loading.value) return
  showAbility.value = !showAbility.value
  void loadGraph()
}

function selectGraphOption(value: string) {
  graphPickerOpen.value = false
  if (value === selectedGraphKey.value) return
  selectedGraphKey.value = value
  if (!applyCachedGraph()) graph.value = null
  void loadGraph()
}

function selectInitialGraphKey() {
  const queryResumeId = textValue(route.query.resumeId)
  if (queryResumeId) {
    selectedGraphKey.value = `resume:${queryResumeId}`
  } else if (resumes.value.some((resume) => !isSampleResume(resume) && resume.includeInProfile !== false)) {
    selectedGraphKey.value = 'aggregate'
  } else if (resumes.value[0]?.resumeId) {
    selectedGraphKey.value = `resume:${resumes.value[0].resumeId}`
  }
}

function graphCacheKey() {
  return `personal-graph-v2:${selectedGraphKey.value || 'default'}:ability:${showAbility.value ? 1 : 0}`
}

function applyCachedGraph() {
  const cached = readViewCache<ResumeGraph>(graphCacheKey())
  if (!cached) return false
  applyGraph(cached)
  return true
}

function applyGraphAndCache(data: ResumeGraph) {
  applyGraph(data)
  writeViewCache(graphCacheKey(), data)
}

function graphNodeSize(category: string, importance: string, weight: number, isRoot: boolean) {
  if (importance === 'primary' || isRoot) return graphMode.value === 'aggregate' ? 72 : 68
  if (importance === 'secondary') return graphMode.value === 'aggregate' ? 50 : 44
  if (category === 'SKILL') return graphMode.value === 'aggregate' ? 36 + Math.min(20, Math.max(1, weight) * 6) : 42
  if (category === 'ABILITY') return graphMode.value === 'aggregate' ? 40 : 42
  if (category === 'RESUME') return graphMode.value === 'aggregate' ? 50 : 68
  if (category === 'PERSON') return graphMode.value === 'aggregate' ? 72 : 44
  if (category === 'PROJECT') return 46
  if (category === 'CITY') return 38
  if (category === 'JOB') return 46
  return 36
}

function resumeOwnerType(resume?: ResumeProfile | null) {
  return String(resume?.resumeOwnerType || resume?.ownerType || resume?.sourceType || 'SELF').toUpperCase()
}

function isSampleResume(resume?: ResumeProfile | null) {
  return resumeOwnerType(resume) === 'SAMPLE'
}

function nodeDisplayName(node: ResumeGraphNode) {
  const category = normalizeCategory(node.category)
  if (category === 'EVIDENCE') {
    const properties = asRecord(node.properties)
    return textValue(properties.displayName)
      || textValue(properties.title)
      || evidenceTypeLabel(textValue(properties.evidenceType))
      || '简历证据'
  }
  if (category !== 'RESUME') return node.name || '未命名节点'
  const resume = resumeForNode(node)
  const properties = asRecord(node.properties)
  const originalName = textValue(node.name) || '简历'
  const title = textValue(resume?.title || properties.title).trim()
  const duplicateName = (resumeNameCounts.value.get(normalizeKeyword(originalName)) || 0) > 1
  if (title && normalizeKeyword(title) !== normalizeKeyword(originalName)) return title
  if (!duplicateName) return title || originalName
  const suffix = resumeIdentityText(resume, node)
  return suffix ? `${originalName} · ${suffix}` : originalName
}

function nodeSearchNames(node: ResumeGraphNode) {
  const resume = resumeForNode(node)
  const properties = asRecord(node.properties)
  const resumeId = resumeIdFromNode(node)
  return Array.from(new Set([
    node.name,
    nodeDisplayName(node),
    resume?.title,
    resume?.name,
    resume?.versionNo ? `版本${resume.versionNo}` : '',
    textValue(properties.title),
    textValue(properties.documentId),
    textValue(properties.resumeId),
    resumeId ? `简历${resumeId}` : ''
  ].map((item) => textValue(item).trim()).filter(Boolean)))
}

function resumeForNode(node: ResumeGraphNode) {
  const resumeId = resumeIdFromNode(node)
  return resumeId ? resumeLookup.value.get(resumeId) : undefined
}

function resumeIdFromNode(node: ResumeGraphNode) {
  const properties = asRecord(node.properties)
  const fromProperties = textValue(properties.resumeId || properties.rawResumeId).trim()
  if (fromProperties) return fromProperties
  const matched = textValue(node.id).match(/^resume:(.+)$/)
  return matched?.[1] || ''
}

function resumeIdentityText(resume: ResumeProfile | undefined, node: ResumeGraphNode) {
  const properties = asRecord(node.properties)
  const title = textValue(resume?.title || properties.title).trim()
  if (title) return title
  if (resume?.versionNo) return `版本${resume.versionNo}`
  const resumeId = resumeIdFromNode(node)
  return resumeId ? `ID ${resumeId}` : ''
}

function graphOptionLabel(resume: ResumeProfile) {
  return resume.title || resume.name || `我的简历-版本${resume.versionNo || ''}`
}

function formatGraphTime(value: string) {
  return value.replace('T', ' ').slice(0, 16)
}

async function loadLegacyGraph() {
  loading.value = true
  error.value = ''
  needsResume.value = false
  try {
    applyGraph(await resumeApi.getResumeGraph(undefined, { includeAbility: showAbility.value }))
  } catch (loadError) {
    if (isGraphNotSyncedError(loadError)) {
      try {
        applyGraph(await resumeApi.syncResumeGraph(undefined, { includeAbility: showAbility.value }))
      } catch (syncError) {
        handleGraphError(syncError)
      }
    } else {
      handleGraphError(loadError)
    }
  } finally {
    loading.value = false
  }
}

function applyGraph(data: ResumeGraph) {
  const nodeMap = new Map<string, ResumeGraphNode>()
  ;(data.nodes || []).forEach((node) => {
    if (!node.id || nodeMap.has(node.id)) return
    nodeMap.set(node.id, { ...node, category: normalizeCategory(node.category) })
  })
  const normalizedNodes = Array.from(nodeMap.values())
  const nodeIds = new Set(normalizedNodes.map((node) => node.id))
  const normalizedLinks = (data.links || []).filter((link, index, links) => {
    const source = String(link.source || '')
    const target = String(link.target || '')
    if (!source || !target || !nodeIds.has(source) || !nodeIds.has(target)) return false
    return links.findIndex((item) => String(item.source) === source && String(item.target) === target && relationLabel(item) === relationLabel(link)) === index
  })
  graph.value = {
    ...data,
    graphType: normalizeCategory(data.graphType),
    nodes: normalizedNodes,
    links: normalizedLinks
  }
  selectedNodeId.value = data.rootId || normalizedNodes.find((node) => normalizeCategory(node.category) === 'PERSON')?.id || normalizedNodes.find((node) => node.category === graph.value?.graphType)?.id || normalizedNodes[0]?.id || ''
  void nextTick(expandGraphRoamHitArea)
}

function handleGraphError(loadError: unknown) {
  if (graph.value) return
  selectedNodeId.value = ''
  if (isResumeRequiredError(loadError)) {
    needsResume.value = true
  } else {
    error.value = '请求失败'
  }
}

function isGraphNotSyncedError(loadError: unknown) {
  const candidate = loadError as { status?: number; message?: string }
  return candidate.status === 404 && String(candidate.message || '').includes('简历图谱尚未同步')
}

function handleChartClick(params: unknown) {
  const event = asRecord(params)
  const data = asRecord(event.data)
  if (event.dataType === 'node' && data.id) {
    selectedNodeId.value = String(data.id)
  }
}

function getChartInstance() {
  const exposed = chartRef.value as unknown as { chart?: unknown } | null
  const chart = exposed?.chart
  if (!chart) return null
  if (typeof chart === 'object' && 'value' in chart) {
    return ((chart as { value?: ChartInstanceLike }).value || null)
  }
  return chart as ChartInstanceLike
}

function expandGraphRoamHitArea() {
  const chart = getChartInstance()
  const graphView = chart?._chartsViews?.find((view) => view.type === 'graph')
  if (!chart?.getWidth || !chart.getHeight || !graphView?._controller?.setPointerChecker) return
  graphView._controller.setPointerChecker((_event, x, y) => (
    x >= 0 && y >= 0 && x <= chart.getWidth!() && y <= chart.getHeight!()
  ))
}

function zoomIn() {
  zoomLevel.value = Math.min(2.4, Number((zoomLevel.value + 0.15).toFixed(2)))
}

function zoomOut() {
  zoomLevel.value = Math.max(0.45, Number((zoomLevel.value - 0.15).toFixed(2)))
}

function resetView() {
  zoomLevel.value = 1
  selectedNodeId.value = graph.value?.rootId || graphNodes.value[0]?.id || ''
  chartKey.value += 1
}

function searchableText(node: ResumeGraphNode) {
  const properties = asRecord(node.properties)
  return normalizeKeyword([
    ...nodeSearchNames(node),
    textValue(properties.skillType),
    textValue(properties.evidence),
    textValue(properties.description)
  ].join(' '))
}

function categoryDisplayName(category?: string) {
  return categories.value.find((item) => item.name === category)?.label || categoryLabel(category)
}

function categoryIndex(category?: string) {
  const index = categories.value.findIndex((item) => item.name === category)
  return index >= 0 ? index : 0
}

function categoryLabel(category?: string) {
  const labels: Record<string, string> = {
    PERSON: '人才',
    RESUME: '简历',
    SKILL: '技能',
    ABILITY: '能力方向',
    PROJECT: '项目',
    CITY: '城市',
    JOB: '岗位',
    EVIDENCE: '简历证据',
    REQUIREMENT: '岗位要求'
  }
  return labels[normalizeCategory(category)] || category || '节点'
}

function categoryColor(category?: string) {
  return categoryColors[normalizeCategory(category)] || '#0f766e'
}

function normalizeCategory(category?: string) {
  const normalized = String(category || '').toUpperCase()
  return ['PERSON', 'RESUME', 'SKILL', 'ABILITY', 'PROJECT', 'CITY', 'JOB', 'EVIDENCE', 'REQUIREMENT'].includes(normalized) ? normalized : normalized || 'SKILL'
}

function relationLabel(link: ResumeGraphEdge | Record<string, unknown>) {
  const label = textValue(link.label)
  if (label) return label
  const raw = textValue(link.type) || textValue(link.name)
  const labels: Record<string, string> = {
    HAS_RESUME: '拥有简历',
    HAS_SKILL: '掌握技能',
    HAS_PROJECT: '项目经历',
    USED_SKILL: '使用技术',
    BELONGS_TO: '能力方向',
    MATCHES: '岗位匹配',
    EXPECT_CITY: '意向城市',
    CURRENT_CITY: '当前城市',
    HAS_EVIDENCE: '包含证据',
    USES_SKILL: '证明技能',
    HAS_REQUIREMENT: '包含要求',
    SUPPORTS: '支持要求'
  }
  return labels[raw] || raw || '关联'
}

function evidenceTypeLabel(value?: string) {
  const labels: Record<string, string> = {
    IDENTITY: '基本信息证据',
    EDUCATION: '教育证据',
    WORK: '工作证据',
    PROJECT: '项目证据',
    SKILL_CLAIM: '技能证据',
    CERTIFICATE: '证书证据',
    AWARD: '奖项证据',
    ASSESSMENT: '测评证据'
  }
  return labels[String(value || '').toUpperCase()] || ''
}

function relationNote(link: ResumeGraphEdge) {
  return relationLabel(link)
}

function nodeEvidenceCount(node: ResumeGraphNode) {
  const properties = asRecord(node.properties)
  const explicitCount = Number(properties.evidenceCount)
  const linkedCount = graphLinks.value.filter((link) => {
    if (String(link.source) !== node.id && String(link.target) !== node.id) return false
    if (String(link.type || '').toUpperCase() === 'USES_SKILL') return true
    const otherId = String(link.source) === node.id ? String(link.target) : String(link.source)
    return normalizeCategory(graphNodes.value.find((item) => item.id === otherId)?.category) === 'EVIDENCE'
  }).length
  return Math.max(Number.isFinite(explicitCount) ? Math.max(0, Math.round(explicitCount)) : 0, linkedCount, textValue(properties.evidence).trim() ? 1 : 0)
}

function nodeRelatedCount(nodeId: string, category: string) {
  const nodeMap = new Map(graphNodes.value.map((node) => [node.id, node]))
  const relatedIds = new Set<string>()
  graphLinks.value.forEach((link) => {
    const source = String(link.source)
    const target = String(link.target)
    if (source !== nodeId && target !== nodeId) return
    const otherId = source === nodeId ? target : source
    if (normalizeCategory(nodeMap.get(otherId)?.category) === category) relatedIds.add(otherId)
  })
  return relatedIds.size
}

function nodeTooltip(node: ResumeGraphNode) {
  const category = normalizeCategory(node.category)
  const lines = [escapeHtml(nodeDisplayName(node)), `类型：${escapeHtml(categoryLabel(category))}`]
  if (category === 'SKILL') {
    lines.push(`简历依据：${nodeEvidenceCount(node)} 条`)
    lines.push(`项目关联：${nodeRelatedCount(node.id, 'PROJECT')} 个`)
  } else if (category === 'EVIDENCE') {
    const sourceStatus = textValue(asRecord(node.properties).sourceStatus)
    if (sourceStatus) lines.push(`来源状态：${escapeHtml(sourceStatusLabel(sourceStatus))}`)
  }
  return lines.join('<br/>')
}

function sourceStatusLabel(value: string) {
  const labels: Record<string, string> = {
    RESUME_EXPLICIT: '简历原文',
    AI_NORMALIZED: 'AI 规范化',
    AI_INFERRED: 'AI 推断',
    USER_CONFIRMED: '用户确认',
    ASSESSMENT_VERIFIED: '测评验证',
    MISSING: '缺少依据'
  }
  return labels[value.toUpperCase()] || value
}

function escapeHtml(value: unknown) {
  return textValue(value).replace(/[&<>"']/g, (char) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  })[char] || char)
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {}
}

function textValue(value: unknown) {
  return value == null ? '' : String(value)
}

function normalizeKeyword(value: unknown) {
  return textValue(value)
    .trim()
    .toLowerCase()
    .replace(/[\s_\-./]+/g, '')
}

function formatDateTime(value: unknown) {
  const text = textValue(value)
  if (!text) return '-'
  const date = new Date(text)
  if (Number.isNaN(date.getTime())) return text.replace('T', ' ')
  const pad = (number: number) => String(number).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

</script>

<template>
  <div class="flex min-h-[calc(100vh-64px-48px)] flex-col bg-[#f8f9ff] text-[#121c2a]">
    <div v-if="needsResume" class="grid min-h-[calc(100vh-160px)] flex-1 place-items-center px-6 py-10">
      <section class="w-full max-w-xl rounded-lg border border-[#c4c5d7] bg-white px-8 py-10 text-center shadow-sm">
        <div class="mx-auto grid h-20 w-20 place-items-center rounded-full bg-[#eff4ff] text-[#0037b0]">
          <UploadCloud class="h-10 w-10" />
        </div>
        <h2 class="mt-6 text-[24px] font-semibold leading-8 text-[#121c2a]">请先上传简历并解析</h2>
        <p class="mx-auto mt-3 max-w-md text-[14px] leading-[22px] text-[#434655]">个人能力图谱需要基于解析后的简历生成，请到简历中心完成上传和 AI 解析。</p>
        <RouterLink class="mt-6 inline-flex items-center justify-center rounded-lg bg-[#1d4ed8] px-5 py-2.5 text-[14px] font-semibold leading-[22px] text-white transition hover:bg-[#0037b0]" to="/personal/resume">
          前往简历中心
        </RouterLink>
      </section>
    </div>

    <div v-else class="flex h-[calc(100vh-160px)] min-h-[640px] max-h-[820px] flex-1 gap-6 overflow-hidden">
      <section class="relative flex min-h-[640px] flex-1 flex-col overflow-hidden rounded-lg border border-[#c4c5d7] bg-white shadow-sm">
        <div class="absolute left-6 top-6 z-20 w-[310px]">
          <button
            type="button"
            class="flex w-full items-center gap-3 rounded-full border border-[#c4c5d7] bg-white/95 px-4 py-2.5 text-left shadow-md backdrop-blur transition hover:border-[#91a5d8] hover:shadow-lg focus:outline-none focus:ring-2 focus:ring-[#b7c4ff]"
            :aria-expanded="graphPickerOpen"
            @click="graphPickerOpen = !graphPickerOpen"
          >
            <span class="shrink-0 rounded-full bg-[#eff4ff] px-2.5 py-1 text-[12px] font-bold leading-4 text-[#1d4ed8]">图谱视图</span>
            <span class="min-w-0 flex-1 truncate text-[14px] font-semibold leading-5 text-[#121c2a]">{{ selectedGraphOption?.title || '选择图谱' }}</span>
            <ChevronDown class="h-4 w-4 shrink-0 text-[#434655] transition" :class="{ 'rotate-180': graphPickerOpen }" />
          </button>

          <div
            v-if="graphPickerOpen"
            class="mt-2 overflow-hidden rounded-xl border border-[#c4c5d7] bg-white py-2 shadow-xl ring-1 ring-[#1d4ed8]/5"
          >
            <button
              v-for="option in graphOptions"
              :key="option.value"
              type="button"
              class="flex w-full items-center gap-3 px-3 py-2.5 text-left transition hover:bg-[#f3f6ff]"
              :class="{ 'bg-[#eff4ff]': option.value === selectedGraphKey }"
              @click="selectGraphOption(option.value)"
            >
              <span
                class="grid h-8 w-8 shrink-0 place-items-center rounded-lg border text-[12px] font-bold"
                :class="option.value === 'aggregate' ? 'border-[#b7c4ff] bg-[#eff4ff] text-[#1d4ed8]' : 'border-[#ccebdd] bg-[#eefcf5] text-[#059669]'"
              >
                {{ option.badge.slice(0, 1) }}
              </span>
              <span class="min-w-0 flex-1">
                <span class="block truncate text-[14px] font-semibold leading-5 text-[#121c2a]">{{ option.title }}</span>
                <span class="mt-0.5 block truncate text-[12px] leading-4 text-[#747686]">{{ option.subtitle }}</span>
              </span>
              <span class="shrink-0 rounded-full bg-[#eef2ff] px-2 py-0.5 text-[11px] font-semibold text-[#434655]">{{ option.badge }}</span>
              <Check v-if="option.value === selectedGraphKey" class="h-4 w-4 shrink-0 text-[#1d4ed8]" />
            </button>
          </div>
        </div>

        <div class="absolute left-1/2 top-6 z-10 flex w-[min(420px,calc(100%-520px))] -translate-x-1/2 items-center rounded-full border border-[#c4c5d7] bg-white px-4 py-2 shadow-md transition-shadow hover:shadow-lg">
          <Search class="mr-2 h-5 w-5 shrink-0 text-[#434655]" />
          <input v-model="query" class="w-full border-none bg-transparent p-0 text-[14px] leading-[22px] text-[#121c2a] outline-none placeholder:text-[#747686]/60" placeholder="搜索节点" />
        </div>

        <div class="absolute right-6 top-16 z-10 flex items-center gap-3 rounded-full border border-[#c4c5d7] bg-white/95 px-3 py-2 text-[13px] font-semibold leading-5 text-[#434655] shadow-md backdrop-blur">
          <span>能力方向</span>
          <button
            type="button"
            role="switch"
            :aria-checked="showAbility"
            :disabled="loading"
            class="relative h-6 w-11 rounded-full transition disabled:opacity-50"
            :class="showAbility ? 'bg-[#0891b2]' : 'bg-[#c4c5d7]'"
            @click="toggleAbility"
          >
            <span class="absolute top-1 h-4 w-4 rounded-full bg-white shadow transition" :class="showAbility ? 'left-6' : 'left-1'" />
          </button>
        </div>

        <div class="graph-canvas grid-bg relative min-h-[640px] flex-1 cursor-grab overflow-hidden active:cursor-grabbing">
          <div v-if="loading" class="grid h-full min-h-[640px] place-items-center text-[14px] font-semibold text-[#434655]">
            正在加载
          </div>
          <div v-else-if="error" class="grid h-full min-h-[640px] place-items-center px-6 text-center">
            <div class="space-y-4">
              <AlertCircle class="mx-auto h-10 w-10 text-[#dc2626]" />
              <p class="text-[18px] font-bold text-[#121c2a]">请求失败</p>
              <button type="button" class="rounded-lg bg-[#1d4ed8] px-4 py-2 text-[14px] font-semibold text-white transition hover:bg-[#0037b0]" @click="loadGraph">
                重新请求
              </button>
            </div>
          </div>
          <div v-else-if="!hasGraph" class="grid h-full min-h-[640px] place-items-center text-[14px] font-semibold text-[#434655]">
            暂无图谱数据
          </div>
          <div v-else-if="searchKeyword && !directMatchIds.size" class="grid h-full min-h-[640px] place-items-center text-[14px] font-semibold text-[#434655]">
            未找到匹配节点
          </div>
          <VChart
            v-else
            ref="chartRef"
            :key="chartKey"
            class="graph-chart absolute inset-0 h-full w-full"
            :option="chartOption"
            autoresize
            @click="handleChartClick"
            @rendered="expandGraphRoamHitArea"
          />
        </div>

        <div class="absolute bottom-6 left-6 z-10 flex flex-col gap-1 rounded-lg border border-[#c4c5d7] bg-white p-1 shadow-sm">
          <button type="button" title="放大" :disabled="!hasGraph" class="grid h-9 w-9 place-items-center rounded text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0] disabled:opacity-40" @click="zoomIn"><Plus class="h-5 w-5" /></button>
          <button type="button" title="缩小" :disabled="!hasGraph" class="grid h-9 w-9 place-items-center rounded text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0] disabled:opacity-40" @click="zoomOut"><Minus class="h-5 w-5" /></button>
          <button type="button" title="适配全图" :disabled="!hasGraph" class="grid h-9 w-9 place-items-center rounded text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0] disabled:opacity-40" @click="resetView"><Maximize2 class="h-5 w-5" /></button>
        </div>

        <div v-if="hasGraph" class="absolute bottom-6 right-6 z-10 flex flex-wrap gap-4 rounded-full border border-[#c4c5d7] bg-white/90 px-4 py-2 text-[12px] leading-[18px] text-[#434655] shadow-sm backdrop-blur-sm">
          <span v-for="item in categories" :key="item.name" class="flex items-center gap-2">
            <i class="h-3 w-3 rounded-full" :style="{ backgroundColor: categoryColor(item.name) }" />{{ item.label || categoryLabel(item.name) }}
          </span>
        </div>
      </section>

      <aside class="flex w-[30%] min-w-[340px] flex-col overflow-hidden rounded-lg border border-[#c4c5d7] bg-white shadow-sm">
        <div class="flex items-center gap-2 border-b border-[#c4c5d7] bg-[#f9fafb] p-4">
          <Network class="h-5 w-5 text-[#0037b0]" />
          <h2 class="text-[20px] font-semibold leading-7 text-[#121c2a]">节点详情解析</h2>
        </div>

        <div class="flex-1 overflow-y-auto p-6">
          <div v-if="loading" class="grid h-full place-items-center text-[14px] font-semibold text-[#434655]">正在加载</div>
          <div v-else-if="error" class="grid h-full place-items-center text-[16px] font-bold text-[#dc2626]">请求失败</div>
          <div v-else-if="!selectedNode" class="grid h-full place-items-center text-[14px] font-semibold text-[#434655]">暂无图谱数据</div>

          <div v-else class="space-y-6">
            <div class="flex gap-4 border-b border-[#c4c5d7]/50 pb-6">
              <div class="grid h-12 w-12 shrink-0 place-items-center rounded-lg border bg-[#f8f9ff]" :style="{ borderColor: `${categoryColor(selectedNode.category)}33`, color: categoryColor(selectedNode.category) }">
                <Code2 v-if="selectedNode.category === 'SKILL'" class="h-7 w-7" />
                <Network v-else class="h-7 w-7" />
              </div>
              <div class="min-w-0">
                <div class="mb-1 flex flex-wrap items-center gap-2">
                  <h3 class="max-w-full truncate text-[24px] font-bold leading-8 text-[#121c2a]">{{ selectedNodeName }}</h3>
                  <span class="rounded border px-2 py-0.5 text-[10px] font-bold" :style="{ borderColor: `${categoryColor(selectedNode.category)}33`, backgroundColor: `${categoryColor(selectedNode.category)}14`, color: categoryColor(selectedNode.category) }">{{ selectedCategory }}</span>
                </div>
                <p v-if="selectedNodeSubtitle" class="mb-1 text-[12px] leading-[18px] text-[#747686]">{{ selectedNodeSubtitle }}</p>
                <p v-if="selectedDescription" class="text-[12px] leading-[18px] text-[#434655]">{{ selectedDescription }}</p>
              </div>
            </div>

            <div class="space-y-4">
              <h4 class="flex items-center gap-2 text-[14px] font-semibold leading-[22px] text-[#121c2a]"><Zap class="h-[18px] w-[18px] text-[#0037b0]" />证据与来源</h4>
              <div class="grid grid-cols-2 gap-4">
                <div class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3">
                  <div class="mb-1 text-[12px] leading-[18px] text-[#434655]">直接依据</div>
                  <div class="text-[20px] font-bold leading-7 text-[#121c2a]">{{ selectedEvidenceCount }} 条</div>
                  <div class="mt-1 text-[11px] leading-4 text-[#747686]">可定位到简历文本或证据节点</div>
                </div>
                <div class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3">
                  <div class="mb-1 text-[12px] leading-[18px] text-[#434655]">依据状态</div>
                  <div class="text-[18px] font-bold leading-7" :class="selectedEvidenceCount > 0 ? 'text-[#15803d]' : 'text-[#a16207]'">{{ selectedSupportStatus }}</div>
                  <div class="mt-1 text-[11px] leading-4 text-[#747686]">简历与关联节点记录</div>
                </div>
                <div class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3">
                  <div class="mb-1 text-[12px] leading-[18px] text-[#434655]">关联项目</div>
                  <div class="text-[20px] font-bold leading-7 text-[#121c2a]">{{ selectedProjectCount }} 个</div>
                </div>
                <div class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3">
                  <div class="mb-1 text-[12px] leading-[18px] text-[#434655]">简历覆盖</div>
                  <div class="text-[20px] font-bold leading-7 text-[#121c2a]">{{ selectedResumeCount }} 份</div>
                </div>
              </div>

              <div class="grid grid-cols-2 gap-4">
                <div v-for="card in summaryCards" :key="card.label" class="rounded-lg border border-[#c4c5d7]/50 bg-white p-3">
                  <div class="mb-1 text-[12px] leading-[18px] text-[#434655]">{{ card.label }}</div>
                  <div class="text-[18px] font-bold leading-7 text-[#121c2a]">{{ card.value }}</div>
                </div>
              </div>
            </div>

            <div class="space-y-3">
              <h4 class="text-[14px] font-semibold leading-[22px] text-[#121c2a]">强关联节点</h4>
              <div v-if="!relatedNodes.length" class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3 text-[13px] text-[#434655]">暂无关联节点</div>
              <button
                v-for="item in relatedNodes"
                v-else
                :key="item.id"
                type="button"
                class="flex w-full cursor-pointer items-center gap-3 rounded-lg border border-transparent p-2 text-left transition hover:border-[#c4c5d7]/50 hover:bg-[#f8f9ff]"
                @click="selectedNodeId = item.id"
              >
                <i class="h-2 w-2 shrink-0 rounded-full" :style="{ backgroundColor: item.color }" />
                <span class="min-w-0 flex-1 truncate text-[14px] leading-[22px] text-[#121c2a]">{{ item.name }}</span>
                <span class="shrink-0 rounded bg-[#e6eeff] px-2 py-0.5 text-[12px] leading-[18px] text-[#434655]">{{ item.note }}</span>
              </button>
            </div>

            <div class="space-y-3">
              <h4 class="text-[14px] font-semibold leading-[22px] text-[#121c2a]">技能证据总览</h4>
              <div v-if="!competencyRows.length" class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3 text-[13px] text-[#434655]">暂无技能证据</div>
              <button
                v-for="item in competencyRows.slice(0, 18)"
                v-else
                :key="item.id"
                type="button"
                class="w-full rounded-md p-1.5 text-left transition hover:bg-[#f8f9ff]"
                @click="selectedNodeId = item.id"
              >
                <div class="flex justify-between gap-3 text-[12px] leading-[18px] text-[#434655]">
                  <span class="min-w-0 truncate">{{ item.name }}</span>
                  <span class="shrink-0" :class="item.evidenceCount > 0 ? 'text-[#15803d]' : 'text-[#a16207]'">{{ item.evidenceCount > 0 ? `${item.evidenceCount} 条依据` : '待补依据' }}</span>
                </div>
                <div class="mt-1 flex gap-3 text-[11px] leading-4 text-[#747686]">
                  <span>项目 {{ item.projectCount }}</span>
                  <span>简历 {{ item.resumeCount }}</span>
                  <span class="min-w-0 truncate">{{ item.skillType }}</span>
                </div>
              </button>
            </div>
          </div>
        </div>

        <div class="flex items-center justify-between gap-3 border-t border-[#c4c5d7] bg-white p-4 text-[12px] leading-[18px] text-[#585f6c]">
          <span class="min-w-0 truncate">更新时间：{{ formatDateTime(graph?.updatedAt) }}</span>
          <button type="button" class="grid h-8 w-8 shrink-0 place-items-center rounded text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0]" @click="loadGraph">
            <RefreshCw class="h-4 w-4" :class="{ 'animate-spin': loading }" />
          </button>
        </div>
      </aside>
    </div>

    <FooterInfoLinks />
  </div>
</template>

<style scoped>
.graph-canvas .graph-chart,
.graph-canvas :deep(canvas),
.graph-canvas :deep(x-vue-echarts),
.graph-canvas :deep(div) {
  cursor: grab !important;
}

.graph-canvas:active .graph-chart,
.graph-canvas:active :deep(canvas),
.graph-canvas:active :deep(x-vue-echarts),
.graph-canvas:active :deep(div) {
  cursor: grabbing !important;
}
</style>

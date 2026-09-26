<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import VChart from 'vue-echarts'
import { use } from 'echarts/core'
import { GraphChart } from 'echarts/charts'
import { LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import {
  AlertCircle,
  BriefcaseBusiness,
  Code2,
  Maximize2,
  Minus,
  Network,
  Plus,
  RefreshCw,
  Search,
  SlidersHorizontal,
  Sparkles,
  Zap
} from 'lucide-vue-next'
import { jobApi } from '@/services/api/jobApi'
import { enterpriseApi } from '@/services/api/enterpriseApi'
import type { JobItem } from '@/types/job'
import type { ResumeGraph, ResumeGraphCategory, ResumeGraphEdge, ResumeGraphNode } from '@/types/resume'

use([GraphChart, LegendComponent, TooltipComponent, CanvasRenderer])

const route = useRoute()

interface EnterpriseJob extends JobItem {
  skillsText?: string
}

const jobs = ref<EnterpriseJob[]>([])
const selectedGraphKey = ref('company')
const selectedDepth = ref('二级细分')
const listLoading = ref(false)
const listError = ref('')
const graphLoading = ref(false)
const graphError = ref('')
const graph = ref<ResumeGraph | null>(null)
const query = ref('')
const selectedNodeId = ref('')
const zoomLevel = ref(1)
const chartKey = ref(0)
const chartRef = ref<InstanceType<typeof VChart> | null>(null)
const showAbility = ref(true)
let graphLoadToken = 0

const depthOptions = ['一级核心', '二级细分', '全量展开']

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
  COMPANY: '#1d4ed8',
  JOB: '#0f766e',
  SKILL: '#059669',
  ABILITY: '#7c3aed',
  CITY: '#f97316',
  CORE_SKILL: '#dc2626',
  IMPORTANT_SKILL: '#f59e0b',
  BASE_SKILL: '#0f766e',
  BONUS_SKILL: '#7c3aed',
  PERSON: '#1d4ed8',
  PROJECT: '#8b5cf6',
  EDUCATION: '#64748b'
}

const filteredJobs = computed(() => {
  const value = query.value.trim().toLowerCase()
  if (!value) return jobs.value
  return jobs.value.filter((job) => {
    return [
      job.title,
      job.jobName,
      job.department,
      job.city,
      job.status,
      skillNames(job).join(' ')
    ].some((item) => String(item || '').toLowerCase().includes(value))
  })
})

const selectedJob = computed(() => {
  if (!jobs.value.length || selectedGraphKey.value === 'company') return null
  const id = selectedGraphKey.value.replace('job:', '')
  return jobs.value.find((job) => String(jobIdOf(job)) === id) || jobs.value[0]
})
const selectedJobId = computed(() => selectedJob.value ? jobIdOf(selectedJob.value) : '')
const isCompanyGraph = computed(() => selectedGraphKey.value === 'company')

const selectedSkillNames = computed(() => selectedJob.value ? skillNames(selectedJob.value) : [])
const rawGraphNodes = computed(() => graph.value?.nodes || [])
const rawGraphLinks = computed(() => graph.value?.links || [])
const hiddenAbilityNodeIds = computed(() => new Set(
  rawGraphNodes.value
    .filter((node) => node.category === 'ABILITY')
    .map((node) => node.id)
))
const graphNodes = computed(() => showAbility.value
  ? rawGraphNodes.value
  : rawGraphNodes.value.filter((node) => node.category !== 'ABILITY')
)
const graphLinks = computed(() => showAbility.value
  ? rawGraphLinks.value
  : rawGraphLinks.value.filter((link) => {
      const source = String(link.source)
      const target = String(link.target)
      return !hiddenAbilityNodeIds.value.has(source) && !hiddenAbilityNodeIds.value.has(target)
    })
)
const hasGraph = computed(() => Boolean(graphNodes.value.length))

const sortedSkillNodes = computed(() =>
  graphNodes.value
    .filter((node) => isSkillCategory(node.category))
    .sort((a, b) => categoryPriority(a.category) - categoryPriority(b.category) || score(b.value, 0) - score(a.value, 0))
)

const depthNodeIds = computed(() => {
  const ids = new Set<string>()
  const rootId = graph.value?.rootId || graphNodes.value.find((node) => node.category === graph.value?.graphType)?.id || graphNodes.value[0]?.id
  if (rootId) ids.add(rootId)
  if (selectedDepth.value === '全量展开') {
    graphNodes.value.forEach((node) => ids.add(node.id))
    return ids
  }

  if (isCompanyGraph.value) {
    const jobIds = graphNodes.value.filter((node) => node.category === 'JOB').map((node) => node.id)
    jobIds.forEach((id) => ids.add(id))
    if (selectedDepth.value === '二级细分') {
      graphLinks.value
        .filter((link) => jobIds.includes(String(link.source)) || jobIds.includes(String(link.target)))
        .forEach((link) => {
          const sourceNode = graphNodes.value.find((node) => node.id === String(link.source))
          const targetNode = graphNodes.value.find((node) => node.id === String(link.target))
          if (sourceNode?.category === 'SKILL') ids.add(sourceNode.id)
          if (targetNode?.category === 'SKILL') ids.add(targetNode.id)
        })
    }
    return ids
  }

  graphLinks.value
    .filter((link) => String(link.source) === rootId || String(link.target) === rootId)
    .filter((link) => {
      const otherId = String(link.source) === rootId ? String(link.target) : String(link.source)
      const otherNode = graphNodes.value.find((node) => node.id === otherId)
      return otherNode?.category === 'COMPANY'
    })
    .forEach((link) => {
      ids.add(String(link.source))
      ids.add(String(link.target))
    })

  const limit = selectedDepth.value === '一级核心' ? 6 : 14
  sortedSkillNodes.value.slice(0, limit).forEach((node) => ids.add(node.id))
  return ids
})

const depthNodes = computed(() => graphNodes.value.filter((node) => depthNodeIds.value.has(node.id)))
const depthLinks = computed(() =>
  graphLinks.value.filter((link) => depthNodeIds.value.has(String(link.source)) && depthNodeIds.value.has(String(link.target)))
)

const companyLayoutPositions = computed(() => {
  const positions = new Map<string, { x: number; y: number }>()
  if (!isCompanyGraph.value) return positions

  const nodes = depthNodes.value
  const links = depthLinks.value
  const center = { x: 520, y: 340 }
  const companyNodes = nodes.filter((node) => node.category === 'COMPANY')
  const jobNodes = nodes.filter((node) => node.category === 'JOB')
  const skillNodes = nodes.filter((node) => node.category === 'SKILL')
  const abilityNodes = nodes.filter((node) => node.category === 'ABILITY')
  const cityNodes = nodes.filter((node) => node.category === 'CITY')
  const otherNodes = nodes.filter((node) => !['COMPANY', 'JOB', 'SKILL', 'ABILITY', 'CITY'].includes(node.category || ''))

  companyNodes.forEach((node) => positions.set(node.id, { ...center }))

  const jobIds = jobNodes.map((node) => node.id)
  if (jobNodes.length <= 2) {
    const jobSlots = jobNodes.length === 1
      ? [{ x: center.x, y: center.y + 132 }]
      : [{ x: center.x - 130, y: center.y + 104 }, { x: center.x + 130, y: center.y + 104 }]
    jobNodes.forEach((node, index) => positions.set(node.id, { ...jobSlots[index] }))
  } else {
    placeArc(jobNodes, positions, center.x, center.y, 145, 205, 335)
  }

  const sharedSkills: ResumeGraphNode[] = []
  const groupedSkills: ResumeGraphNode[][] = jobNodes.map(() => [])
  const orphanSkills: ResumeGraphNode[] = []
  skillNodes.forEach((node) => {
    const relatedJobIndexes = jobIds
      .map((jobId, index) => ({ index, linked: isLinked(node.id, jobId, links) }))
      .filter((item) => item.linked)
      .map((item) => item.index)
    if (relatedJobIndexes.length > 1) {
      sharedSkills.push(node)
    } else if (relatedJobIndexes.length === 1) {
      groupedSkills[relatedJobIndexes[0]].push(node)
    } else {
      orphanSkills.push(node)
    }
  })

  if (jobNodes.length <= 2) {
    placeArc(groupedSkills[0] || [], positions, center.x, center.y, 285, 145, 248)
    placeArc(groupedSkills[1] || [], positions, center.x, center.y, 285, -58, 38)
    placeArc(sharedSkills, positions, center.x, center.y, 250, -142, -66)
    placeArc(orphanSkills, positions, center.x, center.y, 252, 248, 312)
  } else {
    placeArc(skillNodes, positions, center.x, center.y, 285, 0, 360)
  }

  placeArc(abilityNodes, positions, center.x, center.y, 318, -34, 34)
  placeArc(cityNodes, positions, center.x, center.y, 322, 58, 122)
  placeArc(otherNodes, positions, center.x, center.y, 330, 122, 170)
  return positions
})

const categories = computed<ResumeGraphCategory[]>(() => {
  const explicit = graph.value?.categories?.length ? graph.value.categories : []
  const visibleCategoryNames = new Set(depthNodes.value.map((node) => node.category || 'SKILL'))
  const seen = new Set<string>()
  const merged: ResumeGraphCategory[] = []
  explicit.forEach((item) => {
    if (visibleCategoryNames.has(item.name) && !seen.has(item.name)) {
      seen.add(item.name)
      merged.push({ name: item.name, label: item.label || categoryLabel(item.name) })
    }
  })
  depthNodes.value.forEach((node) => {
    const category = node.category || 'SKILL'
    if (!seen.has(category)) {
      seen.add(category)
      merged.push({ name: category, label: categoryLabel(category) })
    }
  })
  return merged.length ? merged : [{ name: 'SKILL', label: '技能' }]
})

const directMatchIds = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  if (!keyword) return new Set<string>()
  return new Set(
    depthNodes.value
      .filter((node) => searchableText(node).includes(keyword))
      .map((node) => node.id)
  )
})

const visibleMatchIds = computed(() => {
  if (!query.value.trim()) return new Set(depthNodes.value.map((node) => node.id))
  const ids = new Set(directMatchIds.value)
  depthLinks.value.forEach((link) => {
    const source = String(link.source)
    const target = String(link.target)
    if (directMatchIds.value.has(source)) ids.add(target)
    if (directMatchIds.value.has(target)) ids.add(source)
  })
  return ids
})

const chartNodes = computed(() =>
  depthNodes.value.map((node) => {
    const matched = !query.value.trim() || visibleMatchIds.value.has(node.id)
    const direct = directMatchIds.value.has(node.id)
    const selected = selectedNodeId.value === node.id
    return {
      id: node.id,
      name: node.name,
      value: score(node.value, node.category === 'JOB' ? 100 : 60),
      category: categoryIndex(node.category),
      symbolSize: selected ? (node.symbolSize || 40) + 8 : node.symbolSize || defaultNodeSize(node.category),
      ...(companyLayoutPositions.value.get(node.id) || {}),
      draggable: node.draggable ?? true,
      properties: node.properties || {},
      itemStyle: {
        color: categoryColor(node.category),
        opacity: matched ? 1 : 0.16,
        borderColor: selected ? '#111827' : direct ? '#fbbf24' : '#ffffff',
        borderWidth: selected || direct ? 4 : 2,
        shadowBlur: selected || node.category === 'COMPANY' || node.category === 'JOB' ? 12 : 6,
        shadowColor: `${categoryColor(node.category)}40`
      },
      label: {
        show: true,
        color: matched ? '#121c2a' : '#94a3b8',
        fontSize: 12,
        fontWeight: selected || direct ? 700 : 500
      }
    }
  })
)

const chartLinks = computed(() => {
  const nodeMap = new Map(depthNodes.value.map((node) => [node.id, node]))
  return depthLinks.value.map((link) => {
    const displayed = displayEdge(link, nodeMap)
    const source = displayed.source
    const target = displayed.target
    const matched = !query.value.trim() || (visibleMatchIds.value.has(source) && visibleMatchIds.value.has(target))
    const selected = selectedNodeId.value && (source === selectedNodeId.value || target === selectedNodeId.value)
    const relation = displayed.name
    return {
      source,
      target,
      name: relation,
      relationType: displayed.type,
      value: score(link.value, 40),
      lineStyle: {
        width: selected ? 3 : Math.max(1.2, score(link.value, 40) / 34),
        opacity: selected ? 0.9 : matched ? 0.66 : 0.12,
        color: selected ? '#f59e0b' : '#94a3b8',
        curveness: relationCurveness(displayed.type)
      }
    }
  })
})

const chartOption = computed(() => ({
  backgroundColor: 'transparent',
  tooltip: {
    trigger: 'item',
    formatter: (params: { dataType?: string; data?: Record<string, unknown>; name?: string; value?: number }) => {
      if (params.dataType === 'edge') return `${params.name || '关联'}：${params.value || 0}`
      const data = params.data || {}
      const properties = asRecord(data.properties)
      const importance = textValue(properties.importance)
      const evidence = textValue(properties.evidence)
      const scoreText = `要求强度：${score(data.value, 0)}`
      return [params.name || '', importance, scoreText, evidence].filter(Boolean).join('<br/>')
    }
  },
  legend: {
    top: 18,
    right: 20,
    itemWidth: 10,
    itemHeight: 10,
    textStyle: { color: '#434655', fontSize: 12 },
    data: categories.value.map((item) => item.label || categoryLabel(item.name))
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
        repulsion: forceRepulsion(),
        gravity: isCompanyGraph.value ? 0.035 : 0.065,
        edgeLength: forceEdgeLength(),
        friction: isCompanyGraph.value ? 0.25 : 0.35,
        layoutAnimation: true
      },
      label: {
        show: true,
        position: 'right',
        distance: 6,
        formatter: '{b}',
        fontSize: 12,
        overflow: 'truncate',
        width: 128
      },
      edgeSymbol: ['none', 'arrow'],
      edgeSymbolSize: isCompanyGraph.value ? 7 : 9,
      emphasis: {
        focus: 'adjacency',
        lineStyle: { width: 4, opacity: 0.95 }
      }
    }
  ]
}))

const selectedNode = computed(() => {
  if (!graphNodes.value.length) return null
  return graphNodes.value.find((node) => node.id === selectedNodeId.value)
    || graphNodes.value.find((node) => node.id === graph.value?.rootId)
    || graphNodes.value[0]
})

const selectedProperties = computed(() => asRecord(selectedNode.value?.properties))
const selectedScore = computed(() => score(selectedNode.value?.value, selectedNode.value?.category === 'JOB' ? 100 : 60))
const selectedDescription = computed(() =>
  textValue(selectedProperties.value.evidence)
  || textValue(selectedProperties.value.description)
  || textValue(selectedProperties.value.summary)
  || textValue(selectedProperties.value.note)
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
      name: node.name,
      note: `${link.name || '要求'} ${score(link.value, 0)}`,
      color: categoryColor(node.category)
    })
  })
  return rows.slice(0, 8)
})

const competencyRows = computed(() => {
  const fromApi = graph.value?.competencies || []
  const rows = fromApi.length
    ? fromApi.map((item) => ({
        id: item.id || item.name || '',
        name: item.name || '未命名能力',
        score: score(item.score, 60),
        skillType: item.skillType || '能力'
      }))
    : graphNodes.value
        .filter((node) => isSkillCategory(node.category))
        .map((node) => ({
          id: node.id,
          name: node.name,
          score: score(node.value, 60),
          skillType: textValue(asRecord(node.properties).importance) || categoryLabel(node.category)
        }))
  return rows.sort((a, b) => b.score - a.score)
})

const summaryCards = computed(() => {
  const summary = asRecord(graph.value?.summary)
  if (isCompanyGraph.value) {
    return [
      { label: '岗位数量', value: String(summary.jobCount ?? jobs.value.length) },
      { label: '技能总数', value: String(summary.skillCount ?? competencyRows.value.length) },
      { label: '城市覆盖', value: String(summary.cityCount ?? 0) },
      { label: '能力方向', value: String(summary.abilityCount ?? 0) }
    ]
  }
  return [
    { label: '节点数', value: String(summary.nodeCount ?? graphNodes.value.length) },
    { label: '关系数', value: String(summary.linkCount ?? graphLinks.value.length) },
    { label: '必需技能', value: String(summary.requiredSkillCount ?? graphLinks.value.filter((link) => link.type === 'REQUIRES_SKILL').length) },
    { label: '加分技能', value: String(summary.bonusSkillCount ?? graphLinks.value.filter((link) => link.type === 'PREFERS_SKILL').length) }
  ]
})

const jobMetaRows = computed(() => {
  if (isCompanyGraph.value) {
    const summary = asRecord(graph.value?.summary)
    return [
      { label: '企业名称', value: textValue(summary.companyName) || '当前企业' },
      { label: '岗位数量', value: String(summary.jobCount ?? jobs.value.length) },
      { label: '核心技能', value: normalizeSummaryList(summary.coreSkills).slice(0, 3).join('、') || '-' },
      { label: '核心方向', value: normalizeSummaryList(summary.coreAbilities).slice(0, 3).join('、') || '-' }
    ]
  }
  return [
    { label: '职位状态', value: statusText(selectedJob.value?.status) },
    { label: '工作地点', value: selectedJob.value?.city || '-' },
    { label: '所属部门', value: selectedJob.value?.department || '-' },
    { label: '薪资范围', value: selectedJob.value ? formatSalary(selectedJob.value) : '-' }
  ]
})

const detailTitle = computed(() => {
  const summary = asRecord(graph.value?.summary)
  return isCompanyGraph.value ? textValue(summary.companyName) || '企业综合岗位图谱' : selectedJob.value?.title || '未命名职位'
})
const detailSubtitle = computed(() => {
  const summary = asRecord(graph.value?.summary)
  if (isCompanyGraph.value) return `整合 ${summary.jobCount ?? jobs.value.length} 个启用岗位的能力需求`
  if (!selectedJob.value) return ''
  return `${selectedJob.value.documentId ? 'JD 解析生成' : '企业职位'} · ${formatDate(selectedJob.value.createdAt)}`
})
const detailDescription = computed(() => {
  if (isCompanyGraph.value) {
    const summary = asRecord(graph.value?.summary)
    const skills = normalizeSummaryList(summary.coreSkills).slice(0, 6)
    const abilities = normalizeSummaryList(summary.coreAbilities).slice(0, 4)
    return skills.length || abilities.length
      ? `核心技能：${skills.join('、') || '-'}；核心方向：${abilities.join('、') || '-'}`
      : '暂无综合岗位画像摘要'
  }
  return ''
})

onMounted(() => {
  const queryJobId = typeof route.query.jobId === 'string' ? route.query.jobId : undefined
  void loadJobs(queryJobId)
})

watch(selectedGraphKey, (key) => {
  if (!key) {
    graph.value = null
    selectedNodeId.value = ''
    return
  }
  void loadGraph(key)
})

watch(selectedDepth, () => {
  chartKey.value += 1
  void nextTick(expandGraphRoamHitArea)
})

watch(showAbility, () => {
  if (selectedNode.value?.category === 'ABILITY' && !showAbility.value) {
    selectedNodeId.value = graph.value?.rootId || graphNodes.value[0]?.id || ''
  }
  chartKey.value += 1
  void nextTick(expandGraphRoamHitArea)
})

async function loadJobs(targetId?: number | string) {
  listLoading.value = true
  listError.value = ''
  try {
    const page = await jobApi.enterpriseJobs({ pageNum: 1, pageSize: 100 })
    jobs.value = page.records.map(toEnterpriseJob)
    const preferred = targetId ? `job:${targetId}` : selectedGraphKey.value
    const previousGraphKey = selectedGraphKey.value
    let nextGraphKey = ''
    if (preferred && preferred !== 'company' && jobs.value.some((job) => `job:${jobIdOf(job)}` === preferred)) {
      nextGraphKey = preferred
    } else if (jobs.value.length > 1) {
      nextGraphKey = 'company'
    } else {
      nextGraphKey = jobs.value[0] ? `job:${jobIdOf(jobs.value[0])}` : ''
    }
    selectedGraphKey.value = nextGraphKey
    if (!jobs.value.length) {
      graph.value = null
      selectedNodeId.value = ''
    } else if (nextGraphKey && nextGraphKey === previousGraphKey) {
      await loadGraph(nextGraphKey)
    }
  } catch {
    jobs.value = []
    selectedGraphKey.value = ''
    graph.value = null
    listError.value = '请求失败'
    graphError.value = '请求失败'
  } finally {
    listLoading.value = false
  }
}

async function loadGraph(key: number | string = selectedGraphKey.value) {
  if (!key) return
  const token = ++graphLoadToken
  graphLoading.value = true
  graphError.value = ''
  try {
    const data = String(key) === 'company'
      ? await enterpriseApi.companyGraph()
      : await jobApi.getJobGraph(String(key).replace('job:', ''))
    if (token !== graphLoadToken) return
    graph.value = {
      ...data,
      nodes: data.nodes || [],
      links: data.links || []
    }
    selectedNodeId.value = data.rootId || data.nodes?.find((node) => node.category === data.graphType)?.id || data.nodes?.[0]?.id || ''
    void nextTick(expandGraphRoamHitArea)
  } catch {
    if (token !== graphLoadToken) return
    graph.value = null
    selectedNodeId.value = ''
    graphError.value = '请求失败'
  } finally {
    if (token === graphLoadToken) graphLoading.value = false
  }
}

function handleChartClick(params: unknown) {
  const event = asRecord(params)
  const data = asRecord(event.data)
  if (event.dataType === 'node' && data.id) selectedNodeId.value = String(data.id)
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

function toggleAbility() {
  if (graphLoading.value) return
  showAbility.value = !showAbility.value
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
  void nextTick(expandGraphRoamHitArea)
}

function displayEdge(link: ResumeGraphEdge, nodeMap: Map<string, ResumeGraphNode>) {
  const rawSource = String(link.source)
  const rawTarget = String(link.target)
  const sourceNode = nodeMap.get(rawSource)
  const targetNode = nodeMap.get(rawTarget)
  const type = relationType(link, targetNode, sourceNode)
  if (isCompanyGraph.value) {
    const shouldReverse =
      (type === 'PUBLISHES' && sourceNode?.category === 'COMPANY' && targetNode?.category === 'JOB')
      || (sourceNode?.category !== 'JOB' && targetNode?.category === 'JOB')
    if (shouldReverse) {
      const reversedType = type === 'PUBLISHES' ? 'COMPANY_OF' : type
      return { source: rawTarget, target: rawSource, type: reversedType, name: relationLabel({ ...link, type: reversedType }, sourceNode, targetNode) }
    }
  }
  if (!isCompanyGraph.value && type === 'PUBLISHES' && sourceNode?.category === 'COMPANY' && targetNode?.category === 'JOB') {
    return { source: rawTarget, target: rawSource, type: 'COMPANY_OF', name: '所属公司' }
  }
  return {
    source: rawSource,
    target: rawTarget,
    type,
    name: relationLabel(link, targetNode, sourceNode)
  }
}

function relationType(link: ResumeGraphEdge | Record<string, unknown>, targetNode?: ResumeGraphNode, sourceNode?: ResumeGraphNode) {
  const raw = textValue(link.type) || textValue(link.relation)
  if (raw.includes('_')) return raw
  const label = textValue(link.label) || textValue(link.name)
  const labelTypes: Record<string, string> = {
    发布岗位: 'PUBLISHES',
    所属公司: 'COMPANY_OF',
    必需技能: 'REQUIRES_SKILL',
    核心要求: 'REQUIRES_SKILL',
    重要要求: 'REQUIRES_SKILL',
    基础要求: 'REQUIRES_SKILL',
    加分技能: 'PREFERS_SKILL',
    加分要求: 'PREFERS_SKILL',
    工作城市: 'LOCATED_IN',
    属于方向: 'BELONGS_TO',
    能力方向: 'BELONGS_TO'
  }
  if (labelTypes[label]) return labelTypes[label]
  if (targetNode?.category === 'CITY') return 'LOCATED_IN'
  if (targetNode?.category === 'ABILITY') return 'BELONGS_TO'
  if (targetNode?.category === 'COMPANY' || sourceNode?.category === 'COMPANY') return 'PUBLISHES'
  if (targetNode?.category === 'BONUS_SKILL') return 'PREFERS_SKILL'
  if (isSkillCategory(targetNode?.category)) return 'REQUIRES_SKILL'
  return raw || 'RELATED'
}

function relationLabel(link: ResumeGraphEdge | Record<string, unknown>, targetNode?: ResumeGraphNode, sourceNode?: ResumeGraphNode) {
  const type = relationType(link, targetNode, sourceNode)
  const labels: Record<string, string> = {
    PUBLISHES: '发布岗位',
    COMPANY_OF: '所属公司',
    REQUIRES_SKILL: '必需技能',
    PREFERS_SKILL: '加分技能',
    LOCATED_IN: '工作城市',
    BELONGS_TO: '能力方向',
    MATCHES: '岗位匹配',
    HAS_RESUME: '拥有简历',
    HAS_SKILL: '掌握技能',
    HAS_PROJECT: '项目经历',
    USED_SKILL: '使用技术'
  }
  const explicit = textValue(link.label) || textValue(link.name)
  if (labels[type]) return labels[type]
  if (explicit && explicit !== '要求' && explicit !== '关联') return explicit
  return explicit || '关联'
}

function relationColor(type?: string, label?: string) {
  const key = type || label || ''
  if (key === 'REQUIRES_SKILL' || label === '必需技能') return '#64748b'
  if (key === 'PREFERS_SKILL' || label === '加分技能') return '#8b5cf6'
  if (key === 'LOCATED_IN' || label === '工作城市') return '#f97316'
  if (key === 'BELONGS_TO' || label === '能力方向') return '#0891b2'
  if (key === 'PUBLISHES' || key === 'COMPANY_OF' || label === '所属公司') return '#0f766e'
  return '#94a3b8'
}

function relationCurveness(type?: string) {
  if (type === 'BELONGS_TO') return isCompanyGraph.value ? 0.08 : 0.06
  if (type === 'LOCATED_IN' || type === 'COMPANY_OF') return 0.03
  return isCompanyGraph.value ? 0.05 : 0.02
}

function isLinked(firstId: string, secondId: string, links: Array<{ source: string | number; target: string | number }>) {
  return links.some((link) => {
    const source = String(link.source)
    const target = String(link.target)
    return (source === firstId && target === secondId) || (source === secondId && target === firstId)
  })
}

function placeArc(
  nodes: ResumeGraphNode[],
  positions: Map<string, { x: number; y: number }>,
  centerX: number,
  centerY: number,
  radius: number,
  startDeg: number,
  endDeg: number
) {
  if (!nodes.length) return
  const step = nodes.length === 1 ? 0 : (endDeg - startDeg) / (nodes.length - 1)
  const singleDeg = (startDeg + endDeg) / 2
  nodes.forEach((node, index) => {
    const deg = nodes.length === 1 ? singleDeg : startDeg + step * index
    const rad = deg * Math.PI / 180
    positions.set(node.id, {
      x: Math.round(centerX + Math.cos(rad) * radius),
      y: Math.round(centerY + Math.sin(rad) * radius)
    })
  })
}

function forceRepulsion() {
  if (isCompanyGraph.value) {
    if (selectedDepth.value === '全量展开') return 760
    if (selectedDepth.value === '二级细分') return 620
    return 500
  }
  if (selectedDepth.value === '全量展开') return 680
  if (selectedDepth.value === '二级细分') return 540
  return 440
}

function forceEdgeLength(): [number, number] {
  if (isCompanyGraph.value) {
    if (selectedDepth.value === '全量展开') return [145, 260]
    if (selectedDepth.value === '二级细分') return [125, 230]
    return [110, 200]
  }
  if (selectedDepth.value === '全量展开') return [125, 230]
  if (selectedDepth.value === '二级细分') return [110, 210]
  return [95, 185]
}

function defaultNodeSize(category?: string) {
  if (category === 'COMPANY') return 64
  if (category === 'JOB') return 54
  if (category === 'ABILITY') return 46
  if (category === 'CITY') return 42
  return 40
}

function toEnterpriseJob(job: JobItem): EnterpriseJob {
  return {
    ...job,
    title: job.title || job.jobName || '未命名职位',
    jobName: job.jobName || job.title || '未命名职位',
    skillsText: skillNames(job).join('、')
  }
}

function jobIdOf(job: JobItem) {
  return job.jobId || job.id
}

function skillNames(job?: JobItem | null) {
  if (!job || !Array.isArray(job.skills)) return []
  return job.skills
    .map((skill) => {
      if (typeof skill === 'string') return skill
      return skill.skillName || skill.name || skill.title || ''
    })
    .map((item) => String(item).trim())
    .filter(Boolean)
}

function searchableText(node: ResumeGraphNode) {
  const properties = asRecord(node.properties)
  return [
    node.name,
    categoryLabel(node.category),
    textValue(properties.skillType),
    textValue(properties.importance),
    textValue(properties.evidence),
    textValue(properties.description)
  ].join(' ').toLowerCase()
}

function categoryIndex(category?: string) {
  const index = categories.value.findIndex((item) => item.name === category)
  return index >= 0 ? index : 0
}

function categoryLabel(category?: string) {
  const labels: Record<string, string> = {
    COMPANY: '企业',
    JOB: '岗位',
    CORE_SKILL: '核心要求',
    IMPORTANT_SKILL: '重要要求',
    BASE_SKILL: '基础要求',
    BONUS_SKILL: '加分要求',
    SKILL: '技能',
    ABILITY: '能力方向',
    CITY: '城市',
    PERSON: '人才',
    PROJECT: '项目',
    EDUCATION: '学历'
  }
  return labels[category || ''] || category || '能力'
}

function categoryColor(category?: string) {
  return categoryColors[category || ''] || '#0f766e'
}

function categoryPriority(category?: string) {
  const priorities: Record<string, number> = {
    CORE_SKILL: 1,
    IMPORTANT_SKILL: 2,
    BASE_SKILL: 3,
    BONUS_SKILL: 4,
    SKILL: 5
  }
  return priorities[category || ''] || 9
}

function isSkillCategory(category?: string) {
  return ['SKILL', 'CORE_SKILL', 'IMPORTANT_SKILL', 'BASE_SKILL', 'BONUS_SKILL'].includes(category || '')
}

function score(value: unknown, fallback: number) {
  const numberValue = Number(value)
  if (!Number.isFinite(numberValue)) return fallback
  return Math.max(0, Math.min(100, Math.round(numberValue)))
}

function averageScore() {
  if (!competencyRows.value.length) return 0
  return Math.round(competencyRows.value.reduce((sum, item) => sum + item.score, 0) / competencyRows.value.length)
}

function normalizeSummaryList(value: unknown) {
  if (!value) return []
  const source = Array.isArray(value) ? value : String(value).split(/[,，、]/)
  return source.map((item) => String(item).trim()).filter(Boolean)
}

function statusText(status?: string) {
  const value = String(status || '').toUpperCase()
  if (value === 'OPEN') return '招聘中'
  if (value === 'CLOSED') return '已关闭'
  if (value === 'DRAFT') return '草稿'
  return status || '-'
}

function statusClass(status?: string) {
  const value = String(status || '').toUpperCase()
  if (value === 'OPEN') return 'bg-[#dcfce7] text-[#15803d] border-[#b8e6ca]'
  if (value === 'CLOSED') return 'bg-[#f1f5f9] text-[#64748b] border-[#cbd5e1]'
  return 'bg-[#eff4ff] text-[#0037b0] border-[#d9e3f6]'
}

function formatSalary(job: JobItem) {
  if (job.salary) return job.salary
  const min = Number(job.salaryMin || 0)
  const max = Number(job.salaryMax || 0)
  if (min && max) return `${min}-${max}`
  if (min) return `${min} 起`
  if (max) return `${max} 以内`
  return '-'
}

function formatDate(value?: string) {
  return value ? value.replace('T', ' ').slice(0, 16) : '-'
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {}
}

function textValue(value: unknown) {
  return value == null ? '' : String(value)
}
</script>

<template>
  <div class="h-[calc(100vh-64px-48px)] overflow-hidden bg-[#f8f9ff] text-[#121c2a]">
    <main class="grid h-full grid-cols-[380px_minmax(0,1fr)_336px] gap-4">
      <aside class="flex min-h-0 flex-col overflow-hidden rounded-lg border border-[#c4c5d7] bg-white shadow-sm">
        <div class="border-b border-[#c4c5d7] bg-[#eff4ff] p-4">
          <div class="mb-4 flex items-center justify-between gap-3">
            <div class="min-w-0">
              <h2 class="truncate text-[20px] font-semibold leading-7">职位能力图谱</h2>
              <p class="mt-0.5 text-[12px] leading-[18px] text-[#434655]">{{ listLoading ? '加载中' : listError ? '请求失败' : `${jobs.length} 个职位` }}</p>
            </div>
            <button type="button" title="刷新" class="grid h-9 w-9 shrink-0 place-items-center rounded-md border border-[#c4c5d7] bg-white text-[#434655] transition hover:bg-[#f8f9ff] hover:text-[#0037b0]" @click="loadJobs(selectedJobId || undefined)">
              <RefreshCw class="h-4 w-4" :class="{ 'animate-spin': listLoading }" />
            </button>
          </div>
          <label class="relative block">
            <Search class="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[#747686]" />
            <input v-model="query" class="w-full rounded-lg border border-[#c4c5d7] bg-white py-2 pl-10 pr-3 text-[14px] outline-none transition focus:border-[#0037b0] focus:ring-1 focus:ring-[#0037b0]" placeholder="搜索职位或节点" />
          </label>
          <div class="mt-4">
            <p class="mb-2 flex items-center gap-2 text-[12px] font-semibold text-[#434655]"><SlidersHorizontal class="h-4 w-4 text-[#0037b0]" />图谱深度</p>
            <div class="flex rounded-lg border border-[#c4c5d7]/70 bg-white p-1">
              <button v-for="depth in depthOptions" :key="depth" type="button" class="flex-1 rounded-md py-1.5 text-[12px] transition" :class="selectedDepth === depth ? 'bg-[#0037b0] font-semibold text-white shadow-sm' : 'text-[#434655] hover:bg-[#eff4ff]'" @click="selectedDepth = depth">{{ depth }}</button>
            </div>
          </div>
        </div>

        <div class="custom-scrollbar min-h-0 flex-1 space-y-3 overflow-y-auto p-3">
          <div v-if="listLoading" class="flex h-40 items-center justify-center gap-2 text-[14px] font-semibold text-[#0037b0]">
            <RefreshCw class="h-5 w-5 animate-spin" />加载中
          </div>
          <div v-else-if="listError" class="rounded-lg border border-[#ffdad6] bg-[#fff8f7] px-4 py-8 text-center text-[14px] font-bold text-[#ba1a1a]">请求失败</div>
          <div v-else-if="!jobs.length" class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] px-4 py-8 text-center text-[14px] font-medium text-[#434655]">暂无职位</div>
          <div v-else-if="!filteredJobs.length" class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] px-4 py-8 text-center text-[14px] font-medium text-[#434655]">暂无匹配职位</div>
          <template v-else>
            <button
              type="button"
              class="mb-1 w-full rounded-xl border p-5 text-left transition"
              :class="selectedGraphKey === 'company' ? 'border-2 border-[#0037b0] bg-white shadow-sm' : 'border-[#c4c5d7] bg-white hover:border-[#b7c4ff] hover:bg-[#eff4ff]'"
              @click="selectedGraphKey = 'company'"
            >
              <div class="mb-2 flex items-start justify-between gap-3">
                <h3 class="min-w-0 flex-1 text-[17px] font-semibold leading-6">企业综合岗位图谱</h3>
                <span class="shrink-0 rounded border border-[#d9e3f6] bg-[#eff4ff] px-2 py-0.5 text-[11px] font-semibold text-[#0037b0]">综合</span>
              </div>
              <p class="text-[13px] leading-[20px] text-[#585f6c]">整合 {{ jobs.length }} 个启用岗位的能力需求</p>
            </button>
            <button
              v-for="job in filteredJobs"
              :key="jobIdOf(job)"
              type="button"
              class="w-full rounded-xl border p-5 text-left transition"
              :class="selectedGraphKey === `job:${jobIdOf(job)}` ? 'border-2 border-[#0037b0] bg-white shadow-sm' : 'border-[#c4c5d7] bg-white hover:border-[#b7c4ff] hover:bg-[#eff4ff]'"
              @click="selectedGraphKey = `job:${jobIdOf(job)}`"
            >
              <div class="mb-2 flex items-start justify-between gap-3">
                <h3 class="min-w-0 flex-1 text-[17px] font-semibold leading-6">{{ job.title }}</h3>
                <span class="shrink-0 rounded border px-2 py-0.5 text-[11px] font-semibold" :class="statusClass(job.status)">{{ statusText(job.status) }}</span>
              </div>
              <p class="text-[13px] leading-[20px] text-[#585f6c]">{{ job.city || '未填写城市' }} · {{ job.department || '未填写部门' }}</p>
              <p class="mt-1 text-[12px] leading-[18px] text-[#747686]">{{ formatSalary(job) }} · {{ formatDate(job.createdAt) }}</p>
              <div class="mt-3 flex flex-wrap gap-2">
                <span v-for="tag in skillNames(job).slice(0, 4)" :key="tag" class="rounded bg-[#d9e3f6] px-2 py-1 text-[12px] leading-[18px] text-[#434655]">{{ tag }}</span>
              </div>
            </button>
          </template>
        </div>
      </aside>

      <section class="relative min-h-[640px] overflow-hidden rounded-lg border border-[#c4c5d7] bg-white shadow-sm">
        <div class="absolute left-1/2 top-5 z-20 flex w-[min(340px,calc(100%-48px))] -translate-x-1/2 items-center rounded-full border border-[#c4c5d7] bg-white px-4 py-2 shadow-md">
          <Search class="mr-2 h-5 w-5 shrink-0 text-[#434655]" />
          <input v-model="query" class="w-full border-none bg-transparent p-0 text-[14px] leading-[22px] text-[#121c2a] outline-none placeholder:text-[#747686]/60" placeholder="搜索职位或能力节点" />
        </div>

        <div class="absolute right-6 top-16 z-20 flex items-center gap-3 rounded-full border border-[#c4c5d7] bg-white/95 px-3 py-2 text-[13px] font-semibold leading-5 text-[#434655] shadow-md backdrop-blur">
          <span>能力方向</span>
          <button
            type="button"
            role="switch"
            :aria-checked="showAbility"
            :disabled="graphLoading"
            class="relative h-6 w-11 rounded-full transition disabled:opacity-50"
            :class="showAbility ? 'bg-[#0891b2]' : 'bg-[#c4c5d7]'"
            @click="toggleAbility"
          >
            <span class="absolute top-1 h-4 w-4 rounded-full bg-white shadow transition" :class="showAbility ? 'left-6' : 'left-1'" />
          </button>
        </div>

        <div class="graph-canvas grid-bg relative h-full min-h-[640px] cursor-grab overflow-hidden active:cursor-grabbing">
          <div v-if="graphLoading" class="grid h-full min-h-[640px] place-items-center text-[14px] font-semibold text-[#0037b0]">
            <span class="inline-flex items-center gap-2"><RefreshCw class="h-5 w-5 animate-spin" />加载中</span>
          </div>
          <div v-else-if="graphError" class="grid h-full min-h-[640px] place-items-center px-6 text-center">
            <div class="space-y-4">
              <AlertCircle class="mx-auto h-10 w-10 text-[#dc2626]" />
              <p class="text-[18px] font-bold text-[#121c2a]">请求失败</p>
              <button type="button" class="rounded-lg bg-[#1d4ed8] px-4 py-2 text-[14px] font-semibold text-white transition hover:bg-[#0037b0]" @click="loadGraph()">
                重新请求
              </button>
            </div>
          </div>
          <div v-else-if="!jobs.length" class="grid h-full min-h-[640px] place-items-center text-[14px] font-semibold text-[#434655]">请先上传或发布岗位，系统将自动生成岗位能力图谱。</div>
          <div v-else-if="!hasGraph" class="grid h-full min-h-[640px] place-items-center text-[14px] font-semibold text-[#434655]">暂无图谱数据</div>
          <VChart
            v-else
            ref="chartRef"
            :key="chartKey"
            class="graph-chart absolute inset-0 h-full min-h-[640px] w-full"
            :option="chartOption"
            autoresize
            @click="handleChartClick"
            @rendered="expandGraphRoamHitArea"
          />
        </div>

        <div class="absolute bottom-6 left-6 z-20 flex flex-col gap-1 rounded-lg border border-[#c4c5d7] bg-white p-1 shadow-sm">
          <button type="button" title="放大" :disabled="!hasGraph" class="grid h-9 w-9 place-items-center rounded text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0] disabled:opacity-40" @click="zoomIn"><Plus class="h-5 w-5" /></button>
          <button type="button" title="缩小" :disabled="!hasGraph" class="grid h-9 w-9 place-items-center rounded text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0] disabled:opacity-40" @click="zoomOut"><Minus class="h-5 w-5" /></button>
          <button type="button" title="适配全图" :disabled="!hasGraph" class="grid h-9 w-9 place-items-center rounded text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0] disabled:opacity-40" @click="resetView"><Maximize2 class="h-5 w-5" /></button>
        </div>

        <div v-if="hasGraph" class="absolute bottom-6 right-6 z-20 flex max-w-[52%] flex-wrap gap-3 rounded-full border border-[#c4c5d7] bg-white/90 px-4 py-2 text-[12px] leading-[18px] text-[#434655] shadow-sm backdrop-blur-sm">
          <span v-for="item in categories" :key="item.name" class="flex items-center gap-2">
            <i class="h-3 w-3 rounded-full" :style="{ backgroundColor: categoryColor(item.name) }" />{{ item.label || categoryLabel(item.name) }}
          </span>
        </div>
      </section>

      <aside class="flex min-h-0 flex-col overflow-hidden rounded-lg border border-[#c4c5d7] bg-white shadow-sm">
        <div class="flex items-center justify-between gap-3 border-b border-[#c4c5d7] bg-[#f9fafb] p-4">
          <div class="flex min-w-0 items-center gap-2">
            <Network class="h-5 w-5 shrink-0 text-[#0037b0]" />
            <h2 class="truncate text-[20px] font-semibold leading-7">图谱详情</h2>
          </div>
          <button type="button" title="刷新图谱" :disabled="!jobs.length || graphLoading" class="grid h-8 w-8 shrink-0 place-items-center rounded text-[#434655] transition hover:bg-[#eff4ff] hover:text-[#0037b0] disabled:opacity-40" @click="loadGraph()">
            <RefreshCw class="h-4 w-4" :class="{ 'animate-spin': graphLoading }" />
          </button>
        </div>

        <div class="custom-scrollbar min-h-0 flex-1 overflow-y-auto p-5">
          <div v-if="graphLoading" class="grid h-full place-items-center text-[14px] font-semibold text-[#0037b0]">加载中</div>
          <div v-else-if="graphError || listError" class="grid h-full place-items-center text-[16px] font-bold text-[#dc2626]">请求失败</div>
          <div v-else-if="!jobs.length" class="grid h-full place-items-center text-[14px] font-semibold text-[#434655]">暂无职位</div>
          <div v-else class="space-y-5">
            <section class="border-b border-[#c4c5d7]/50 pb-5">
              <div class="mb-3 flex gap-3">
                <div class="grid h-11 w-11 shrink-0 place-items-center rounded-lg bg-[#e6eeff] text-[#0037b0]"><BriefcaseBusiness class="h-6 w-6" /></div>
                <div class="min-w-0">
                  <h3 class="truncate text-[20px] font-bold leading-7 text-[#121c2a]">{{ detailTitle }}</h3>
                  <p class="mt-1 text-[12px] leading-[18px] text-[#585f6c]">{{ detailSubtitle }}</p>
                </div>
              </div>
              <div class="grid grid-cols-2 gap-3">
                <div v-for="item in jobMetaRows" :key="item.label" class="rounded-lg border border-[#d9e3f6] bg-[#f8f9ff] p-3">
                  <p class="text-[12px] leading-[18px] text-[#585f6c]">{{ item.label }}</p>
                  <p class="mt-1 truncate text-[15px] font-bold leading-6 text-[#121c2a]">{{ item.value }}</p>
                </div>
              </div>
            </section>

            <section class="space-y-3">
              <h4 class="flex items-center gap-2 text-[14px] font-semibold leading-[22px] text-[#121c2a]"><Sparkles class="h-[18px] w-[18px] text-[#0037b0]" />{{ isCompanyGraph ? '企业岗位画像摘要' : '职位要求摘要' }}</h4>
              <div class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3 text-[13px] leading-[22px] text-[#434655]">
                <p v-if="isCompanyGraph">{{ detailDescription }}</p>
                <template v-else>
                  <p v-if="selectedJob?.jobDescription">{{ selectedJob.jobDescription }}</p>
                  <p v-if="selectedJob?.requirements" class="mt-2 border-t border-dashed border-[#c4c5d7]/50 pt-2">{{ selectedJob.requirements }}</p>
                  <p v-if="!selectedJob?.jobDescription && !selectedJob?.requirements">暂无 JD 摘要</p>
                </template>
              </div>
              <div v-if="!isCompanyGraph" class="flex flex-wrap gap-2">
                <span v-for="tag in selectedSkillNames.slice(0, 10)" :key="tag" class="rounded border border-[#d9e3f6] bg-white px-2.5 py-1 text-[12px] text-[#434655]">{{ tag }}</span>
              </div>
            </section>

            <section v-if="hasGraph" class="space-y-3">
              <h4 class="flex items-center gap-2 text-[14px] font-semibold leading-[22px] text-[#121c2a]"><Zap class="h-[18px] w-[18px] text-[#0037b0]" />图谱指标</h4>
              <div class="grid grid-cols-2 gap-3">
                <div v-for="card in summaryCards" :key="card.label" class="rounded-lg border border-[#c4c5d7]/50 bg-white p-3">
                  <div class="text-[12px] leading-[18px] text-[#434655]">{{ card.label }}</div>
                  <div class="mt-1 text-[18px] font-bold leading-7 text-[#121c2a]">{{ card.value }}</div>
                </div>
              </div>
            </section>

            <section v-if="selectedNode" class="space-y-3">
              <h4 class="text-[14px] font-semibold leading-[22px] text-[#121c2a]">节点详情</h4>
              <div class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-4">
                <div class="mb-3 flex items-start gap-3">
                  <div class="grid h-10 w-10 shrink-0 place-items-center rounded-lg border bg-white" :style="{ borderColor: `${categoryColor(selectedNode.category)}55`, color: categoryColor(selectedNode.category) }">
                    <Code2 v-if="isSkillCategory(selectedNode.category)" class="h-6 w-6" />
                    <Network v-else class="h-6 w-6" />
                  </div>
                  <div class="min-w-0">
                    <h5 class="truncate text-[18px] font-bold leading-7">{{ selectedNode.name }}</h5>
                    <span class="inline-flex rounded border px-2 py-0.5 text-[11px] font-semibold" :style="{ borderColor: `${categoryColor(selectedNode.category)}44`, backgroundColor: `${categoryColor(selectedNode.category)}14`, color: categoryColor(selectedNode.category) }">{{ categoryLabel(selectedNode.category) }}</span>
                  </div>
                </div>
                <div class="mb-3 h-2 rounded-full bg-[#d9e3f6]"><div class="h-2 rounded-full" :style="{ width: `${selectedScore}%`, backgroundColor: categoryColor(selectedNode.category) }" /></div>
                <p class="text-[12px] leading-[20px] text-[#434655]">{{ selectedDescription || '暂无证据说明' }}</p>
              </div>
            </section>

            <section v-if="relatedNodes.length" class="space-y-3">
              <h4 class="text-[14px] font-semibold leading-[22px] text-[#121c2a]">关联节点</h4>
              <button
                v-for="item in relatedNodes"
                :key="item.id"
                type="button"
                class="flex w-full items-center gap-3 rounded-lg border border-transparent p-2 text-left transition hover:border-[#c4c5d7]/50 hover:bg-[#f8f9ff]"
                @click="selectedNodeId = item.id"
              >
                <i class="h-2 w-2 shrink-0 rounded-full" :style="{ backgroundColor: item.color }" />
                <span class="min-w-0 flex-1 truncate text-[14px] leading-[22px] text-[#121c2a]">{{ item.name }}</span>
                <span class="shrink-0 rounded bg-[#e6eeff] px-2 py-0.5 text-[12px] leading-[18px] text-[#434655]">{{ item.note }}</span>
              </button>
            </section>

            <section class="space-y-3">
              <h4 class="text-[14px] font-semibold leading-[22px] text-[#121c2a]">能力要求排行</h4>
              <div v-if="!competencyRows.length" class="rounded-lg border border-[#c4c5d7]/50 bg-[#f8f9ff] p-3 text-[13px] text-[#434655]">暂无能力评分</div>
              <button
                v-for="item in competencyRows.slice(0, 14)"
                v-else
                :key="item.id"
                type="button"
                class="w-full rounded-md p-1.5 text-left transition hover:bg-[#f8f9ff]"
                @click="selectedNodeId = item.id"
              >
                <div class="mb-1 flex justify-between gap-3 text-[12px] leading-[18px] text-[#434655]">
                  <span class="min-w-0 truncate">{{ item.name }} · {{ item.skillType }}</span>
                  <span class="shrink-0">{{ item.score }}%</span>
                </div>
                <div class="h-2 rounded-full bg-[#e6eeff]"><div class="h-2 rounded-full bg-[#059669]" :style="{ width: `${item.score}%` }" /></div>
              </button>
            </section>
          </div>
        </div>
      </aside>
    </main>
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

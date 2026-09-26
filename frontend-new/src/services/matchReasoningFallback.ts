import type {
  MatchEvidence,
  MatchGap,
  MatchDimensionScoreV2,
  MatchRequirementEvidenceV2,
  MatchRequirementResultV2,
  MatchReasoningChain,
  MatchReasoningDimension,
  MatchReasoningNode,
  MatchReasoningPath,
  MatchSkillDetail
} from '@/types/job'

interface MatchReasoningSource {
  id?: number | string
  jobId?: number | string
  resumeId?: number | string
  match?: number
  score?: number
  matchScore?: number
  matchRate?: number
  ruleScore?: number
  graphScore?: number
  graphMatch?: Record<string, unknown>
  direction?: string
  matchedSkills?: string[]
  missingSkills?: string[]
  matchedSkillDetails?: MatchSkillDetail[]
  missingSkillDetails?: MatchGap[]
  gapAnalysis?: MatchGap[]
  pathEvidences?: MatchEvidence[]
  graphPathEvidences?: MatchEvidence[]
  graphReasoningAvailable?: boolean
  projectEvidence?: string[]
  recommendationReasons?: string[]
  dimensionScores?: Record<string, unknown> | MatchDimensionScoreV2[]
  scoreFactors?: Record<string, unknown>
  educationLevel?: string
  educationRequirement?: string
  workYears?: number
  workYearsRequirement?: number
  finalScore?: number
  baseScore?: number
  bonus?: number
  runId?: string
  engineVersion?: string
  eligibilityStatus?: string
  requirementResults?: MatchRequirementResultV2[]
  expectedCity?: string
  currentCity?: string
  city?: string
  requirements?: string
  jobDescription?: string
}

type FallbackDetail = MatchSkillDetail & { missing: boolean }

const STAGES = [
  { key: 'evidence', label: '可追溯证据' },
  { key: 'project', label: '项目经历' },
  { key: 'skill', label: '技能节点' },
  { key: 'ability', label: '能力方向' },
  { key: 'requirement', label: '岗位要求' },
  { key: 'contribution', label: '分数贡献' }
]

const DIMENSION_LABELS: Record<string, string> = {
  skill: '技能匹配',
  project: '项目经验',
  education: '学历背景',
  experience: '工作年限',
  city: '城市匹配',
  certificate: '证书资质',
  graph: 'Neo4j 路径增强'
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {}
}

function numeric(value: unknown, fallback = 0) {
  const result = Number(value)
  return Number.isFinite(result) ? result : fallback
}

function rounded(value: number) {
  return Math.round(value * 10) / 10
}

function display(value: number) {
  const result = rounded(value)
  return Number.isInteger(result) ? String(result) : result.toFixed(1)
}

function text(value: unknown, fallback = '') {
  const result = String(value ?? '').trim()
  return result || fallback
}

function statusFor(score: number) {
  if (score >= 85) return 'MATCHED'
  if (score >= 60) return 'RELATED'
  return 'MISSING'
}

function abilityName(skill: string, fallback?: string) {
  const normalized = skill.toLowerCase()
  if (/java|spring|mybatis|mvc/.test(normalized)) return 'Java 后端开发'
  if (/mysql|oracle|达梦|dm8|postgres|sql/.test(normalized)) return '数据库开发'
  if (/redis|缓存/.test(normalized)) return '缓存设计'
  if (/vue|react|javascript|typescript|html|css|element/.test(normalized)) return '前端开发'
  if (/docker|kubernetes|k8s|linux|jenkins|devops/.test(normalized)) return '工程化与运维'
  if (/mq|kafka|rabbit/.test(normalized)) return '消息与异步架构'
  return fallback || '岗位通用能力'
}

function firstEvidence(source: MatchReasoningSource, skill: string) {
  const lowerSkill = skill.toLowerCase()
  const matched = (source.pathEvidences || []).find((item) => text(item.snippet).toLowerCase().includes(lowerSkill))
  return text(matched?.snippet)
    || text(source.projectEvidence?.[0])
    || text(source.pathEvidences?.[0]?.snippet)
    || text(source.recommendationReasons?.[0])
}

function dimensions(source: MatchReasoningSource): MatchReasoningDimension[] {
  const result: MatchReasoningDimension[] = []
  const rawDimensions = dimensionRecord(source.dimensionScores)
  for (const key of ['skill', 'project', 'education', 'experience', 'city', 'certificate']) {
    const raw = asRecord(rawDimensions[key])
    if (!Object.keys(raw).length) continue
    const score = numeric(raw.score)
    const rawWeight = numeric(raw.weight)
    const weight = rawWeight > 1 ? rawWeight : rawWeight * 100
    const rawContribution = numeric(raw.weightedScore, score * weight / 100)
    result.push({
      key,
      label: text(raw.name, DIMENSION_LABELS[key]),
      score: rounded(score),
      weight: rounded(weight),
      rawContribution: rounded(rawContribution),
      contribution: rounded(rawContribution),
      maxContribution: rounded(weight),
      status: statusFor(score),
      formula: `${display(score)} x ${display(weight)}%`
    })
  }
  if (!result.length) {
    const score = numeric(source.ruleScore, numeric(source.matchScore, numeric(source.matchRate, numeric(source.match))))
    result.push({
      key: 'skill',
      label: DIMENSION_LABELS.skill,
      score: rounded(score),
      weight: 100,
      rawContribution: rounded(score),
      contribution: rounded(score),
      maxContribution: 100,
      status: statusFor(score),
      formula: `${display(score)} x 100%`
    })
  }
  return result
}

function dimensionRecord(value: MatchReasoningSource['dimensionScores']): Record<string, unknown> {
  if (!Array.isArray(value)) return value || {}
  const keys: Record<string, string> = {
    SKILL: 'skill',
    PRACTICE: 'project',
    EXPERIENCE: 'experience',
    EDUCATION: 'education',
    CITY: 'city',
    QUALIFICATION: 'certificate'
  }
  return Object.fromEntries(value.map((item) => [
    keys[String(item.category || '').toUpperCase()] || String(item.category || '').toLowerCase(),
    { ...item, weightedScore: item.contribution }
  ]))
}

function node(id: string, stage: string, type: string, title: string, subtitle: string, status: string,
  description: string, evidence: string, contribution: number, formula: string,
  properties: Record<string, unknown>, evidences?: MatchRequirementEvidenceV2[], evidenceLabel?: string,
  highlightTerm?: string): MatchReasoningNode {
  return { id, stage, type, title, subtitle, status, description, evidence, evidences, evidenceLabel, highlightTerm, contribution, formula, properties }
}

function requirementStatus(result: MatchRequirementResultV2) {
  const status = text(result.fitStatus).toUpperCase()
  if (status === 'PASS' || status === 'SATISFIED') return 'MATCHED'
  if (status === 'PARTIAL' || numeric(result.fitScore) > 0) return 'RELATED'
  return 'MISSING'
}

function requirementGroup(result: MatchRequirementResultV2): 'skill' | 'condition' {
  return text(result.category).toUpperCase() === 'SKILL' ? 'skill' : 'condition'
}

function evidenceHeadline(evidence: MatchRequirementEvidenceV2, target: string) {
  const matchedSkill = text(evidence.matchedSkill, target)
  if (evidence.matchField === 'SOURCE_TEXT') return `原文明确出现 ${matchedSkill}`
  if (evidence.matchField === 'STRUCTURED_SKILLS') return `${text(evidence.matchFieldLabel, '结构化技能字段命中')} ${matchedSkill}`
  if (evidence.matchField === 'AI_INFERENCE') return `AI 有限推断 ${target}`
  if (evidence.matchField === 'GRAPH_RELATION') return `Neo4j 关系辅助 ${matchedSkill} → ${target}`
  if (evidence.matchField === 'EVIDENCE_TITLE') return `证据标题命中 ${matchedSkill}`
  return text(evidence.title, `结构化证据支持 ${target}`)
}

function evidenceSummary(evidence: MatchRequirementEvidenceV2, target: string) {
  if (evidence.matchField === 'STRUCTURED_SKILLS') {
    return `结构化字段 ${text(evidence.structuredPath, 'skills')} 明确记录 ${text(evidence.matchedSkill, target)}`
  }
  if (evidence.matchField === 'AI_INFERENCE') return text(evidence.explanation, 'AI 根据已有原文证据建立有限关联')
  if (evidence.matchField === 'GRAPH_RELATION') return text(evidence.explanation, 'Neo4j 关系只用于关联辅助，不独立增加分数')
  return text(evidence.sourceText, text(evidence.description, text(evidence.title)))
}

function requirementEvidenceLabel(evidences: MatchRequirementEvidenceV2[]) {
  if (!evidences.length) return '证据状态'
  const fields = new Set(evidences.map((item) => item.matchField))
  if (fields.size > 1) return '多来源可追溯证据'
  if (fields.has('SOURCE_TEXT')) return '简历原文证据'
  if (fields.has('STRUCTURED_SKILLS')) return '结构化字段证据'
  if (fields.has('STRUCTURED_CONTEXT')) return '简历结构化字段'
  if (fields.has('AI_INFERENCE')) return 'AI 有限推断'
  if (fields.has('GRAPH_RELATION')) return 'Neo4j 关系辅助'
  return '结构化证据'
}

function actualRequirementFormula(result: MatchRequirementResultV2) {
  const fitScore = numeric(result.fitScore)
  const effectiveWeight = numeric(result.effectiveWeight)
  const contribution = numeric(result.contribution)
  const importance = text(result.importance).toUpperCase()
  if (importance === 'HARD') {
    return `硬门槛阈值 ${display(numeric(result.threshold, 60))} 分；本项得分 ${display(fitScore)}，不计入加权总分`
  }
  if (importance === 'BONUS') return `加分项证据得分 ${display(fitScore)}% × 本项最高 ${display(effectiveWeight)} 分 = +${display(contribution)} 分`
  if (effectiveWeight <= 0) return `本项证据得分 ${display(fitScore)}；当前维度内权重为 0%，因此不计入总分`
  return `${display(fitScore)}% × 实际权重 ${display(effectiveWeight)}% = ${display(contribution)} 分`
}

function v2RequirementPaths(source: MatchReasoningSource): MatchReasoningPath[] {
  return (source.requirementResults || []).map((result, index) => {
    const group = requirementGroup(result)
    const status = requirementStatus(result)
    const target = text(result.canonicalTarget, text(result.requirementText, '岗位要求'))
    const requirementText = text(result.requirementText, target)
    const evidences = (result.evidences || []).slice(0, 3)
    const primaryEvidence = evidences[0]
    const evidenceLabel = requirementEvidenceLabel(evidences)
    const fitScore = rounded(numeric(result.fitScore))
    const contribution = rounded(numeric(result.contribution))
    const potential = rounded(numeric(result.effectiveWeight))
    const lost = rounded(Math.max(0, potential - contribution))
    const formula = actualRequirementFormula(result)
    const id = `v2-requirement-${text(result.requirementId, String(index + 1))}`
    const evidenceText = primaryEvidence
      ? evidenceSummary(primaryEvidence, target)
      : text(result.gapDescription, `没有找到能够支持“${target}”的可追溯证据`)
    const evidenceTitle = primaryEvidence
      ? evidenceHeadline(primaryEvidence, target)
      : `未找到 ${target} 证据`
    const matchedSkill = text(primaryEvidence?.matchedSkill, target)
    const matchType = text(primaryEvidence?.relationType, status === 'MISSING' ? 'NONE' : 'EXACT')
    const sharedProperties = {
      matchType,
      relationType: matchType,
      itemScore: fitScore,
      importance: text(result.importance, 'NORMAL'),
      confidence: numeric(result.confidence),
      localWeight: numeric(result.localWeight),
      dimensionWeight: numeric(result.dimensionWeight),
      effectiveWeight: potential,
      contribution,
      threshold: numeric(result.threshold, 60)
    }

    if (group === 'skill') {
      const ability = abilityName(matchedSkill, source.direction)
      return {
        id,
        group,
        label: requirementText,
        status,
        matchType,
        contribution,
        potentialContribution: potential,
        lostContribution: lost,
        formula,
        nodes: [
          node(`${id}-evidence`, 'evidence', 'V2_EVIDENCE', evidenceTitle, `${evidences.length} 条证据 · ${evidenceLabel}`, evidences.length ? 'SOURCE' : 'MISSING', text(result.explanation, 'V2 评分所使用的真实证据'), evidenceText, contribution, formula, { source: evidenceLabel }, evidences, evidenceLabel, target),
          node(`${id}-project`, 'project', 'V2_EVIDENCE_CONTEXT', text(primaryEvidence?.title, evidences.length ? '结构化证据' : '暂无项目证据'), text(primaryEvidence?.evidenceType, '证据上下文'), evidences.length ? 'SOURCE' : 'MISSING', '展示证据所属的项目、工作或技能声明，避免把无关段落当成技能原文', evidenceText, contribution, formula, { evidenceType: text(primaryEvidence?.evidenceType), matchField: text(primaryEvidence?.matchField) }, evidences, evidenceLabel, target),
          node(`${id}-skill`, 'skill', 'V2_SKILL', matchedSkill, `${text(primaryEvidence?.matchFieldLabel, evidenceLabel)} · 得分 ${display(fitScore)}`, status, text(result.explanation, `${matchedSkill} 参与该岗位技能要求评分`), evidenceText, contribution, formula, sharedProperties, evidences, evidenceLabel, target),
          node(`${id}-ability`, 'ability', 'ABILITY', ability, '能力方向', status, '技能归入该能力方向，仅用于组织解释，不额外加分', evidenceText, contribution, formula, { abilityName: ability }),
          node(`${id}-requirement`, 'requirement', 'V2_REQUIREMENT', requirementText, `阈值 ${display(numeric(result.threshold, 60))} 分`, status, `企业确认的岗位要求，标准目标为 ${target}`, requirementText, contribution, formula, { ...sharedProperties, requiredValue: requirementText }),
          node(`${id}-contribution`, 'contribution', 'V2_CONTRIBUTION', contribution > 0 ? `+${display(contribution)} 分` : potential <= 0 && text(result.importance).toUpperCase() !== 'HARD' && text(result.importance).toUpperCase() !== 'BONUS' ? '未分配权重' : '0 分', text(result.importance).toUpperCase() === 'HARD' ? '硬门槛诊断' : potential <= 0 ? '不计入总分' : '实际贡献', status, text(result.gapDescription, text(result.explanation, potential <= 0 ? '当前要求的维度内权重为 0%，仅展示证据判断，不计入总分' : '按 V2 实际权重计入总分')), evidenceText, contribution, formula, { contribution, potentialContribution: potential, lostContribution: lost, effectiveWeight: potential })
        ]
      }
    }

    return {
      id,
      group,
      label: requirementText,
      status,
      matchType,
      contribution,
      potentialContribution: potential,
      lostContribution: lost,
      formula,
      nodes: [
        node(`${id}-evidence`, 'evidence', 'V2_EVIDENCE', evidenceTitle, `${evidences.length} 条证据 · ${evidenceLabel}`, evidences.length ? 'SOURCE' : 'MISSING', text(result.explanation, 'V2 评分所使用的真实依据'), evidenceText, contribution, formula, { source: evidenceLabel }, evidences, evidenceLabel, target),
        node(`${id}-candidate`, 'candidate', 'V2_CANDIDATE_CONDITION', evidenceTitle, `候选条件得分 ${display(fitScore)}`, status, text(result.explanation, evidenceText), evidenceText, contribution, formula, { ...sharedProperties, candidateValue: evidenceTitle }, evidences, evidenceLabel, target),
        node(`${id}-requirement`, 'requirement', 'V2_JOB_CONDITION', requirementText, `阈值 ${display(numeric(result.threshold, 60))} 分`, status, `企业确认的岗位条件，分类为 ${text(result.category)}`, requirementText, contribution, formula, { ...sharedProperties, requiredValue: requirementText }),
        node(`${id}-contribution`, 'contribution', 'V2_CONTRIBUTION', contribution > 0 ? `+${display(contribution)} 分` : potential <= 0 && text(result.importance).toUpperCase() !== 'HARD' && text(result.importance).toUpperCase() !== 'BONUS' ? '未分配权重' : '0 分', text(result.importance).toUpperCase() === 'HARD' ? '硬门槛诊断' : potential <= 0 ? '不计入总分' : '实际贡献', status, text(result.gapDescription, text(result.explanation, potential <= 0 ? '当前要求的维度内权重为 0%，仅展示证据判断，不计入总分' : '按 V2 实际权重计入总分')), evidenceText, contribution, formula, { contribution, potentialContribution: potential, lostContribution: lost, effectiveWeight: potential })
      ]
    }
  })
}

function buildV2MatchReasoning(source: MatchReasoningSource, candidateName: string, jobName: string): MatchReasoningChain {
  const finalScore = numeric(source.finalScore, numeric(source.matchScore, numeric(source.matchRate, numeric(source.score))))
  const baseScore = numeric(source.baseScore, finalScore - numeric(source.bonus))
  const bonus = numeric(source.bonus)
  const dimensionItems = dimensions(source)
  const requirementPaths = v2RequirementPaths(source)
  const graphReasoningPaths = graphPaths(source)
  const reasoningPaths = [...requirementPaths, ...graphReasoningPaths]
  const matchedCount = requirementPaths.filter((item) => item.status === 'MATCHED').length
  const relatedCount = requirementPaths.filter((item) => item.status === 'RELATED').length
  const missingCount = requirementPaths.filter((item) => item.status === 'MISSING').length
  const evidenceCount = (source.requirementResults || []).reduce((sum, item) => sum + (item.evidences?.length || 0), 0)
  return {
    traceId: text(source.runId, `match:${text(source.resumeId, 'current')}:${text(source.jobId || source.id, 'current')}`),
    modelVersion: text(source.engineVersion, 'V2'),
    candidateName,
    jobName,
    stages: STAGES,
    summary: {
      finalScore: rounded(finalScore),
      ruleScore: rounded(finalScore),
      graphScore: numeric(source.graphScore),
      ruleContribution: rounded(finalScore),
      graphContribution: 0,
      matchedCount,
      relatedCount,
      missingCount,
      pathCount: reasoningPaths.length,
      evidenceCount,
      skillPathCount: requirementPaths.filter((item) => item.group === 'skill').length,
      conditionPathCount: requirementPaths.filter((item) => item.group === 'condition').length,
      graphPathCount: graphReasoningPaths.length,
      graphEnabled: graphReasoningPaths.length > 0,
      formula: baseScore + bonus > 100
        ? `基础分 ${display(baseScore)} + 加分项 ${display(bonus)}，封顶后为 ${display(finalScore)} 分；硬门槛单独决定是否可推荐`
        : `基础分 ${display(baseScore)} + 加分项 ${display(bonus)} = ${display(finalScore)} 分；硬门槛单独决定是否可推荐`
    },
    dimensions: dimensionItems,
    paths: reasoningPaths
  }
}

function normalizedDetails(source: MatchReasoningSource): FallbackDetail[] {
  const matched: FallbackDetail[] = (source.matchedSkillDetails || []).map((item) => ({ ...item, missing: false }))
  const matchedKeys = new Set(matched.map((item) => text(item.matchedSkillName || item.skillName || item.name).toLowerCase()))
  for (const skill of source.matchedSkills || []) {
    if (matchedKeys.has(skill.toLowerCase())) continue
    matched.push({ skillName: skill, matchedSkillName: skill, score: 100, personLevel: 80, requiredLevel: 60, weight: 10, missing: false })
  }

  const missingSource = source.missingSkillDetails?.length ? source.missingSkillDetails : source.gapAnalysis
  const missing: FallbackDetail[] = (missingSource || []).map((item) => ({ ...item, missing: true }))
  const missingKeys = new Set(missing.map((item) => text(item.skillName || item.name).toLowerCase()))
  for (const skill of source.missingSkills || []) {
    if (missingKeys.has(skill.toLowerCase())) continue
    missing.push({ skillName: skill, name: skill, missing: true })
  }
  return [...matched, ...missing]
}

function paths(source: MatchReasoningSource, dimensionItems: MatchReasoningDimension[], ruleBlend: number): MatchReasoningPath[] {
  const details = normalizedDetails(source)
  if (!details.length) details.push({ skillName: '综合岗位能力', matchedSkillName: '综合岗位能力', score: numeric(source.matchScore, numeric(source.matchRate, numeric(source.match))), missing: false })
  const weights = details.map((item) => Math.max(1, numeric(asRecord(item).weight, 10)))
  const totalWeight = weights.reduce((sum, weight) => sum + weight, 0)
  const skillDimension = dimensionItems.find((item) => item.key === 'skill')
  const skillMaximum = skillDimension?.maxContribution || rounded(45 * ruleBlend)

  return details.map((raw, index) => {
    const detail = asRecord(raw)
    const missing = Boolean(detail.missing)
    const requiredSkill = text(detail.skillName || detail.name, '岗位技能')
    const candidateSkill = text(detail.matchedSkillName, requiredSkill)
    const matchType = text(detail.matchType, missing ? 'NONE' : 'EXACT').toUpperCase()
    const personLevel = numeric(detail.personLevel, missing ? 0 : numeric(detail.score, 80))
    const requiredLevel = numeric(detail.requiredLevel, 60)
    const itemScore = missing ? 0 : numeric(detail.score, matchType === 'EXACT' ? 100 : 75)
    const potential = rounded(weights[index] / totalWeight * skillMaximum)
    const contribution = rounded(potential * itemScore / 100)
    const lost = rounded(Math.max(0, potential - contribution))
    const status = missing ? 'MISSING' : matchType === 'RELATED' || matchType === 'FAMILY' || personLevel < requiredLevel ? 'RELATED' : 'MATCHED'
    const evidence = text(detail.evidence) || firstEvidence(source, candidateSkill)
      || (missing ? `简历技能清单与项目经历中未发现 ${requiredSkill} 的可验证证据` : `简历结构化技能中识别到 ${candidateSkill}`)
    const projectEvidence = text(source.projectEvidence?.[0], evidence)
    const ability = abilityName(candidateSkill, source.direction)
    const missingReason = missing
      ? text(detail.suggestion || detail.reason, `岗位要求 ${requiredSkill}，但简历没有项目或技能证据，因此该项未得分`)
      : lost > 0 ? '候选能力等级或技能关联度未达到岗位要求，未获得该项全部分值' : '候选能力证据达到岗位要求'
    const formula = missing
      ? `该技能可贡献 ${display(potential)} 分；因无有效证据，本项贡献 0 分`
      : `${display(itemScore)}% 匹配度 x 技能项权重 ${display(weights[index])}/${display(totalWeight)} x 技能维度上限 ${display(skillMaximum)} = ${display(contribution)} 分`
    const id = `fallback-skill-path-${index + 1}`
    const projectFound = Boolean(source.projectEvidence?.length)

    return {
      id,
      group: 'skill',
      label: requiredSkill,
      status,
      matchType,
      contribution,
      potentialContribution: potential,
      lostContribution: lost,
      formula,
      nodes: [
        node(`${id}-evidence`, 'evidence', 'EVIDENCE', evidence.slice(0, 42), '简历原文证据', 'SOURCE', '这段原始内容支撑后续项目与技能判断', evidence, contribution, formula, { source: projectFound ? '简历项目/工作经历' : '简历技能清单' }),
        node(`${id}-project`, 'project', 'PROJECT', projectFound ? '项目经历证据' : '技能清单', projectFound ? '项目经历' : '结构化简历', 'SOURCE', projectFound ? '项目场景为技能提供可验证上下文' : '该技能暂未绑定到具体项目经历', projectEvidence, contribution, formula, { found: projectFound }),
        node(`${id}-skill`, 'skill', 'SKILL', candidateSkill, missing ? '简历未命中' : `候选能力 ${display(personLevel)} 分`, status, missing ? '候选人没有可用于匹配的技能节点' : `${candidateSkill} 参与岗位技能匹配`, evidence, contribution, formula, { candidateLevel: personLevel, requiredLevel, matchType, itemScore }),
        node(`${id}-ability`, 'ability', 'ABILITY', ability, '能力方向', status, '技能被归入该能力方向，并参与岗位方向匹配', evidence, contribution, formula, { abilityName: ability }),
        node(`${id}-requirement`, 'requirement', 'REQUIREMENT', requiredSkill, `岗位要求 · ${display(requiredLevel)} 分`, missing ? 'MISSING' : status, `岗位技能要求包含 ${requiredSkill}`, text(detail.reason, `岗位要求 ${requiredSkill}`), contribution, formula, { requiredLevel, importance: text(detail.importance, '岗位技能') }),
        node(`${id}-contribution`, 'contribution', 'CONTRIBUTION', missing ? `-${display(potential)} 分未获得` : `+${display(contribution)} 分`, missing ? '缺失影响' : lost > 0 ? '部分贡献' : '最终贡献', status, missingReason, evidence, contribution, formula, { contribution, potentialContribution: potential, lostContribution: lost, missingReason })
      ]
    }
  }).sort((left, right) => {
    const rank = (status: string) => status === 'MATCHED' ? 0 : status === 'RELATED' ? 1 : 2
    return rank(left.status) - rank(right.status) || (right.potentialContribution || 0) - (left.potentialContribution || 0)
  })
}

function conditionPaths(source: MatchReasoningSource, dimensionItems: MatchReasoningDimension[]): MatchReasoningPath[] {
  return dimensionItems.filter((item) => item.key !== 'skill' && item.key !== 'graph').map((item) => {
    const candidateValue = conditionCandidateValue(source, item.key)
    const requiredValue = conditionRequiredValue(source, item.key)
    const evidence = conditionEvidence(source, item.key, candidateValue, requiredValue)
    const potential = numeric(item.maxContribution, item.contribution)
    const lost = rounded(Math.max(0, potential - item.contribution))
    const formula = text(item.formula, `${display(item.score)} x ${display(item.weight)}% = ${display(item.contribution)} 分`)
    const id = `fallback-condition-path-${item.key}`
    return {
      id,
      group: 'condition',
      label: item.label,
      status: item.status,
      contribution: item.contribution,
      potentialContribution: potential,
      lostContribution: lost,
      formula,
      nodes: [
        node(`${id}-evidence`, 'evidence', 'CONDITION_EVIDENCE', evidence.slice(0, 48), '评分依据', 'SOURCE', '该信息是综合条件评分的直接依据', evidence, item.contribution, formula, { source: conditionSourceLabel(item.key) }),
        node(`${id}-candidate`, 'candidate', 'CANDIDATE_CONDITION', candidateValue, '候选人条件', item.status, '从简历结构化信息中提取的候选人条件', evidence, item.contribution, formula, { candidateValue, dimensionScore: item.score }),
        node(`${id}-requirement`, 'requirement', 'JOB_CONDITION', requiredValue, '岗位条件', item.status, '岗位在该评分维度上的要求或评价基准', requiredValue, item.contribution, formula, { requiredValue, weight: item.weight }),
        node(`${id}-contribution`, 'contribution', 'CONTRIBUTION', `+${display(item.contribution)} 分`, lost > 0 ? '部分贡献' : '最终贡献', item.status, lost > 0 ? `该条件仍有 ${display(lost)} 分未获得` : '该条件已获得维度全部贡献', evidence, item.contribution, formula, { contribution: item.contribution, potentialContribution: potential, lostContribution: lost })
      ]
    }
  })
}

function graphPaths(source: MatchReasoningSource): MatchReasoningPath[] {
  const evidences = source.graphPathEvidences || []
  if (!evidences.length) return []
  return evidences.map((evidence, index) => {
    const properties = asRecord(evidence.properties)
    const field = text(evidence.field, 'graph').toLowerCase()
    const snippet = text(evidence.snippet, 'Neo4j 发现候选人与岗位之间存在有效关联路径')
    const sourceTitle = graphSourceTitle(field, properties)
    const targetTitle = graphTargetTitle(field, properties)
    const relationTitle = graphRelationTitle(field, properties)
    const relationType = text(properties.relationType).toUpperCase()
    const status = ['EXACT', 'ALIAS', 'EXACT_CONTEXT'].includes(relationType) ? 'MATCHED' : 'RELATED'
    const contribution = 0
    const formula = 'V2 Neo4j 用于保存评分证据与岗位要求的支持关系，不独立增加匹配分'
    const id = `fallback-graph-path-${index + 1}`
    return {
      id,
      group: 'graph',
      label: `${graphFieldLabel(field)} · ${sourceTitle} → ${targetTitle}`,
      status,
      contribution,
      potentialContribution: 0,
      lostContribution: 0,
      formula,
      nodes: [
        node(`${id}-evidence`, 'evidence', 'GRAPH_EVIDENCE', snippet.slice(0, 48), 'V2 图谱路径证据', 'SOURCE', '该证据来自本次 V2 匹配投影的真实支持关系', snippet, contribution, formula, { source: 'Neo4j V2 匹配图谱' }),
        node(`${id}-source`, 'source', 'GRAPH_SOURCE', sourceTitle, text(properties.evidenceType, '评分证据'), status, '本次评分实际采用的简历证据节点', snippet, contribution, formula, properties),
        node(`${id}-relation`, 'relation', 'GRAPH_RELATION', relationTitle, 'SUPPORTS 关系', status, 'V2 Neo4j 用 SUPPORTS 关系连接评分证据与企业确认的岗位要求', snippet, contribution, formula, { relationType: text(properties.relationType, 'SUPPORTS'), relationCoefficient: numeric(properties.relationCoefficient), confidence: numeric(properties.confidence) }),
        node(`${id}-requirement`, 'requirement', 'GRAPH_TARGET', targetTitle, text(properties.requirementCategory, '岗位要求'), status, '图谱路径最终连接到企业确认并参与本次评分的岗位要求', snippet, contribution, formula, properties),
        node(`${id}-contribution`, 'contribution', 'RELATION_ASSISTANCE', '关系辅助', '路径说明', status, '该路径用于说明候选人证据与岗位要求之间的关系，不独立增加匹配分', snippet, contribution, formula, { contribution: 0 })
      ]
    }
  })
}

function conditionCandidateValue(source: MatchReasoningSource, key: string) {
  if (key === 'project') return source.projectEvidence?.length ? `${source.projectEvidence.length} 条项目证据` : '项目经历已纳入评分'
  if (key === 'education') return text(source.educationLevel, '简历学历信息')
  if (key === 'experience') return source.workYears == null ? '简历工作年限' : `${source.workYears} 年工作经验`
  if (key === 'city') return text(source.expectedCity || source.currentCity || source.city, '简历城市信息')
  if (key === 'certificate') return '简历证书与认证信息'
  return '候选人综合条件'
}

function conditionRequiredValue(source: MatchReasoningSource, key: string) {
  if (key === 'project') return text(source.requirements || source.jobDescription, '岗位项目经验要求')
  if (key === 'education') return text(source.educationRequirement, '岗位学历要求')
  if (key === 'experience') return source.workYearsRequirement == null ? '岗位工作年限要求' : `要求 ${source.workYearsRequirement} 年工作经验`
  if (key === 'city') return text(source.city, '岗位城市要求')
  if (key === 'certificate') return '岗位证书与认证要求'
  return '岗位综合条件'
}

function conditionEvidence(source: MatchReasoningSource, key: string, candidateValue: string, requiredValue: string) {
  if (key === 'project') return text(source.projectEvidence?.[0], `项目条件：${candidateValue}`)
  return `${DIMENSION_LABELS[key] || '综合条件'}：${candidateValue} / ${requiredValue}`
}

function conditionSourceLabel(key: string) {
  const labels: Record<string, string> = {
    project: '简历项目/工作经历',
    education: '简历教育背景',
    experience: '简历工作经历',
    city: '简历求职偏好',
    certificate: '简历证书与认证'
  }
  return labels[key] || '简历结构化信息'
}

function graphSourceTitle(field: string, properties: Record<string, unknown>) {
  if (properties.evidenceName) return text(properties.evidenceName)
  if (field === 'project') return text(properties.projectName || properties.skillName, '项目经历')
  if (field === 'skill') return text(properties.skillName, '简历技能')
  if (field === 'city') return text(properties.cityName, '候选城市')
  if (field === 'ability') return text(properties.skillName || properties.abilityName, '候选能力')
  return text(properties.skillName || properties.projectName, '候选人简历')
}

function graphTargetTitle(field: string, properties: Record<string, unknown>) {
  if (properties.requirementName) return text(properties.requirementName)
  if (field === 'project' || field === 'skill') return text(properties.jobSkillName || properties.canonicalName, '岗位技能')
  if (field === 'city') return text(properties.cityName, '岗位城市')
  if (field === 'ability') return text(properties.abilityName, '岗位能力方向')
  return '目标岗位'
}

function graphRelationTitle(field: string, properties: Record<string, unknown>) {
  const relationType = text(properties.relationType).toUpperCase()
  const v2Labels: Record<string, string> = {
    EXACT: '完全匹配支持',
    ALIAS: '别名归一支持',
    EXACT_CONTEXT: '上下文完全支持',
    FAMILY: '同族能力支持',
    RELATED: '关联支持',
    RELATED_CONTEXT: '上下文关联支持',
    GRAPH_ALIAS: 'Neo4j 别名支持',
    GRAPH_FAMILY: 'Neo4j 同族支持',
    GRAPH_TRANSFERABLE: 'Neo4j 可迁移支持',
    AI_INFERRED: 'AI 有限推断支持',
    SUPPORTS: '证据支持岗位要求'
  }
  if (v2Labels[relationType]) return v2Labels[relationType]
  const labels: Record<string, string> = {
    project: '项目使用技能并命中岗位',
    skill: '简历技能直接命中岗位',
    city: '候选城市与岗位城市相连',
    ability: '技能归属同一能力方向'
  }
  return labels[field] || '图谱关联'
}

function graphFieldLabel(field: string) {
  const labels: Record<string, string> = {
    project: '项目实践路径',
    skill: '技能证据路径',
    experience: '工作经历路径',
    education: '学历证据路径',
    city: '城市条件路径',
    qualification: '证书资质路径',
    ability: '能力路径',
    requirement: '岗位要求路径'
  }
  return labels[field] || '图谱路径'
}

export function buildMatchReasoningFallback(source: MatchReasoningSource, candidateName: string, jobName: string): MatchReasoningChain {
  if (source.requirementResults?.length) return buildV2MatchReasoning(source, candidateName, jobName)
  const finalScore = numeric(source.matchScore, numeric(source.matchRate, numeric(source.match, numeric(source.score))))
  const ruleScore = numeric(source.ruleScore, finalScore)
  const graphScore = numeric(source.graphScore)
  const dimensionItems = dimensions(source)
  const skillReasoningPaths = paths(source, dimensionItems, 1)
  const conditionReasoningPaths = conditionPaths(source, dimensionItems)
  const graphReasoningPaths = graphPaths(source)
  const graphEnabled = source.graphReasoningAvailable === true || graphReasoningPaths.length > 0
  const reasoningPaths = [...skillReasoningPaths, ...conditionReasoningPaths, ...graphReasoningPaths]
  const matchedCount = reasoningPaths.filter((item) => item.status === 'MATCHED').length
  const relatedCount = reasoningPaths.filter((item) => item.status === 'RELATED').length
  const missingCount = reasoningPaths.filter((item) => item.status === 'MISSING').length
  const formula = graphEnabled
    ? `岗位要求评分 ${display(finalScore)} = 最终匹配度 ${display(finalScore)}；Neo4j 提供关系辅助与路径解释，不独立加分`
    : `岗位要求评分 ${display(finalScore)} = 最终匹配度 ${display(finalScore)}`

  return {
    traceId: `match:${text(source.resumeId, 'current')}:${text(source.jobId || source.id, 'current')}`,
    modelVersion: 'match-reasoning-fallback-v1',
    candidateName,
    jobName,
    stages: STAGES,
    summary: {
      finalScore: rounded(finalScore),
      ruleScore: rounded(ruleScore),
      graphScore: rounded(graphScore),
      ruleContribution: rounded(finalScore),
      graphContribution: 0,
      matchedCount,
      relatedCount,
      missingCount,
      pathCount: reasoningPaths.length,
      evidenceCount: Math.max(numeric(source.scoreFactors?.evidenceCount, reasoningPaths.length), reasoningPaths.length),
      skillPathCount: skillReasoningPaths.length,
      conditionPathCount: conditionReasoningPaths.length,
      graphPathCount: graphReasoningPaths.length,
      graphEnabled,
      formula
    },
    dimensions: dimensionItems,
    paths: reasoningPaths
  }
}

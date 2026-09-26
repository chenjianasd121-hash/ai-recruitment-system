<script setup lang="ts">
import { computed } from 'vue'
import { FileSearch, Scale, ShieldCheck } from 'lucide-vue-next'
import type { JobItem, MatchDimensionScoreV2, MatchRequirementEvidenceV2, MatchRequirementResultV2 } from '@/types/job'

const props = defineProps<{ result?: Partial<JobItem> | Record<string, unknown> | null }>()

const source = computed<Record<string, any>>(() => (props.result || {}) as Record<string, any>)
const dimensions = computed<MatchDimensionScoreV2[]>(() => Array.isArray(source.value.dimensionScores) ? source.value.dimensionScores : [])
const requirements = computed<MatchRequirementResultV2[]>(() => Array.isArray(source.value.requirementResults) ? source.value.requirementResults : [])

const categoryLabels: Record<string, string> = {
  SKILL: '专业技能', PRACTICE: '项目/实践', EXPERIENCE: '工作经验',
  EDUCATION: '学历', CITY: '城市', QUALIFICATION: '证书/资格'
}

const importanceLabels: Record<string, string> = { HARD: '硬门槛', CORE: '核心', NORMAL: '普通', BONUS: '加分' }
const statusLabels: Record<string, string> = { SATISFIED: '已满足', PASS: '已通过', PARTIAL: '部分满足', REVIEW: '待确认', FAIL: '未通过', MISSING: '缺少证据' }

function categoryLabel(value?: string) {
  const key = String(value || '').toUpperCase()
  return categoryLabels[key] || value || '其他'
}

function importanceLabel(value?: string) {
  const key = String(value || '').toUpperCase()
  return importanceLabels[key] || value || '普通'
}

function statusLabel(value?: string) {
  const key = String(value || '').toUpperCase()
  return statusLabels[key] || value || '待确认'
}

function statusClass(value?: string) {
  const key = String(value || '').toUpperCase()
  if (key === 'SATISFIED' || key === 'PASS') return 'border-emerald-200 bg-emerald-50 text-emerald-700'
  if (key === 'FAIL' || key === 'MISSING') return 'border-red-200 bg-red-50 text-red-700'
  return 'border-amber-200 bg-amber-50 text-amber-700'
}

function dimensionGateStatus(category?: string) {
  const rows = requirements.value.filter(item => String(item.category || '').toUpperCase() === String(category || '').toUpperCase())
  const hardRows = rows.filter(item => String(item.importance || '').toUpperCase() === 'HARD')
  if (!hardRows.length) return { label: '不参与计分', className: 'text-[#747686]' }
  if (hardRows.some(item => ['FAIL', 'MISSING'].includes(String(item.fitStatus || '').toUpperCase()))) {
    return { label: '门槛未通过', className: 'text-red-600' }
  }
  if (hardRows.some(item => ['REVIEW', 'PARTIAL'].includes(String(item.fitStatus || '').toUpperCase()))) {
    return { label: '门槛待确认', className: 'text-amber-600' }
  }
  return { label: '门槛已通过', className: 'text-emerald-600' }
}

function tierLabel(value?: string) {
  const labels: Record<string, string> = { HARD_FAIL: '硬门槛失败', HARD_REVIEW: '硬门槛待确认', CORE_GAP: '核心能力有缺口', ELIGIBLE: '可正常推荐' }
  return labels[String(value || '').toUpperCase()] || value || '未分档'
}

function evidenceText(evidence: MatchRequirementEvidenceV2) {
  return String(evidence.sourceText || evidence.title || '未提供原文')
}

function evidenceStatus(evidence: MatchRequirementEvidenceV2) {
  const value = String(evidence.sourceStatus || '')
  if (value === 'AI_INFERRED') return 'AI 推断'
  if (value === 'RESUME_EXPLICIT') return '简历明确'
  if (value === 'USER_CONFIRMED') return '用户确认'
  if (value === 'ASSESSMENT_VERIFIED') return '测评确认'
  return value || '未标记'
}

function evidenceMatchLabel(evidence: MatchRequirementEvidenceV2) {
  if (evidence.matchField === 'SOURCE_TEXT') return '原文明确出现'
  if (evidence.matchField === 'STRUCTURED_SKILLS') return evidence.matchFieldLabel || '结构化技能字段命中'
  if (evidence.matchField === 'AI_INFERENCE') return 'AI 有限推断'
  if (evidence.matchField === 'GRAPH_RELATION') return 'Neo4j 关系辅助'
  if (evidence.matchField === 'EVIDENCE_TITLE') return '证据标题命中'
  return evidence.matchFieldLabel || '结构化提取'
}

function evidenceMatchClass(evidence: MatchRequirementEvidenceV2) {
  if (evidence.matchField === 'SOURCE_TEXT') return 'border-emerald-200 bg-emerald-50 text-emerald-700'
  if (evidence.matchField === 'STRUCTURED_SKILLS') return 'border-blue-200 bg-blue-50 text-blue-700'
  if (evidence.matchField === 'AI_INFERENCE') return 'border-amber-200 bg-amber-50 text-amber-700'
  if (evidence.matchField === 'GRAPH_RELATION') return 'border-violet-200 bg-violet-50 text-violet-700'
  return 'border-slate-200 bg-slate-50 text-slate-600'
}
</script>

<template>
  <section class="overflow-hidden rounded-lg border border-[#c4c5d7] bg-white">
    <header class="flex flex-wrap items-start justify-between gap-3 border-b border-[#e5e7eb] bg-[#f8f9ff] px-4 py-3">
      <div class="flex items-start gap-3">
        <div class="grid h-9 w-9 shrink-0 place-items-center rounded-md bg-[#e8efff] text-[#0037b0]"><ShieldCheck class="h-4 w-4" /></div>
        <div>
          <h4 class="text-[15px] font-semibold leading-6 text-[#121c2a]">岗位要求评分</h4>
          <p class="text-[11px] leading-4 text-[#6b7280]">按企业确认的岗位要求、证据与权重计算</p>
        </div>
      </div>
      <div class="text-right">
        <p class="text-[12px] font-semibold leading-5 text-[#0037b0]">{{ tierLabel(source.recommendationTier) }}</p>
      </div>
    </header>

    <div v-if="dimensions.length" class="border-b border-[#e5e7eb] px-4 py-4">
      <div class="mb-3 flex items-center gap-2"><Scale class="h-4 w-4 text-[#0037b0]" /><h5 class="text-[13px] font-semibold text-[#121c2a]">维度贡献</h5></div>
      <div class="grid gap-2 sm:grid-cols-2 xl:grid-cols-3">
        <div v-for="dimension in dimensions" :key="dimension.category" class="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-3 rounded-md border border-[#e5e7eb] px-3 py-2.5">
          <div class="min-w-0"><p class="truncate text-[12px] font-semibold text-[#121c2a]">{{ categoryLabel(dimension.category) }}</p><p class="text-[10px] text-[#747686]">权重 {{ Math.round(Number(dimension.weight || 0)) }}%</p></div>
          <div v-if="Number(dimension.weight || 0) > 0" class="text-right"><p class="font-mono text-[15px] font-bold text-[#0037b0]">{{ Number(dimension.score || 0).toFixed(1) }}</p><p class="text-[10px] text-[#747686]">贡献 {{ Number(dimension.contribution || 0).toFixed(1) }}</p></div>
          <div v-else class="text-right"><p class="text-[11px] font-semibold" :class="dimensionGateStatus(dimension.category).className">{{ dimensionGateStatus(dimension.category).label }}</p><p class="text-[10px] text-[#747686]">仅作准入判断</p></div>
        </div>
      </div>
    </div>

    <div class="px-4 py-4">
      <div class="mb-3 flex items-center justify-between gap-3"><div class="flex items-center gap-2"><FileSearch class="h-4 w-4 text-[#0037b0]" /><h5 class="text-[13px] font-semibold text-[#121c2a]">要求与证据</h5></div><span class="text-[11px] text-[#747686]">{{ requirements.length }} 项</span></div>
      <div v-if="requirements.length" class="divide-y divide-[#e5e7eb] border-y border-[#e5e7eb]">
        <details v-for="requirement in requirements" :key="String(requirement.requirementId || requirement.requirementText)" class="group py-3">
          <summary class="grid cursor-pointer list-none grid-cols-[minmax(0,1fr)_auto] items-center gap-3">
            <div class="min-w-0">
              <div class="flex flex-wrap items-center gap-1.5"><span class="rounded border border-[#d9e3f6] bg-[#f8f9ff] px-1.5 py-0.5 text-[10px] font-semibold text-[#434655]">{{ importanceLabel(requirement.importance) }}</span><span class="text-[10px] font-medium text-[#747686]">{{ categoryLabel(requirement.category) }} · 内部权重 {{ Math.round(Number(requirement.localWeight || 0)) }}%</span></div>
              <p class="mt-1 break-words text-[13px] font-semibold leading-5 text-[#121c2a]">{{ requirement.requirementText }}</p>
            </div>
            <div class="text-right"><span class="inline-flex rounded border px-2 py-0.5 text-[10px] font-semibold" :class="statusClass(requirement.fitStatus)">{{ statusLabel(requirement.fitStatus) }}</span><p class="mt-1 font-mono text-[15px] font-bold text-[#0037b0]">{{ Number(requirement.fitScore || 0).toFixed(1) }}</p></div>
          </summary>
          <div class="mt-3 space-y-2 border-l-2 border-[#d9e3f6] pl-3 text-[12px] leading-5 text-[#434655]">
            <p v-if="requirement.explanation">{{ requirement.explanation }}</p>
            <p v-if="requirement.gapDescription" class="text-[#9f1239]">{{ requirement.gapDescription }}</p>
            <div v-for="evidence in requirement.evidences || []" :key="String(evidence.evidenceId || evidenceText(evidence))" class="rounded-md border border-[#e2e8f0] bg-[#f8fafc] px-3 py-2.5">
              <div class="mb-1.5 flex flex-wrap items-center gap-2 text-[10px] font-semibold text-[#64748b]">
                <span class="rounded border px-1.5 py-0.5" :class="evidenceMatchClass(evidence)">{{ evidenceMatchLabel(evidence) }}</span>
                <span>{{ evidenceStatus(evidence) }}</span><span>{{ evidence.relationType || '证据关联' }}</span><span>证据分 {{ Number(evidence.score || 0).toFixed(1) }}</span>
              </div>
              <div v-if="evidence.matchField === 'STRUCTURED_SKILLS'" class="mb-2 rounded border border-blue-200 bg-blue-50 px-2.5 py-2 text-[11px] leading-5 text-blue-800">
                <p><strong>命中字段：</strong>{{ evidence.structuredPath || 'skills' }}</p>
                <p><strong>命中值：</strong><mark class="rounded bg-amber-200 px-1 text-amber-900">{{ evidence.matchedSkill || requirement.canonicalTarget }}</mark></p>
                <p v-if="evidence.structuredSkills?.length"><strong>字段内容：</strong>{{ evidence.structuredSkills.join('、') }}</p>
              </div>
              <p v-if="evidence.sourceText" class="break-words border-l-2 border-blue-300 pl-2.5 text-[#334155]">{{ evidence.sourceText }}</p>
              <p v-else class="break-words text-[#334155]">{{ evidence.description || evidence.title || '未提供上下文' }}</p>
            </div>
            <p v-if="!(requirement.evidences || []).length" class="text-[#92400e]">当前没有可用原文证据。</p>
          </div>
        </details>
      </div>
      <p v-else class="rounded-md bg-[#f8fafc] px-3 py-4 text-center text-[12px] text-[#747686]">当前结果未返回要求级明细。</p>
    </div>
  </section>
</template>

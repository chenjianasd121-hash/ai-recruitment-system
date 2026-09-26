<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElDialog } from 'element-plus'
import 'element-plus/es/components/dialog/style/css'
import { Download, Eye, Gavel, Lock, Network, ShieldCheck, TriangleAlert } from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'

const supplements = ref<Record<string, any>>({ riskCards: [], auditLogs: [], riskNetwork: [], health: {} })
const auditLogs = ref<Record<string, any>[]>([])
const auditListTotal = ref(0)
const summaryLoading = ref(false)
const summaryError = ref('')
const auditTableLoading = ref(false)
const auditTableError = ref('')
const allAuditsLoaded = ref(false)
const featureDialogVisible = ref(false)
const featureDialogTitle = ref('功能暂时未完善')
const featureDialogContent = ref('该功能暂时未完善。')
const detailDialogVisible = ref(false)
const selectedAudit = ref<Record<string, any>>({})

const riskCards = computed(() => supplements.value.riskCards || [])
const logs = computed(() => auditLogs.value)
const tableBusy = computed(() => summaryLoading.value || auditTableLoading.value)
const tableError = computed(() => summaryError.value || auditTableError.value)
const tableFooterText = computed(() => {
  if (tableError.value) return '请求失败'
  if (tableBusy.value) return '加载中'
  const total = auditListTotal.value || logs.value.length
  return allAuditsLoaded.value ? `共 ${total} 条` : `最近 ${logs.value.length} 条`
})

const statusClass = (tone: string) => {
  if (tone === 'success' || tone === 'green') return 'bg-emerald-50 text-emerald-600'
  if (tone === 'warning' || tone === 'amber') return 'bg-amber-50 text-amber-600'
  if (tone === 'error' || tone === 'red' || tone === 'danger') return 'bg-red-50 text-red-600'
  return 'bg-blue-50 text-primary'
}

const openFeatureDialog = (title: string, content: string) => {
  featureDialogTitle.value = title
  featureDialogContent.value = content
  featureDialogVisible.value = true
}

const loadAuditSummary = async () => {
  summaryLoading.value = true
  summaryError.value = ''
  auditTableError.value = ''
  try {
    const data = await adminApi.enterpriseAuditSupplements() as Record<string, any>
    supplements.value = data
    auditLogs.value = Array.isArray(data.auditLogs) ? data.auditLogs : []
    auditListTotal.value = auditLogs.value.length
    allAuditsLoaded.value = false
  } catch {
    summaryError.value = '请求失败'
    supplements.value = { riskCards: [], auditLogs: [], riskNetwork: [], health: {} }
    auditLogs.value = []
    auditListTotal.value = 0
  } finally {
    summaryLoading.value = false
  }
}

const loadAllAudits = async () => {
  if (auditTableLoading.value || allAuditsLoaded.value) return
  auditTableLoading.value = true
  auditTableError.value = ''
  try {
    await refreshAllAudits()
  } catch {
    auditLogs.value = []
    auditListTotal.value = 0
    auditTableError.value = '请求失败'
  } finally {
    auditTableLoading.value = false
  }
}

const exportAuditReport = async () => {
  if (summaryLoading.value || auditTableLoading.value) return
  if (tableError.value) {
    openFeatureDialog('导出报表', '当前审计数据请求失败，暂时无法导出。')
    return
  }
  let exportRows = logs.value
  try {
    if (!allAuditsLoaded.value) {
      auditTableLoading.value = true
      exportRows = await refreshAllAudits()
    }
  } catch {
    auditTableError.value = '请求失败'
    openFeatureDialog('导出报表', '当前审计数据请求失败，暂时无法导出。')
    return
  } finally {
    auditTableLoading.value = false
  }

  if (!exportRows.length) {
    openFeatureDialog('导出报表', '暂无可导出的企业审计记录。')
    return
  }

  const headers = ['审计编号', '企业名称', '审计类型', '状态', '更新时间', '审核人', '风险分类', '风险分数', '数据来源']
  const rows = exportRows.map((row) => [
    row.auditId || '',
    row.enterpriseName || row.enterprise || '',
    row.type || row.auditType || '',
    row.status || '',
    row.time || row.updatedAt || '',
    row.auditor || '',
    row.riskCategory || '',
    row.riskScore ?? '',
    row.dataSource || ''
  ])
  const csv = [headers, ...rows].map((row) => row.map(quoteCsv).join(',')).join('\r\n')
  const blob = new Blob([`\ufeff${csv}`], { type: 'text/csv;charset=utf-8;' })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = `enterprise-audit-${timestampForFile()}.csv`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(link.href)
}

const refreshAllAudits = async () => {
  const page = await adminApi.enterpriseAudits({ pageNum: 1, pageSize: 100 })
  auditLogs.value = page.records as Record<string, any>[]
  auditListTotal.value = Number(page.total || auditLogs.value.length)
  allAuditsLoaded.value = true
  return auditLogs.value
}

const openAuditDetail = (row: Record<string, any>) => {
  selectedAudit.value = row
  detailDialogVisible.value = true
}

const quoteCsv = (value: unknown) => {
  const text = String(value ?? '')
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

const timestampForFile = () => {
  const now = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

onMounted(loadAuditSummary)
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto w-full max-w-[1440px] flex-1 p-8">
      <div class="mb-6 flex items-center justify-between">
        <div>
          <h2 class="font-headline text-2xl font-extrabold text-slate-950">企业审计概览</h2>
          <p class="mt-1 text-sm text-slate-500">监控和审计平台各企业的合规性与安全状态</p>
        </div>
        <div class="flex gap-3">
          <button class="flex items-center gap-2 rounded-lg border border-gray-200 bg-white px-4 py-2 text-xs font-bold text-slate-600 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-50" :disabled="summaryLoading || auditTableLoading" @click="exportAuditReport"><Download class="h-4 w-4" />导出报表</button>
        </div>
      </div>

      <div class="mb-8 grid grid-cols-1 gap-6 md:grid-cols-2 lg:grid-cols-4">
        <div v-if="summaryLoading" class="rounded-xl border border-gray-100 bg-white p-5 text-sm font-bold text-primary shadow-sm md:col-span-2 lg:col-span-4">加载企业审计数据...</div>
        <div v-else-if="summaryError" class="rounded-xl border border-red-100 bg-red-50 p-5 text-sm font-bold text-red-600 shadow-sm md:col-span-2 lg:col-span-4">请求失败</div>
        <template v-else>
          <div v-for="card in riskCards" :key="card.title" class="rounded-xl border border-gray-100 bg-white p-5 shadow-sm">
            <div class="mb-3 flex items-center justify-between">
              <div class="grid h-9 w-9 place-items-center rounded-lg" :class="statusClass(card.tone)">
                <ShieldCheck v-if="card.tone === 'green'" class="h-5 w-5" />
                <TriangleAlert v-else-if="card.tone === 'amber' || card.tone === 'red'" class="h-5 w-5" />
                <Gavel v-else class="h-5 w-5" />
              </div>
              <span class="text-xs font-bold" :class="card.tone === 'red' ? 'text-red-500' : card.tone === 'amber' ? 'text-amber-600' : card.tone === 'green' ? 'text-emerald-600' : 'text-emerald-600'">{{ card.trend }}</span>
            </div>
            <h3 class="text-sm font-medium text-slate-500">{{ card.title }}</h3>
            <p class="mt-1 text-2xl font-bold text-slate-950">{{ card.value }}</p>
          </div>
        </template>
      </div>

      <div class="grid grid-cols-12 gap-6">
        <section class="col-span-12 flex flex-col overflow-hidden rounded-xl border border-gray-100 bg-white shadow-sm lg:col-span-8">
          <div class="flex items-center justify-between border-b border-gray-50 p-6">
            <h3 class="font-headline text-lg font-extrabold text-slate-950">最近审计日志</h3>
            <button v-if="!allAuditsLoaded && !summaryError" class="text-sm font-bold text-primary hover:underline disabled:cursor-not-allowed disabled:opacity-50" :disabled="auditTableLoading" @click="loadAllAudits">{{ auditTableLoading ? '加载中...' : '查看全部' }}</button>
            <span v-else class="text-sm font-bold text-slate-500">共 {{ auditListTotal || logs.length }} 条</span>
          </div>
          <div class="overflow-x-auto">
            <table class="w-full text-left">
              <thead><tr class="bg-gray-50/50 text-xs font-bold uppercase tracking-wider text-slate-500"><th class="px-6 py-4">企业名称</th><th class="px-6 py-4">审计类型</th><th class="px-6 py-4">状态</th><th class="px-6 py-4">更新时间</th><th class="px-6 py-4">审核人</th><th class="px-6 py-4 text-right">详情</th></tr></thead>
              <tbody class="divide-y divide-gray-50">
                <tr v-if="tableBusy"><td colspan="6" class="px-6 py-10 text-center text-sm font-bold text-primary">加载企业审计数据...</td></tr>
                <tr v-else-if="tableError"><td colspan="6" class="px-6 py-10 text-center text-sm font-bold text-red-600">请求失败</td></tr>
                <tr v-else-if="!logs.length"><td colspan="6" class="px-6 py-10 text-center text-sm font-bold text-slate-500">暂无审计记录</td></tr>
                <template v-else>
                  <tr v-for="log in logs" :key="log.auditId || `${log.enterpriseName || log.enterprise}-${log.time}`" class="transition hover:bg-gray-50/50">
                    <td class="px-6 py-4"><div class="flex items-center gap-3"><div class="grid h-8 w-8 place-items-center rounded bg-primary/5 text-xs font-bold text-primary">{{ log.code }}</div><span class="text-sm font-bold text-slate-950">{{ log.enterpriseName || log.enterprise }}</span></div></td>
                    <td class="px-6 py-4 text-sm text-slate-700">{{ log.type }}</td>
                    <td class="px-6 py-4"><span class="rounded-full px-2.5 py-1 text-[11px] font-bold" :class="statusClass(log.tone)">{{ log.status }}</span></td>
                    <td class="px-6 py-4 text-sm text-slate-500">{{ log.time }}</td>
                    <td class="px-6 py-4 text-sm text-slate-700">{{ log.auditor }}</td>
                    <td class="px-6 py-4 text-right">
                      <button class="inline-flex items-center gap-1 rounded-md px-2.5 py-1.5 text-xs font-bold text-primary transition hover:bg-primary/5" @click="openAuditDetail(log)">
                        <Eye class="h-4 w-4" />查看
                      </button>
                    </td>
                  </tr>
                </template>
              </tbody>
            </table>
          </div>
          <div class="flex justify-center border-t border-gray-50 bg-gray-50/30 p-4 text-xs font-medium" :class="tableError ? 'text-red-600' : 'text-slate-500'">{{ tableFooterText }}</div>
        </section>

        <section class="col-span-12 flex flex-col gap-6 lg:col-span-4">
          <div class="flex h-full flex-col rounded-xl border border-gray-100 bg-white p-6 shadow-sm">
            <div class="mb-6 flex items-center justify-between"><h3 class="font-headline text-lg font-extrabold text-slate-950">风险分布网络</h3></div>
            <div v-if="summaryLoading" class="flex min-h-[320px] flex-1 items-center justify-center text-sm font-bold text-primary">加载企业审计数据...</div>
            <div v-else-if="summaryError" class="flex min-h-[320px] flex-1 items-center justify-center rounded-lg bg-red-50 text-sm font-bold text-red-600">请求失败</div>
            <div v-else class="relative flex min-h-[320px] flex-1 items-center justify-center">
              <div class="relative flex h-64 w-64 items-center justify-center rounded-full border-2 border-dashed border-primary/20">
                <div class="relative z-10 flex h-24 w-24 flex-col items-center justify-center rounded-full border border-primary/30 bg-primary/10 p-2 text-center shadow-inner"><ShieldCheck class="h-8 w-8 text-primary" /><span class="mt-1 text-[10px] font-bold text-primary">核心合规</span></div>
                <div class="absolute -top-4 left-1/2 flex -translate-x-1/2 flex-col items-center"><div class="mb-1 grid h-12 w-12 place-items-center rounded-xl border-2 border-emerald-500 bg-white shadow-md"><Lock class="h-5 w-5 text-emerald-500" /></div><span class="rounded-full bg-white px-2 py-0.5 text-[10px] font-bold text-slate-500 shadow-sm">数据安全</span></div>
                <div class="absolute -bottom-4 left-1/2 flex -translate-x-1/2 flex-col items-center"><div class="mb-1 grid h-12 w-12 place-items-center rounded-xl border-2 border-primary bg-white shadow-md"><Gavel class="h-5 w-5 text-primary" /></div><span class="rounded-full bg-white px-2 py-0.5 text-[10px] font-bold text-slate-500 shadow-sm">法律合规</span></div>
                <div class="absolute -left-8 top-1/4 flex flex-col items-center"><div class="mb-1 grid h-12 w-12 place-items-center rounded-xl border-2 border-red-500 bg-white shadow-md"><TriangleAlert class="h-5 w-5 text-red-500" /></div><span class="rounded-full bg-white px-2 py-0.5 text-[10px] font-bold text-slate-500 shadow-sm">隐私保护</span></div>
                <div class="absolute -right-8 top-1/4 flex flex-col items-center"><div class="mb-1 grid h-12 w-12 place-items-center rounded-xl border-2 border-amber-500 bg-white shadow-md"><Network class="h-5 w-5 text-amber-500" /></div><span class="rounded-full bg-white px-2 py-0.5 text-[10px] font-bold text-slate-500 shadow-sm">供应链</span></div>
              </div>
            </div>
            <div v-if="!summaryLoading && !summaryError" class="mt-6 space-y-4">
              <div class="flex items-center justify-between text-xs"><span class="font-medium text-slate-500">综合合规健康度</span><span class="font-bold text-primary">{{ supplements.health?.score }}%</span></div>
              <div class="h-1.5 overflow-hidden rounded-full bg-gray-100"><div class="h-full rounded-full bg-primary" :style="{ width: `${supplements.health?.score || 92}%` }" /></div>
              <div class="grid grid-cols-2 gap-4 pt-2"><div class="rounded-lg bg-gray-50 p-3"><p class="mb-1 text-[10px] font-bold text-slate-500">最高风险项</p><p class="text-xs font-bold text-red-500">{{ supplements.health?.highestRisk }}</p></div><div class="rounded-lg bg-gray-50 p-3"><p class="mb-1 text-[10px] font-bold text-slate-500">近期趋势</p><p class="text-xs font-bold text-emerald-600">{{ supplements.health?.trend }}</p></div></div>
            </div>
          </div>
        </section>
      </div>
    </div>

    <ElDialog v-model="featureDialogVisible" :title="featureDialogTitle" width="430px" align-center>
      <div class="py-2 text-sm font-medium leading-6 text-slate-700">{{ featureDialogContent }}</div>
      <template #footer>
        <button class="rounded-lg bg-primary px-5 py-2 text-sm font-bold text-white hover:bg-primary/90" @click="featureDialogVisible = false">知道了</button>
      </template>
    </ElDialog>

    <ElDialog v-model="detailDialogVisible" title="企业审计详情" width="560px" align-center>
      <div class="space-y-4 text-sm text-slate-700">
        <div class="grid grid-cols-2 gap-3">
          <div class="rounded-lg bg-slate-50 p-3"><p class="text-xs font-bold text-slate-500">审计编号</p><p class="mt-1 font-bold text-slate-950">{{ selectedAudit.auditId || '-' }}</p></div>
          <div class="rounded-lg bg-slate-50 p-3"><p class="text-xs font-bold text-slate-500">企业名称</p><p class="mt-1 font-bold text-slate-950">{{ selectedAudit.enterpriseName || selectedAudit.enterprise || '-' }}</p></div>
          <div class="rounded-lg bg-slate-50 p-3"><p class="text-xs font-bold text-slate-500">审计类型</p><p class="mt-1 font-bold text-slate-950">{{ selectedAudit.type || selectedAudit.auditType || '-' }}</p></div>
          <div class="rounded-lg bg-slate-50 p-3"><p class="text-xs font-bold text-slate-500">审核状态</p><p class="mt-1 font-bold text-slate-950">{{ selectedAudit.status || '-' }}</p></div>
          <div class="rounded-lg bg-slate-50 p-3"><p class="text-xs font-bold text-slate-500">风险分类</p><p class="mt-1 font-bold text-slate-950">{{ selectedAudit.riskCategory || '-' }}</p></div>
          <div class="rounded-lg bg-slate-50 p-3"><p class="text-xs font-bold text-slate-500">风险分数</p><p class="mt-1 font-bold text-slate-950">{{ selectedAudit.riskScore ?? '-' }}</p></div>
          <div class="rounded-lg bg-slate-50 p-3"><p class="text-xs font-bold text-slate-500">更新时间</p><p class="mt-1 font-bold text-slate-950">{{ selectedAudit.time || selectedAudit.updatedAt || '-' }}</p></div>
          <div class="rounded-lg bg-slate-50 p-3"><p class="text-xs font-bold text-slate-500">审核人</p><p class="mt-1 font-bold text-slate-950">{{ selectedAudit.auditor || '-' }}</p></div>
        </div>
        <p class="rounded-lg bg-blue-50 px-3 py-2 text-xs font-semibold leading-5 text-primary">当前详情来自企业资料与账号审核状态实时聚合；材料核验清单、人工审核记录和完整风险模型后续由审计日志表补齐。</p>
      </div>
      <template #footer>
        <button class="rounded-lg bg-primary px-5 py-2 text-sm font-bold text-white hover:bg-primary/90" @click="detailDialogVisible = false">关闭</button>
      </template>
    </ElDialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Download, Plus, RefreshCw, Search, Trash2, X } from 'lucide-vue-next'
import { adminApi } from '@/services/api/adminApi'
import { authApi } from '@/services/api/authApi'

type UserForm = {
  username: string
  password: string
  displayName: string
  email: string
  phone: string
  userRole: string
  status: string
}

const rows = ref<Record<string, any>[]>([])
const loading = ref(false)
const saving = ref(false)
const tableError = ref('')
const notice = ref('')
const actionUserId = ref<string | number | null>(null)
const bulkAction = ref('')
const keyword = ref('')
const roleFilter = ref('')
const statusFilter = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const selectedIds = ref<Set<string | number>>(new Set())
const currentUserId = ref<string | number | null>(null)
const modalOpen = ref(false)
const deleteConfirmOpen = ref(false)
const editingUser = ref<Record<string, any> | null>(null)
const formError = ref('')
const form = ref<UserForm>({
  username: '',
  password: '',
  displayName: '',
  email: '',
  phone: '',
  userRole: 'PERSONAL',
  status: 'ENABLED'
})

const displayRows = computed<Record<string, any>[]>(() => rows.value.map((row) => ({
  ...row,
  name: row.displayName || row.name || row.username || '-',
  email: row.email || row.username || '-',
  roleLabel: row.roleLabel || roleLabel(row.userRole || row.role),
  department: row.department || '-',
  statusLabel: row.statusLabel || statusLabel(row.status),
  lastLogin: row.lastLoginAt || row.lastLogin || '-',
  initials: String(row.username || row.displayName || row.name || 'U').slice(0, 2).toUpperCase()
})))

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
const selectedCount = computed(() => selectedIds.value.size)
const currentStart = computed(() => total.value === 0 ? 0 : (pageNum.value - 1) * pageSize.value + 1)
const currentEnd = computed(() => Math.min(total.value, (pageNum.value - 1) * pageSize.value + displayRows.value.length))
const visiblePageNumbers = computed(() => {
  const pages = totalPages.value
  const start = Math.max(1, Math.min(pageNum.value - 1, pages - 2))
  return Array.from({ length: Math.min(3, pages) }, (_, index) => start + index)
})
const selectableRows = computed(() => displayRows.value.filter((row) => !isCurrentUser(row)))
const allCurrentSelected = computed(() => selectableRows.value.length > 0 && selectableRows.value.every((row) => selectedIds.value.has(userIdOf(row))))
const editingCurrentUser = computed(() => editingUser.value ? isCurrentUser(editingUser.value) : false)

const roleClass = (role: string) => {
  if (!role) return 'bg-gray-100 text-gray-600'
  if (role.includes('管理员') || role.includes('ADMIN')) return 'bg-blue-50 text-blue-600'
  if (role.includes('企业') || role.includes('ENTERPRISE')) return 'bg-emerald-50 text-emerald-600'
  return 'bg-gray-100 text-gray-600'
}

const roleLabel = (role: string) => {
  if (role === 'ADMIN') return '管理员'
  if (role === 'ENTERPRISE' || role === 'COMPANY') return '企业用户'
  if (role === 'PERSONAL' || role === 'PERSON') return '个人用户'
  return role || '-'
}

const statusLabel = (status: string) => {
  if (status === 'DISABLED') return '已禁用'
  if (status === 'PENDING') return '待激活'
  if (status === 'LOCKED') return '已锁定'
  if (status === 'DELETED') return '已删除'
  return '启用'
}

const userIdOf = (row: Record<string, any>) => row.userId || row.id
const isCurrentUserId = (id: string | number) => String(id) === String(currentUserId.value)
const isCurrentUser = (row: Record<string, any>) => isCurrentUserId(userIdOf(row))
const isDisabled = (row: Record<string, any>) => row.status === 'DISABLED' || row.statusLabel === '已禁用'

const notify = (message: string) => {
  notice.value = message
  window.setTimeout(() => {
    if (notice.value === message) notice.value = ''
  }, 2400)
}

const loadUsers = async () => {
  loading.value = true
  tableError.value = ''
  try {
    const userPage = await adminApi.users({
      keyword: keyword.value,
      userRole: roleFilter.value,
      status: statusFilter.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })
    rows.value = userPage.records as Record<string, any>[]
    total.value = Number(userPage.total || rows.value.length)
    if (pageNum.value > totalPages.value) {
      pageNum.value = totalPages.value
      await loadUsers()
      return
    }
    selectedIds.value = new Set()
  } catch {
    rows.value = []
    total.value = 0
    selectedIds.value = new Set()
    tableError.value = '请求失败'
  } finally {
    loading.value = false
  }
}

const loadCurrentUser = async () => {
  try {
    const me = await authApi.getMe()
    currentUserId.value = me.userId
  } catch {
    currentUserId.value = null
  }
}

const goLogin = () => {
  localStorage.removeItem('tg_access_token')
  window.location.href = '/admin-login'
}

const reloadFromFirstPage = async () => {
  pageNum.value = 1
  await loadUsers()
}

const goPage = async (page: number) => {
  if (page < 1 || page > totalPages.value || page === pageNum.value) return
  pageNum.value = page
  await loadUsers()
}

const toggleUserStatus = async (row: Record<string, any>) => {
  const userId = userIdOf(row)
  if (!userId) return
  if (isCurrentUser(row) && !isDisabled(row)) {
    notify('当前登录用户不能被禁用')
    return
  }
  actionUserId.value = userId
  tableError.value = ''
  try {
    await adminApi.updateUserStatus(userId, isDisabled(row) ? 'ENABLED' : 'DISABLED')
    notify('操作成功')
    await loadUsers()
  } catch {
    tableError.value = '请求失败'
  } finally {
    actionUserId.value = null
  }
}

const setSelected = (row: Record<string, any>, checked: boolean) => {
  const next = new Set(selectedIds.value)
  const userId = userIdOf(row)
  if (isCurrentUserId(userId)) {
    notify('当前登录用户不能参与批量操作')
    selectedIds.value = next
    return
  }
  if (checked) next.add(userId)
  else next.delete(userId)
  selectedIds.value = next
}

const toggleSelectAll = (checked: boolean) => {
  const next = new Set(selectedIds.value)
  selectableRows.value.forEach((row) => {
    const userId = userIdOf(row)
    if (checked) next.add(userId)
    else next.delete(userId)
  })
  selectedIds.value = next
}

const bulkUpdateStatus = async (status: 'ENABLED' | 'DISABLED') => {
  if (!selectedIds.value.size) return
  const ids = [...selectedIds.value].filter((id) => !isCurrentUserId(id))
  if (!ids.length) {
    notify('当前登录用户不能被禁用')
    selectedIds.value = new Set()
    return
  }
  bulkAction.value = status
  tableError.value = ''
  try {
    const results = await Promise.allSettled(ids.map((id) => adminApi.updateUserStatus(id, status)))
    const successCount = results.filter((item) => item.status === 'fulfilled').length
    if (!successCount) tableError.value = '请求失败'
    else notify(status === 'ENABLED' ? `已批量启用 ${successCount} 个用户` : `已批量禁用 ${successCount} 个用户`)
    await loadUsers()
  } catch {
    tableError.value = '请求失败'
  } finally {
    bulkAction.value = ''
  }
}

const openDeleteConfirm = () => {
  if (!selectedIds.value.size) return
  deleteConfirmOpen.value = true
}

const closeDeleteConfirm = () => {
  if (bulkAction.value) return
  deleteConfirmOpen.value = false
}

const bulkDelete = async () => {
  if (!selectedIds.value.size) return
  const ids = [...selectedIds.value].filter((id) => !isCurrentUserId(id))
  if (!ids.length) {
    notify('当前登录用户不能删除')
    selectedIds.value = new Set()
    deleteConfirmOpen.value = false
    return
  }
  bulkAction.value = 'DELETE'
  tableError.value = ''
  try {
    const results = await Promise.allSettled(ids.map((id) => adminApi.deleteUser(id)))
    const successCount = results.filter((item) => item.status === 'fulfilled').length
    if (!successCount) tableError.value = '请求失败'
    else notify(`已删除 ${successCount} 个用户`)
    deleteConfirmOpen.value = false
    await loadUsers()
  } catch {
    tableError.value = '请求失败'
  } finally {
    bulkAction.value = ''
  }
}

const openCreate = () => {
  editingUser.value = null
  formError.value = ''
  form.value = {
    username: '',
    password: '',
    displayName: '',
    email: '',
    phone: '',
    userRole: 'PERSONAL',
    status: 'ENABLED'
  }
  modalOpen.value = true
}

const openEdit = (row: Record<string, any>) => {
  editingUser.value = row
  formError.value = ''
  form.value = {
    username: row.username || '',
    password: '',
    displayName: row.displayName || row.name || '',
    email: row.email || '',
    phone: row.phone || '',
    userRole: row.userRole === 'PERSON' ? 'PERSONAL' : row.userRole || 'PERSONAL',
    status: row.status || 'ENABLED'
  }
  modalOpen.value = true
}

const closeModal = () => {
  modalOpen.value = false
}

const saveUser = async () => {
  formError.value = ''
  if (!form.value.username.trim()) {
    formError.value = '用户名不能为空'
    return
  }
  if (!editingUser.value && !form.value.password.trim()) {
    formError.value = '密码不能为空'
    return
  }
  saving.value = true
  try {
    const payload: Record<string, unknown> = { ...form.value }
    if (editingUser.value && !form.value.password.trim()) delete payload.password
    if (editingUser.value) await adminApi.updateUser(userIdOf(editingUser.value), payload)
    else await adminApi.createUser(payload)
    modalOpen.value = false
    notify(editingUser.value ? '用户已更新' : '用户已创建')
    await loadUsers()
  } catch (error) {
    formError.value = error instanceof Error ? error.message : '请求失败'
  } finally {
    saving.value = false
  }
}

const exportUsers = async () => {
  tableError.value = ''
  try {
    const page = await adminApi.users({
      keyword: keyword.value,
      userRole: roleFilter.value,
      status: statusFilter.value,
      pageNum: 1,
      pageSize: 100
    })
    const records = (page.records as Record<string, any>[]).map((row) => ({
      用户名: row.username || '',
      姓名: row.displayName || row.name || '',
      邮箱: row.email || '',
      手机: row.phone || '',
      角色: row.roleLabel || roleLabel(row.userRole || row.role),
      状态: row.statusLabel || statusLabel(row.status),
      创建时间: row.createdAt || '',
      最后登录: row.lastLoginAt || ''
    }))
    const headers = Object.keys(records[0] || { 用户名: '', 姓名: '', 邮箱: '', 手机: '', 角色: '', 状态: '', 创建时间: '', 最后登录: '' })
    const csv = [
      headers.join(','),
      ...records.map((record) => headers.map((header) => csvCell(record[header as keyof typeof record])).join(','))
    ].join('\r\n')
    const blob = new Blob([`\uFEFF${csv}`], { type: 'text/csv;charset=utf-8;' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `admin-users-${new Date().toISOString().slice(0, 10)}.csv`
    link.click()
    URL.revokeObjectURL(url)
    notify('导出完成')
  } catch {
    tableError.value = '请求失败'
  }
}

const csvCell = (value: unknown) => {
  const text = String(value ?? '')
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

onMounted(async () => {
  await loadCurrentUser()
  await loadUsers()
})
</script>

<template>
  <div class="flex min-h-[calc(100vh-56px)] flex-col bg-[#f8fafc]">
    <div class="mx-auto flex w-full max-w-[1440px] flex-1 flex-col p-8">
      <div class="mb-8 flex items-center justify-between">
        <div>
          <h2 class="font-headline text-3xl font-extrabold leading-tight tracking-tight text-slate-950">用户管理</h2>
          <p class="mt-1.5 text-[13px] font-medium text-slate-600">管理系统内的所有用户账号及权限分配。</p>
        </div>
        <div class="flex items-center gap-3">
          <button class="flex items-center gap-2 rounded-lg border border-gray-100 bg-white px-5 py-2.5 text-sm font-bold text-slate-950 shadow-sm transition hover:bg-gray-50" @click="exportUsers">
            <Download class="h-[18px] w-[18px]" />
            导出数据
          </button>
          <button class="flex items-center gap-2.5 rounded-lg bg-primary px-5 py-2.5 text-sm font-bold text-white shadow-md shadow-blue-900/10 transition hover:opacity-90" @click="openCreate">
            <Plus class="h-[18px] w-[18px]" />
            添加新用户
          </button>
        </div>
      </div>

      <div v-if="notice" class="mb-4 rounded-lg border border-emerald-100 bg-emerald-50 px-4 py-2 text-sm font-bold text-emerald-700">{{ notice }}</div>

      <div class="flex flex-1 flex-col rounded-xl border border-gray-100 bg-white shadow-sm">
        <div class="flex flex-col items-center justify-between gap-4 border-b border-gray-100 p-5 md:flex-row">
          <div class="flex w-full flex-wrap items-center gap-3 md:w-auto">
            <div class="group relative min-w-[200px] flex-1">
              <Search class="pointer-events-none absolute left-3 top-1/2 h-[18px] w-[18px] -translate-y-1/2 text-gray-400" />
              <input v-model="keyword" class="block w-full rounded-lg border-none bg-gray-50 py-1.5 pl-9 pr-3 text-sm placeholder-gray-400 transition focus:ring-1 focus:ring-primary/20" placeholder="搜索用户名、邮箱..." @keydown.enter="reloadFromFirstPage" />
            </div>
            <select v-model="roleFilter" class="rounded-lg border-none bg-gray-50 py-1.5 pl-3 pr-10 text-sm transition focus:ring-1 focus:ring-primary/20" @change="reloadFromFirstPage">
              <option value="">所有角色</option>
              <option value="ADMIN">管理员</option>
              <option value="ENTERPRISE">企业用户</option>
              <option value="PERSONAL">个人用户</option>
            </select>
            <select v-model="statusFilter" class="rounded-lg border-none bg-gray-50 py-1.5 pl-3 pr-10 text-sm transition focus:ring-1 focus:ring-primary/20" @change="reloadFromFirstPage">
              <option value="">所有状态</option>
              <option value="ENABLED">启用</option>
              <option value="DISABLED">禁用</option>
            </select>
          </div>
          <div class="flex items-center gap-2 text-slate-500">
            <button class="rounded-lg border border-transparent p-1.5 transition hover:border-gray-100 hover:bg-gray-50" title="刷新" @click="loadUsers"><RefreshCw class="h-5 w-5" /></button>
          </div>
        </div>

        <div v-if="selectedCount" class="flex flex-wrap items-center gap-3 border-b border-blue-50 bg-blue-50/60 px-5 py-3 text-sm">
          <span class="font-bold text-slate-700">已选 {{ selectedCount }} 项</span>
          <button class="rounded-md bg-emerald-600 px-3 py-1.5 text-xs font-bold text-white disabled:opacity-50" :disabled="!!bulkAction" @click="bulkUpdateStatus('ENABLED')">批量启用</button>
          <button class="rounded-md bg-amber-600 px-3 py-1.5 text-xs font-bold text-white disabled:opacity-50" :disabled="!!bulkAction" @click="bulkUpdateStatus('DISABLED')">批量禁用</button>
          <button class="inline-flex items-center gap-1 rounded-md bg-red-600 px-3 py-1.5 text-xs font-bold text-white disabled:opacity-50" :disabled="!!bulkAction" @click="openDeleteConfirm"><Trash2 class="h-3.5 w-3.5" />删除</button>
        </div>

        <div class="overflow-x-auto">
          <table class="w-full border-collapse text-left">
            <thead>
              <tr class="border-b border-gray-100 bg-slate-50/50 text-slate-600">
                <th class="w-12 p-4"><input class="rounded border-gray-300 text-primary focus:ring-primary" type="checkbox" :checked="allCurrentSelected" @change="toggleSelectAll(($event.target as HTMLInputElement).checked)" /></th>
                <th class="px-4 py-3.5 text-[11px] font-bold uppercase tracking-wider">用户信息</th>
                <th class="px-4 py-3.5 text-[11px] font-bold uppercase tracking-wider">角色</th>
                <th class="px-4 py-3.5 text-[11px] font-bold uppercase tracking-wider">部门</th>
                <th class="px-4 py-3.5 text-[11px] font-bold uppercase tracking-wider">状态</th>
                <th class="px-4 py-3.5 text-[11px] font-bold uppercase tracking-wider">最后登录</th>
                <th class="px-4 py-3.5 text-right text-[11px] font-bold uppercase tracking-wider">操作</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-gray-50 text-sm">
              <tr v-if="loading">
                <td colspan="7" class="px-8 py-10 text-center text-sm font-bold text-primary">加载用户列表...</td>
              </tr>
              <tr v-else-if="tableError">
                <td colspan="7" class="px-8 py-10 text-center">
                  <div class="flex flex-col items-center gap-3">
                    <span class="text-sm font-bold text-red-600">请求失败</span>
                    <div class="flex items-center gap-2">
                      <button class="rounded border border-gray-100 bg-white px-3 py-1.5 text-xs font-bold text-slate-700 hover:bg-slate-50" @click="loadUsers">重新加载</button>
                      <button class="rounded bg-primary px-3 py-1.5 text-xs font-bold text-white" @click="goLogin">重新登录</button>
                    </div>
                  </div>
                </td>
              </tr>
              <tr v-else-if="!displayRows.length">
                <td colspan="7" class="px-8 py-10 text-center text-sm font-bold text-slate-500">暂无用户</td>
              </tr>
              <template v-else>
                <tr v-for="row in displayRows" :key="row.userId || row.id || row.username" class="transition-colors hover:bg-slate-50/80">
                  <td class="p-4"><input class="rounded border-gray-300 text-primary focus:ring-primary disabled:cursor-not-allowed disabled:opacity-40" type="checkbox" :disabled="isCurrentUser(row)" :checked="selectedIds.has(userIdOf(row))" @change="setSelected(row, ($event.target as HTMLInputElement).checked)" /></td>
                  <td class="px-4 py-4">
                    <div class="flex items-center gap-3">
                      <div class="flex h-8 w-8 items-center justify-center rounded-full bg-indigo-50 text-xs font-bold text-indigo-600">{{ row.initials }}</div>
                      <div>
                        <div class="flex items-center gap-2 text-[13px] font-medium text-slate-950">
                          <span>{{ row.name }}</span>
                          <span v-if="isCurrentUser(row)" class="rounded bg-blue-50 px-1.5 py-0.5 text-[10px] font-extrabold text-blue-600">当前</span>
                        </div>
                        <div class="text-[11px] text-slate-500">{{ row.email }}</div>
                      </div>
                    </div>
                  </td>
                  <td class="px-4 py-4"><span class="inline-flex items-center rounded px-2 py-0.5 text-[10px] font-extrabold" :class="roleClass(row.roleLabel)">{{ row.roleLabel }}</span></td>
                  <td class="px-4 py-4 text-[13px] font-medium text-slate-950">{{ row.department }}</td>
                  <td class="px-4 py-4">
                    <div class="inline-flex items-center gap-1.5" :class="isDisabled(row) ? 'text-slate-500' : 'text-emerald-600'">
                      <span class="h-1.5 w-1.5 rounded-full" :class="isDisabled(row) ? 'bg-gray-400' : 'bg-emerald-500'" />
                      <span class="text-[13px] font-bold">{{ row.statusLabel }}</span>
                    </div>
                  </td>
                  <td class="px-4 py-4 font-mono text-xs text-slate-500">{{ row.lastLogin }}</td>
                  <td class="px-4 py-4 text-right">
                    <button class="mr-3 text-xs font-bold text-primary transition hover:text-blue-700" @click="openEdit(row)">编辑</button>
                    <button class="text-xs font-bold transition disabled:cursor-not-allowed disabled:text-slate-300" :class="isDisabled(row) ? 'text-emerald-600 hover:text-emerald-700' : 'text-red-500 hover:text-red-700'" :disabled="actionUserId === userIdOf(row) || (isCurrentUser(row) && !isDisabled(row))" @click="toggleUserStatus(row)">{{ actionUserId === userIdOf(row) ? '处理中' : isDisabled(row) ? '启用' : '禁用' }}</button>
                  </td>
                </tr>
              </template>
            </tbody>
          </table>
        </div>

        <div class="flex items-center justify-between border-t border-gray-100 p-5 text-sm">
          <div class="flex items-center">
            <div class="mr-5 flex items-center gap-2">
              <span class="text-[13px] font-medium text-slate-500">每页显示</span>
              <select v-model.number="pageSize" class="cursor-pointer rounded border border-gray-100 bg-white py-1.5 pl-3 pr-8 text-sm transition focus:ring-1 focus:ring-primary/20" @change="reloadFromFirstPage">
                <option :value="5">5</option><option :value="10">10</option><option :value="20">20</option><option :value="50">50</option><option :value="100">100</option>
              </select>
            </div>
            <div class="text-[13px] font-medium text-slate-500">显示 {{ currentStart }} 到 {{ currentEnd }} 条，共 {{ total }} 条记录</div>
          </div>
          <div class="flex items-center gap-1 font-medium">
            <button class="rounded border border-gray-100 bg-white px-3 py-1.5 text-[13px] text-slate-500 hover:bg-gray-50 disabled:text-slate-300" :disabled="pageNum <= 1" @click="goPage(pageNum - 1)">上一页</button>
            <button v-if="visiblePageNumbers[0] > 1" class="rounded border border-gray-100 bg-white px-3 py-1.5 text-[13px] text-slate-950 hover:bg-gray-50" @click="goPage(1)">1</button>
            <span v-if="visiblePageNumbers[0] > 2" class="px-2 text-slate-500">...</span>
            <button v-for="page in visiblePageNumbers" :key="page" class="rounded px-3 py-1.5 text-[13px]" :class="page === pageNum ? 'bg-primary text-white' : 'border border-gray-100 bg-white text-slate-950 hover:bg-gray-50'" @click="goPage(page)">{{ page }}</button>
            <span v-if="visiblePageNumbers[visiblePageNumbers.length - 1] < totalPages - 1" class="px-2 text-slate-500">...</span>
            <button v-if="visiblePageNumbers[visiblePageNumbers.length - 1] < totalPages" class="rounded border border-gray-100 bg-white px-3 py-1.5 text-[13px] text-slate-950 hover:bg-gray-50" @click="goPage(totalPages)">{{ totalPages }}</button>
            <button class="rounded border border-gray-100 bg-white px-3 py-1.5 text-[13px] text-slate-500 hover:bg-gray-50 disabled:text-slate-300" :disabled="pageNum >= totalPages" @click="goPage(pageNum + 1)">下一页</button>
          </div>
        </div>
      </div>
    </div>

    <div v-if="modalOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/30 p-6">
      <div class="w-full max-w-xl rounded-xl bg-white shadow-xl">
        <div class="flex items-center justify-between border-b border-gray-100 px-6 py-4">
          <h3 class="text-lg font-extrabold text-slate-950">{{ editingUser ? '编辑用户' : '添加新用户' }}</h3>
          <button class="rounded-lg p-1.5 text-slate-400 hover:bg-slate-50 hover:text-slate-700" @click="closeModal"><X class="h-5 w-5" /></button>
        </div>
        <div class="grid grid-cols-1 gap-4 px-6 py-5 md:grid-cols-2">
          <label class="space-y-1.5 text-sm font-bold text-slate-700">用户名<input v-model="form.username" class="w-full rounded-lg border border-gray-100 bg-gray-50 px-3 py-2 text-sm font-medium focus:ring-1 focus:ring-primary/20" /></label>
          <label class="space-y-1.5 text-sm font-bold text-slate-700">密码<input v-model="form.password" type="password" class="w-full rounded-lg border border-gray-100 bg-gray-50 px-3 py-2 text-sm font-medium focus:ring-1 focus:ring-primary/20" :placeholder="editingUser ? '留空则不修改' : ''" /></label>
          <label class="space-y-1.5 text-sm font-bold text-slate-700">姓名<input v-model="form.displayName" class="w-full rounded-lg border border-gray-100 bg-gray-50 px-3 py-2 text-sm font-medium focus:ring-1 focus:ring-primary/20" /></label>
          <label class="space-y-1.5 text-sm font-bold text-slate-700">邮箱<input v-model="form.email" class="w-full rounded-lg border border-gray-100 bg-gray-50 px-3 py-2 text-sm font-medium focus:ring-1 focus:ring-primary/20" /></label>
          <label class="space-y-1.5 text-sm font-bold text-slate-700">手机<input v-model="form.phone" class="w-full rounded-lg border border-gray-100 bg-gray-50 px-3 py-2 text-sm font-medium focus:ring-1 focus:ring-primary/20" /></label>
          <label class="space-y-1.5 text-sm font-bold text-slate-700">角色<select v-model="form.userRole" class="w-full rounded-lg border border-gray-100 bg-gray-50 px-3 py-2 text-sm font-medium disabled:cursor-not-allowed disabled:text-slate-400 focus:ring-1 focus:ring-primary/20" :disabled="editingCurrentUser"><option value="PERSONAL">个人用户</option><option value="ENTERPRISE">企业用户</option><option value="ADMIN">管理员</option></select></label>
          <label class="space-y-1.5 text-sm font-bold text-slate-700">状态<select v-model="form.status" class="w-full rounded-lg border border-gray-100 bg-gray-50 px-3 py-2 text-sm font-medium disabled:cursor-not-allowed disabled:text-slate-400 focus:ring-1 focus:ring-primary/20" :disabled="editingCurrentUser"><option value="ENABLED">启用</option><option value="DISABLED">禁用</option><option value="PENDING">待激活</option><option value="LOCKED">锁定</option></select></label>
        </div>
        <div v-if="formError" class="mx-6 mb-4 rounded-lg bg-red-50 px-3 py-2 text-sm font-bold text-red-600">{{ formError }}</div>
        <div class="flex justify-end gap-3 border-t border-gray-100 px-6 py-4">
          <button class="rounded-lg border border-gray-100 bg-white px-4 py-2 text-sm font-bold text-slate-700 hover:bg-slate-50" @click="closeModal">取消</button>
          <button class="rounded-lg bg-primary px-4 py-2 text-sm font-bold text-white disabled:opacity-50" :disabled="saving" @click="saveUser">{{ saving ? '保存中' : '保存' }}</button>
        </div>
      </div>
    </div>

    <div v-if="deleteConfirmOpen" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/30 p-6">
      <div class="w-full max-w-md rounded-xl bg-white shadow-xl">
        <div class="flex items-start gap-3 border-b border-gray-100 px-6 py-5">
          <div class="grid h-10 w-10 place-items-center rounded-lg bg-red-50 text-red-600">
            <Trash2 class="h-5 w-5" />
          </div>
          <div>
            <h3 class="text-lg font-extrabold text-slate-950">确认删除用户</h3>
            <p class="mt-1 text-sm font-medium leading-6 text-slate-600">将删除选中的 {{ selectedCount }} 个用户。原用户名可重新注册，历史业务记录仍会与新账号隔离。</p>
          </div>
        </div>
        <div class="flex justify-end gap-3 px-6 py-4">
          <button class="rounded-lg border border-gray-100 bg-white px-4 py-2 text-sm font-bold text-slate-700 hover:bg-slate-50" :disabled="!!bulkAction" @click="closeDeleteConfirm">取消</button>
          <button class="rounded-lg bg-red-600 px-4 py-2 text-sm font-bold text-white disabled:opacity-50" :disabled="!!bulkAction" @click="bulkDelete">{{ bulkAction === 'DELETE' ? '删除中' : '确认删除' }}</button>
        </div>
      </div>
    </div>
  </div>
</template>

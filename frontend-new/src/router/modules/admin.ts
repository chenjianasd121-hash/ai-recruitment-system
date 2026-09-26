import type { RouteRecordRaw } from 'vue-router'
import AdminLayout from '@/layouts/AdminLayout.vue'

export const adminRoutes: RouteRecordRaw = {
  path: '/admin',
  component: AdminLayout,
  meta: { requiresAuth: true, roles: ['ADMIN'] },
  children: [
    { path: '', redirect: '/admin/home' },
    { path: 'home', component: () => import('@/views/admin/AdminHomeView.vue') },
    { path: 'tasks', component: () => import('@/views/admin/AIParsingTasksView.vue') },
    { path: 'trace', component: () => import('@/views/admin/TraceView.vue') },
    { path: 'users', component: () => import('@/views/admin/UserManagementView.vue') },
    { path: 'audit', component: () => import('@/views/admin/EnterpriseAuditView.vue') },
    { path: 'resume', component: () => import('@/views/admin/ResumeManagementView.vue') },
    { path: 'jobs', component: () => import('@/views/admin/JobsManagementView.vue') },
    { path: 'security', component: () => import('@/views/admin/SecurityView.vue') },
    { path: 'monitoring', component: () => import('@/views/admin/MonitoringView.vue') },
    { path: 'models', component: () => import('@/views/admin/ModelsView.vue') },
    { path: 'notifications', component: () => import('@/views/admin/NotificationsView.vue') },
    { path: 'settings', component: () => import('@/views/admin/SettingsView.vue') }
  ]
}

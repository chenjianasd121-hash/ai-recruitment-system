import type { RouteRecordRaw } from 'vue-router'
import EnterpriseLayout from '@/layouts/EnterpriseLayout.vue'

export const enterpriseRoutes: RouteRecordRaw = {
  path: '/enterprise',
  component: EnterpriseLayout,
  meta: { requiresAuth: true, roles: ['ENTERPRISE'] },
  children: [
    { path: '', redirect: '/enterprise/dashboard' },
    { path: 'dashboard', component: () => import('@/views/enterprise/EnterpriseDashboardView.vue') },
    { path: 'positions', component: () => import('@/views/enterprise/PositionsView.vue') },
    { path: 'skills-map', component: () => import('@/views/enterprise/SkillsMapView.vue') },
    { path: 'recommendations', component: () => import('@/views/enterprise/CandidateRecommendationsView.vue') },
    { path: 'messages', component: () => import('@/views/enterprise/MessageCenterView.vue') },
    { path: 'delivery', component: () => import('@/views/enterprise/DeliveryView.vue') },
    { path: 'company', component: () => import('@/views/enterprise/CompanyProfileView.vue') }
  ]
}

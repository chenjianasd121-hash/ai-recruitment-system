import type { RouteRecordRaw } from 'vue-router'
import PersonalLayout from '@/layouts/PersonalLayout.vue'

export const personalRoutes: RouteRecordRaw = {
  path: '/personal',
  component: PersonalLayout,
  meta: { requiresAuth: true, roles: ['PERSONAL'] },
  children: [
    { path: '', redirect: '/personal/dashboard' },
    { path: 'dashboard', component: () => import('@/views/personal/PersonalDashboardView.vue') },
    { path: 'resume', component: () => import('@/views/personal/ResumeCenterView.vue') },
    { path: 'competencies', component: () => import('@/views/personal/CompetencyMapView.vue') },
    { path: 'recommendations', component: () => import('@/views/personal/JobsRecommendationView.vue') },
    { path: 'messages', component: () => import('@/views/personal/MessageCenterView.vue') },
    { path: 'submissions', component: () => import('@/views/personal/SubmissionRecordsView.vue') },
    { path: 'profile', component: () => import('@/views/personal/PersonalCenterView.vue') }
  ]
}

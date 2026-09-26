import { createRouter, createWebHistory } from 'vue-router'
import { authRoutes } from './modules/auth'
import { personalRoutes } from './modules/personal'
import { enterpriseRoutes } from './modules/enterprise'
import { adminRoutes } from './modules/admin'
import { useAuthStore } from '@/stores/auth'
import { roleHome } from '@/services/adapters/auth.adapter'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: () => {
      const token = localStorage.getItem('tg_access_token')
      return token ? '/personal/dashboard' : '/login'
    } },
    authRoutes,
    personalRoutes,
    enterpriseRoutes,
    adminRoutes,
    { path: '/unauthorized', component: () => import('@/views/common/UnauthorizedView.vue') },
    { path: '/:pathMatch(.*)*', component: () => import('@/views/common/NotFoundView.vue') }
  ]
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  const requiresAuth = to.matched.some((record) => record.meta.requiresAuth)
  if (!requiresAuth) return true

  if (!auth.token) return { path: '/login', query: { redirect: to.fullPath } }

  if (!auth.user) {
    try {
      await auth.fetchMe()
    } catch {
      auth.logout()
      return { path: '/login', query: { redirect: to.fullPath } }
    }
  }

  const roles = to.matched.flatMap((record) => (record.meta.roles as string[] | undefined) || [])
  if (roles.length && auth.role && !roles.includes(auth.role)) {
    return roleHome(auth.role)
  }

  return true
})

import type { RouteRecordRaw } from 'vue-router'
import AuthLayout from '@/layouts/AuthLayout.vue'

export const authRoutes: RouteRecordRaw = {
  path: '/',
  component: AuthLayout,
  children: [
    { path: 'login', name: 'login', component: () => import('@/views/auth/LoginView.vue') },
    { path: 'admin-login', name: 'admin-login', component: () => import('@/views/auth/AdminLoginView.vue') },
    { path: 'register', name: 'register', component: () => import('@/views/auth/RegisterView.vue') },
    { path: 'forgot-password', name: 'forgot-password', component: () => import('@/views/auth/ForgotPasswordView.vue') }
  ]
}

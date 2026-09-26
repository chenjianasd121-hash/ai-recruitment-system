import type { UserRole } from '@/types/common'

const roleMap: Record<string, UserRole> = {
  PERSONAL: 'PERSONAL',
  ENTERPRISE: 'ENTERPRISE',
  ADMIN: 'ADMIN',
  ROLE_PERSONAL: 'PERSONAL',
  ROLE_ENTERPRISE: 'ENTERPRISE',
  ROLE_ADMIN: 'ADMIN',
  personal: 'PERSONAL',
  enterprise: 'ENTERPRISE',
  admin: 'ADMIN'
}

export function normalizeRole(role?: string): UserRole {
  return roleMap[role || ''] || 'PERSONAL'
}

export function roleHome(role?: string) {
  const normalized = normalizeRole(role)
  if (normalized === 'ADMIN') return '/admin/home'
  if (normalized === 'ENTERPRISE') return '/enterprise/dashboard'
  return '/personal/dashboard'
}

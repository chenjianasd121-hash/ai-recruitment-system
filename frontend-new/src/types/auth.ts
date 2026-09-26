import type { UserRole } from './common'

export interface UserInfo {
  userId: number | string
  username: string
  displayName: string
  phone?: string
  email?: string
  userRole: UserRole
  avatarUrl?: string
  status?: string
  createdAt?: string
}

export interface LoginPayload {
  username: string
  password: string
  userRole?: UserRole
}

export interface LoginResult {
  accessToken: string
  tokenType: string
  expiresIn: number
  userInfo: UserInfo
}

export interface RegisterPayload {
  username: string
  password: string
  userRole: Exclude<UserRole, 'ADMIN'>
  displayName?: string
  phone?: string
  email?: string
  enterpriseName?: string
}

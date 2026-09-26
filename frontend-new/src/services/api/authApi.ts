import { http } from './http'
import type { LoginPayload, LoginResult, RegisterPayload, UserInfo } from '@/types/auth'
import { normalizeRole } from '@/services/adapters/auth.adapter'

interface RegisterResult {
  userId: number | string
  userRole: UserInfo['userRole']
}

function normalizeUser(input: any): UserInfo {
  return {
    userId: input?.userId ?? input?.id,
    username: input?.username ?? '',
    displayName: input?.displayName ?? input?.name ?? input?.username ?? '',
    phone: input?.phone,
    email: input?.email,
    userRole: normalizeRole(input?.userRole ?? input?.role),
    avatarUrl: input?.avatarUrl,
    status: input?.status,
    createdAt: input?.createdAt
  }
}

export const authApi = {
  async login(payload: LoginPayload): Promise<LoginResult> {
    const data = await http.post<any>('/auth/login', payload)
    return {
      accessToken: data.accessToken,
      tokenType: data.tokenType || 'Bearer',
      expiresIn: Number(data.expiresIn || 0),
      userInfo: normalizeUser(data.userInfo)
    }
  },

  async register(payload: RegisterPayload) {
    return http.post<RegisterResult>('/auth/register', payload)
  },

  async getMe(): Promise<UserInfo> {
    const data = await http.get<any>('/auth/me')
    return normalizeUser(data)
  }
}

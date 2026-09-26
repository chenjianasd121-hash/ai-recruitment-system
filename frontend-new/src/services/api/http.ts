import axios, { type AxiosError } from 'axios'
import { API_REQUEST_TIMEOUT_MS } from '@/config/timeouts'
import type { ApiEnvelope } from '@/types/common'

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api'

const axiosInstance = axios.create({
  baseURL: API_BASE_URL,
  timeout: API_REQUEST_TIMEOUT_MS
})

axiosInstance.interceptors.request.use((config) => {
  const token = localStorage.getItem('tg_access_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

axiosInstance.interceptors.response.use(
  (response) => response,
  (error: AxiosError<ApiEnvelope<unknown>>) => {
    if (error.response?.status === 401) {
      localStorage.removeItem('tg_access_token')
    }
    const message = error.response?.data?.message || error.message || '请求失败'
    return Promise.reject(Object.assign(new Error(message), { status: error.response?.status, traceId: error.response?.data?.traceId }))
  }
)

function unwrap<T>(body: ApiEnvelope<T> | T): T {
  if (body && typeof body === 'object' && 'code' in body && 'data' in body) {
    const envelope = body as ApiEnvelope<T>
    if (envelope.code >= 200 && envelope.code < 300) return envelope.data
    throw Object.assign(new Error(envelope.message), { traceId: envelope.traceId, code: envelope.code })
  }
  return body as T
}

export const http = {
  async get<T = unknown>(url: string, config?: Parameters<typeof axiosInstance.get>[1]): Promise<T> {
    const response = await axiosInstance.get<ApiEnvelope<T> | T>(url, config)
    return unwrap<T>(response.data)
  },

  async post<T = unknown>(url: string, data?: unknown, config?: Parameters<typeof axiosInstance.post>[2]): Promise<T> {
    const response = await axiosInstance.post<ApiEnvelope<T> | T>(url, data, config)
    return unwrap<T>(response.data)
  },

  async put<T = unknown>(url: string, data?: unknown, config?: Parameters<typeof axiosInstance.put>[2]): Promise<T> {
    const response = await axiosInstance.put<ApiEnvelope<T> | T>(url, data, config)
    return unwrap<T>(response.data)
  },

  async patch<T = unknown>(url: string, data?: unknown, config?: Parameters<typeof axiosInstance.patch>[2]): Promise<T> {
    const response = await axiosInstance.patch<ApiEnvelope<T> | T>(url, data, config)
    return unwrap<T>(response.data)
  },

  async delete<T = unknown>(url: string, config?: Parameters<typeof axiosInstance.delete>[1]): Promise<T> {
    const response = await axiosInstance.delete<ApiEnvelope<T> | T>(url, config)
    return unwrap<T>(response.data)
  }
}

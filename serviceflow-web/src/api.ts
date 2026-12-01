import { reactive } from 'vue'
import type { LoginResponse, UserProfile } from './types'

const TOKEN_KEY = 'serviceflow_token'

export class ApiError extends Error {
  readonly status: number
  readonly code: string

  constructor(message: string, status: number, code: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

export const session = reactive<{
  ready: boolean
  token: string
  user: UserProfile | null
}>({
  ready: false,
  token: localStorage.getItem(TOKEN_KEY) ?? '',
  user: null
})

interface RequestOptions {
  method?: string
  body?: unknown
  auth?: boolean
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers = new Headers()
  if (options.auth !== false && session.token) {
    headers.set('Authorization', `Bearer ${session.token}`)
  }
  if (options.body !== undefined) {
    headers.set('Content-Type', 'application/json; charset=utf-8')
  }
  let response: Response
  try {
    response = await fetch(path, {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body)
    })
  } catch (cause) {
    throw new ApiError(cause instanceof Error ? cause.message : '网络请求失败', 0, 'NETWORK')
  }
  if (response.status === 204) {
    return undefined as T
  }
  const text = await response.text()
  let payload: any = null
  if (text) {
    try {
      payload = JSON.parse(text)
    } catch {
      payload = null
    }
  }
  if (!response.ok) {
    if (response.status === 401) {
      clearSession()
    }
    throw new ApiError(
      payload?.message ?? payload?.error ?? `请求失败（HTTP ${response.status}）`,
      response.status,
      payload?.code ?? 'HTTP_ERROR'
    )
  }
  return payload as T
}

export async function login(username: string, password: string): Promise<UserProfile> {
  const data = await request<LoginResponse>('/api/v1/auth/login', {
    method: 'POST',
    body: { username, password },
    auth: false
  })
  session.token = data.accessToken
  session.user = data.user
  localStorage.setItem(TOKEN_KEY, data.accessToken)
  return data.user
}

export async function restoreSession(): Promise<void> {
  if (!session.token) {
    session.ready = true
    return
  }
  try {
    session.user = await request<UserProfile>('/api/v1/auth/me')
  } catch {
    clearSession()
  } finally {
    session.ready = true
  }
}

export function clearSession(): void {
  session.token = ''
  session.user = null
  localStorage.removeItem(TOKEN_KEY)
}

export function hasPermission(code: string): boolean {
  return session.user?.permissions?.includes(code) ?? false
}

export function roleLabel(role: string): string {
  const labels: Record<string, string> = {
    CUSTOMER_SERVICE: '客服',
    DISPATCHER: '调度',
    ENGINEER: '工程师',
    WAREHOUSE_KEEPER: '仓管',
    SERVICE_MANAGER: '服务主管',
    ADMIN: '管理员'
  }
  return labels[role] ?? role
}

export function statusLabel(status?: string | null): string {
  if (!status) return '—'
  const labels: Record<string, string> = {
    OPEN: '待处理',
    ACKNOWLEDGED: '已确认',
    CLOSED: '已关闭',
    CANCELLED: '已取消',
    PENDING_ASSIGNMENT: '待派单',
    ASSIGNED: '已派单',
    ACCEPTED: '已接单',
    REJECTED: '已拒单',
    DIAGNOSING: '检查中',
    PENDING_PARTS: '待备件',
    REPAIRING: '维修中',
    PENDING_QUOTE: '待报价',
    PENDING_APPROVAL: '待审批',
    APPROVED: '已审批',
    REJECTED_QUOTE: '报价驳回',
    PENDING_ACCEPTANCE: '待验收',
    ACCEPTED_BY_CUSTOMER: '客户已验收',
    REWORK: '返修中',
    COMPLETED: '已完成',
    SETTLED: '已结算',
    RUNNING: '运行中',
    FAILED: '失败',
    DEGRADED: '降级',
    TIMEOUT: '超时',
    PASSED: '通过',
    ERROR: '执行错误',
    INDEXED: '已索引',
    PENDING: '待索引',
    SUPERSEDED: '已被取代',
    ARCHIVED: '已归档',
    SUCCESS: '成功',
    FALLBACK: '已回退',
    AT_RISK: '临近超时',
    BREACHED: '已超时',
    ON_TIME: '准时',
    PAUSED: '已暂停',
    MET: '已达成',
    ACTIVE: '启用',
    HIGH: '高',
    MEDIUM: '中',
    LOW: '低'
  }
  return labels[status] ?? status
}

export function tone(status?: string | null): string {
  if (!status) return 'tone-neutral'
  if (['CLOSED', 'COMPLETED', 'SETTLED', 'PASSED', 'INDEXED', 'SUCCESS', 'APPROVED', 'ACCEPTED_BY_CUSTOMER', 'MET', 'ACTIVE'].includes(status)) {
    return 'tone-good'
  }
  if (['FAILED', 'ERROR', 'BREACHED', 'CANCELLED', 'REJECTED', 'REJECTED_QUOTE', 'TIMEOUT', 'HIGH', 'ARCHIVED'].includes(status)) {
    return 'tone-bad'
  }
  if (['OPEN', 'PENDING', 'PENDING_ASSIGNMENT', 'PENDING_APPROVAL', 'PENDING_ACCEPTANCE', 'PENDING_PARTS', 'AT_RISK', 'DEGRADED', 'FALLBACK', 'RUNNING', 'MEDIUM'].includes(status)) {
    return 'tone-warn'
  }
  return 'tone-info'
}

export function formatDateTime(value?: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString('zh-CN', { hour12: false })
}

export function formatTime(value?: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleTimeString('zh-CN', { hour12: false })
}

export function errorMessage(cause: unknown): string {
  if (cause instanceof ApiError) return cause.message
  if (cause instanceof Error) return cause.message
  return String(cause)
}
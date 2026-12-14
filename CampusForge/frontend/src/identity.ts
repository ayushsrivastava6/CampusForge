import type { Schedule } from './schedule'

export type Profile = {
  userId: string
  displayName: string
  bio: string
  availability: string
  preferredSchedule: Schedule
  interests: string
  skills: string[]
}

export type AccessToken = { accessToken: string; expiresIn: number }

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly fieldErrors: Record<string, string> = {},
  ) {
    super(message)
  }
}

export async function request<T>(path: string, method: string, body?: object, token?: string): Promise<T> {
  const headers = new Headers({ Accept: 'application/json' })
  if (body) headers.set('Content-Type', 'application/json')
  if (token) headers.set('Authorization', `Bearer ${token}`)
  const response = await fetch(`/api/v1${path}`, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined,
    cache: 'no-store',
  })
  const payload = await response.json().catch(() => null)
  if (!response.ok) {
    throw new ApiError(response.status, payload?.message ?? 'CampusForge is temporarily unavailable.', payload?.fieldErrors)
  }
  if (!payload) throw new ApiError(502, 'CampusForge returned an unexpected response.')
  return payload as T
}

export function describeError(error: unknown) {
  return error instanceof ApiError ? error.message : 'Could not connect to CampusForge. Try again.'
}

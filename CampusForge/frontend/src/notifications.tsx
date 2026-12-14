import { useEffect, useState } from 'react'
import { ApiError, describeError, request } from './identity'

type Type = 'APPLICATION_RECEIVED' | 'APPLICATION_WITHDRAWN' | 'APPLICATION_ACCEPTED' | 'APPLICATION_REJECTED' | 'TEAM_MEMBER_JOINED'
type Notification = {
  id: string
  type: Type
  projectId: string
  projectTitle: string
  actorName: string
  createdAt: string
  readAt: string | null
}
type Page = { items: Notification[]; page: number; hasNext: boolean }
export type NotificationTarget = 'mine' | 'applications' | 'workspaces'

const interval = 8000
const time = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })
const button = 'rounded-lg border border-slate-600 px-3 py-2 text-sm font-semibold text-slate-100 hover:border-emerald-300 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 disabled:opacity-50'

function content(item: Notification): { text: string; action: string; target: NotificationTarget } {
  const student = item.actorName || 'A student'
  switch (item.type) {
    case 'APPLICATION_RECEIVED':
      return { text: `${student} applied to your project.`, action: 'Review applications', target: 'mine' }
    case 'APPLICATION_WITHDRAWN':
      return { text: `${student} withdrew their application.`, action: 'View project', target: 'mine' }
    case 'APPLICATION_ACCEPTED':
      return { text: 'Your application was accepted. You’re now a team member.', action: 'Open workspace', target: 'workspaces' }
    case 'APPLICATION_REJECTED':
      return { text: 'Your application was declined.', action: 'View applications', target: 'applications' }
    case 'TEAM_MEMBER_JOINED':
      return { text: `${student} joined your team.`, action: 'Open workspace', target: 'workspaces' }
  }
}

export function useUnreadNotifications(token: string | undefined, revision: number, onExpired: () => void) {
  const [count, setCount] = useState(0)
  useEffect(() => {
    if (!token) {
      setCount(0)
      return
    }
    let active = true
    let loading = false
    async function refresh() {
      if (loading) return
      loading = true
      try {
        const data = await request<{ unreadCount: number }>('/me/notifications/unread-count', 'GET', undefined, token)
        if (active) setCount(data.unreadCount)
      } catch (error) {
        if (active && error instanceof ApiError && error.status === 401) onExpired()
      } finally {
        loading = false
      }
    }
    void refresh()
    const timer = window.setInterval(() => void refresh(), interval)
    return () => { active = false; window.clearInterval(timer) }
  }, [token, revision, onExpired])
  return count
}

export function Notifications({ token, onExpired, onChanged, onOpen }: {
  token: string
  onExpired: () => void
  onChanged: () => void
  onOpen: (target: NotificationTarget, projectId: string) => void
}) {
  const [unreadOnly, setUnreadOnly] = useState(false)
  const [page, setPage] = useState(0)
  const [data, setData] = useState<Page | null>(null)
  const [loadError, setLoadError] = useState('')
  const [actionError, setActionError] = useState('')
  const [revision, setRevision] = useState(0)
  const [working, setWorking] = useState<string | null>(null)
  useEffect(() => {
    let active = true
    let loading = false
    const params = new URLSearchParams({ page: String(page), unreadOnly: String(unreadOnly) })
    async function refresh() {
      if (loading) return
      loading = true
      try {
        const result = await request<Page>(`/me/notifications?${params}`, 'GET', undefined, token)
        if (active) {
          setData(result)
          setLoadError('')
        }
      } catch (error) {
        if (!active) return
        if (error instanceof ApiError && error.status === 401) onExpired()
        else setLoadError(describeError(error))
      } finally {
        loading = false
      }
    }
    void refresh()
    const timer = window.setInterval(() => void refresh(), interval)
    return () => { active = false; window.clearInterval(timer) }
  }, [token, page, unreadOnly, revision, onExpired])

  function go(next: number, onlyUnread = unreadOnly) {
    setData(null)
    setLoadError('')
    setActionError('')
    setPage(next)
    setUnreadOnly(onlyUnread)
    setRevision(value => value + 1)
  }

  async function mark(item: Notification) {
    setWorking(item.id)
    setActionError('')
    try {
      const updated = await request<Notification>(`/me/notifications/${item.id}`, 'PATCH', { read: item.readAt === null }, token)
      setData(current => current && ({
        ...current,
        items: current.items.flatMap(row => row.id !== updated.id ? [row] : unreadOnly && updated.readAt ? [] : [updated]),
      }))
      setRevision(value => value + 1)
      onChanged()
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) onExpired()
      else setActionError(describeError(error))
    } finally {
      setWorking(null)
    }
  }

  return <section className="max-w-3xl">
    <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
      <h1 className="text-3xl font-semibold tracking-tight">Notifications</h1>
      <label className="flex items-center gap-2 text-sm font-medium">
        <input type="checkbox" checked={unreadOnly} className="accent-emerald-300" disabled={working !== null}
          onChange={event => go(0, event.target.checked)} /> Unread only
      </label>
    </div>
    {loadError && <div className="mb-4 flex flex-wrap items-center gap-3">
      <p className="text-rose-300" role="alert">{loadError}</p>
      <button type="button" className={button} onClick={() => go(page)}>Retry</button>
    </div>}
    {actionError && <p role="alert" className="mb-4 text-rose-300">{actionError}</p>}
    {!data && !loadError && <p role="status">Loading notifications…</p>}
    {data && <>
      {data.items.length === 0 && <p role="status" className="text-slate-300">
        {unreadOnly ? 'No unread notifications on this page.' : 'No notifications on this page.'}
      </p>}
      <ul className="grid gap-3">
        {data.items.map(item => {
          const details = content(item)
          return <li key={item.id} className={`grid gap-3 rounded-xl border bg-slate-950/60 p-4 ${item.readAt ? 'border-slate-700' : 'border-emerald-700'}`}>
            <div className="flex flex-wrap items-start justify-between gap-2">
              <h2 className="min-w-0 break-words font-semibold">{item.projectTitle}</h2>
              <div className="flex flex-wrap gap-2 text-xs text-slate-400">
                {!item.readAt && <span className="text-emerald-300">Unread</span>}
                <time dateTime={item.createdAt}>{time.format(new Date(item.createdAt))}</time>
              </div>
            </div>
            <p className="break-words text-sm text-slate-200">{details.text}</p>
            <div className="flex flex-wrap gap-2">
              <button type="button" className={button} onClick={() => onOpen(details.target, item.projectId)}>{details.action}</button>
              <button type="button" className={button} disabled={working !== null} onClick={() => void mark(item)}>
                {working === item.id ? 'Saving…' : item.readAt ? 'Mark unread' : 'Mark as read'}
              </button>
            </div>
          </li>
        })}
      </ul>
      {(page > 0 || data.hasNext) && <div className="mt-4 flex flex-wrap items-center gap-3" aria-label="Notification pages">
        <button type="button" className={button} disabled={working !== null || page === 0} onClick={() => go(page - 1)}>Previous</button>
        <span className="text-sm text-slate-300">Page {page + 1}</span>
        <button type="button" className={button} disabled={working !== null || !data.hasNext} onClick={() => go(page + 1)}>Next</button>
      </div>}
    </>}
  </section>
}

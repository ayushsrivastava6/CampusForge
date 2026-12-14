import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, describeError, request } from './identity'

type Status = 'TODO' | 'IN_PROGRESS' | 'DONE'
type Task = { id: string; title: string; description: string; status: Status; assigneeId: string | null; assigneeName: string | null }
type TaskPage = { items: Task[]; page: number; hasNext: boolean }
type Member = { userId: string; displayName: string; role: 'OWNER' | 'MEMBER' }
type Message = { id: string; senderName: string; body: string; createdAt: string }
type MessagePage = { items: Message[]; hasMore: boolean }
type WorkspaceProject = { id: string; title: string; status: string; viewerRole: 'OWNER' | 'MEMBER' | null }
type Connection = { projectId: string; token: string; onExpired: () => void }

const columns: { status: Status; label: string; color: string }[] = [
  { status: 'TODO', label: 'To Do', color: 'bg-slate-400' },
  { status: 'IN_PROGRESS', label: 'In Progress', color: 'bg-amber-300' },
  { status: 'DONE', label: 'Done', color: 'bg-emerald-300' },
]
const primary = 'rounded-lg bg-emerald-300 px-4 py-2 font-semibold text-slate-950 hover:bg-emerald-200 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 disabled:opacity-50'
const secondary = 'rounded-lg border border-slate-600 px-3 py-2 text-sm font-semibold text-slate-100 hover:border-emerald-300 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 disabled:opacity-50'
const field = 'w-full rounded-lg border border-slate-600 bg-slate-950 px-3 py-2 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300'
const dateTime = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })
const refreshInterval = 4000

function report(error: unknown, onExpired: () => void, setError: (message: string) => void) {
  if (error instanceof ApiError && error.status === 401) onExpired()
  else setError(describeError(error))
}

function TaskEditor({ editing, members, projectId, token, onExpired, onCancel, onSaved }: Connection & {
  editing: Task | null
  members: Member[]
  onCancel: () => void
  onSaved: () => void
}) {
  const [title, setTitle] = useState(editing?.title ?? '')
  const [description, setDescription] = useState(editing?.description ?? '')
  const [assignee, setAssignee] = useState(editing?.assigneeId ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError('')
    const changedAssignee = assignee !== (editing?.assigneeId ?? '')
    try {
      if (editing) {
        await request(`/projects/${projectId}/tasks/${editing.id}`, 'PATCH', {
          title: title === editing.title ? undefined : title,
          description: description === editing.description ? undefined : description,
          assigneeId: changedAssignee && assignee ? assignee : undefined,
          unassign: changedAssignee && !assignee,
        }, token)
      } else {
        await request(`/projects/${projectId}/tasks`, 'POST', { title, description, assigneeId: assignee || null }, token)
      }
      onSaved()
    } catch (issue) {
      report(issue, onExpired, setError)
    } finally {
      setBusy(false)
    }
  }

  return <form className="mb-5 max-w-2xl rounded-xl border border-slate-700 p-4 sm:p-5" onSubmit={save}>
    <h3 className="mb-3 font-semibold">{editing ? 'Edit task' : 'New task'}</h3>
    {error && <p role="alert" className="mb-3 text-sm text-rose-300">{error}</p>}
    <fieldset disabled={busy} className="grid gap-3">
      <label className="grid gap-1.5 text-sm font-medium">Task title
        <input className={field} required maxLength={120} value={title} onChange={event => setTitle(event.target.value)} />
      </label>
      <label className="grid gap-1.5 text-sm font-medium">Task description
        <textarea className={field} rows={3} maxLength={2000} value={description} onChange={event => setDescription(event.target.value)} />
      </label>
      <label className="grid gap-1.5 text-sm font-medium">Assignee
        <select className={field} value={assignee} onChange={event => setAssignee(event.target.value)}>
          <option value="">Unassigned</option>
          {members.map(member => <option value={member.userId} key={member.userId}>
            {member.displayName || (member.role === 'OWNER' ? 'Project owner' : `Member ${member.userId.slice(0, 8)}`)}
          </option>)}
        </select>
      </label>
      <div className="flex flex-wrap gap-2">
        <button className={primary}>{busy ? 'Saving…' : editing ? 'Save task' : 'Create task'}</button>
        <button type="button" className={secondary} onClick={onCancel}>Cancel</button>
      </div>
    </fieldset>
  </form>
}

function TaskColumn({ projectId, token, onExpired, column, revision, readOnly, onMove, moving, onEdit }: Connection & {
  column: (typeof columns)[number]
  revision: number
  readOnly: boolean
  moving: string | null
  onMove: (task: Task, status: Status) => void
  onEdit: (task: Task) => void
}) {
  const [page, setPage] = useState(0)
  const [data, setData] = useState<TaskPage | null>(null)
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    let fetching = false
    async function refresh() {
      if (fetching) return
      fetching = true
      try {
        const result = await request<TaskPage>(`/projects/${projectId}/tasks?status=${column.status}&page=${page}`, 'GET', undefined, token)
        if (active) {
          setData(result)
          setError('')
        }
      } catch (issue) {
        if (active) report(issue, onExpired, setError)
      } finally {
        fetching = false
      }
    }
    void refresh()
    const timer = window.setInterval(() => void refresh(), refreshInterval)
    return () => { active = false; window.clearInterval(timer) }
  }, [column.status, page, projectId, revision, token, onExpired])

  function go(next: number) {
    setData(null)
    setError('')
    setPage(next)
  }

  return <section className="min-w-0 rounded-xl border border-slate-700 bg-slate-950/60 p-3 sm:p-4" aria-label={column.label}>
    <h3 className="flex items-center gap-2 font-semibold"><span className={`h-2 w-2 rounded-full ${column.color}`} />{column.label}</h3>
    {error && <p role="alert" className="mt-3 text-sm text-rose-300">{error}</p>}
    {!data && !error && <p className="mt-3 text-sm text-slate-300">Loading tasks…</p>}
    {data && <>
      {data.items.length === 0 && <p className="mt-3 text-sm text-slate-400">No tasks on this page.</p>}
      <ul className="mt-3 grid gap-3">
        {data.items.map(task => <li key={task.id} className="grid gap-2 rounded-lg border border-slate-700 bg-slate-900 p-3">
          <p className="break-words font-semibold">{task.title}</p>
          {task.description && <p className="whitespace-pre-wrap break-words text-sm text-slate-300">{task.description}</p>}
          <p className="break-words text-sm text-slate-400">{task.assigneeId ? task.assigneeName || 'Team member' : 'Unassigned'}</p>
          {!readOnly && <div className="flex flex-wrap items-center gap-2">
            <button type="button" className={secondary} aria-label={`Edit ${task.title}`} onClick={() => onEdit(task)}>Edit</button>
            <label className="text-sm">
              <span className="sr-only">Move {task.title}</span>
              <select className={field} disabled={moving !== null} value={task.status}
                onChange={event => onMove(task, event.target.value as Status)}>
                {columns.map(option => <option key={option.status} value={option.status}>{option.label}</option>)}
              </select>
            </label>
          </div>}
        </li>)}
      </ul>
      {(page > 0 || data.hasNext) && <div className="mt-3 flex flex-wrap gap-2" aria-label={`${column.label} pages`}>
        <button type="button" className={secondary} disabled={page === 0} onClick={() => go(page - 1)}>Previous</button>
        <button type="button" className={secondary} disabled={!data.hasNext} onClick={() => go(page + 1)}>Next</button>
      </div>}
    </>}
  </section>
}

function TaskBoard({ projectId, token, onExpired, readOnly }: Connection & { readOnly: boolean }) {
  const [members, setMembers] = useState<Member[] | null>(null)
  const [form, setForm] = useState<Task | 'new' | null>(null)
  const [revision, setRevision] = useState(0)
  const [moving, setMoving] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  async function openEditor(task: Task | 'new') {
    setError('')
    setNotice('')
    try {
      setMembers(await request<Member[]>(`/projects/${projectId}/members`, 'GET', undefined, token))
      setForm(task)
    } catch (issue) {
      report(issue, onExpired, setError)
    }
  }

  async function move(task: Task, status: Status) {
    setMoving(task.id)
    setError('')
    setNotice('')
    try {
      await request(`/projects/${projectId}/tasks/${task.id}`, 'PATCH', { status }, token)
      setRevision(value => value + 1)
      setNotice(`Moved ${task.title} to ${columns.find(column => column.status === status)?.label}.`)
    } catch (issue) {
      report(issue, onExpired, setError)
    } finally {
      setMoving(null)
    }
  }

  return <section aria-label="Task board">
    <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
      <h2 className="text-xl font-semibold">Task board</h2>
      {!readOnly && <button type="button" className={primary} onClick={() => void openEditor('new')}>New task</button>}
    </div>
    {error && <p role="alert" className="mb-3 text-sm text-rose-300">{error}</p>}
    {notice && <p role="status" className="mb-3 text-sm text-emerald-300">{notice}</p>}
    {form && members && <TaskEditor key={form === 'new' ? 'new' : form.id} editing={form === 'new' ? null : form}
      members={members} projectId={projectId} token={token} onExpired={onExpired} onCancel={() => setForm(null)}
      onSaved={() => {
        setForm(null)
        setRevision(value => value + 1)
        setNotice(form === 'new' ? 'Task created.' : 'Task updated.')
      }} />}
    <div className="grid gap-3 md:grid-cols-3">
      {columns.map(column => <TaskColumn key={column.status} column={column} projectId={projectId} token={token}
        onExpired={onExpired} onEdit={task => void openEditor(task)} onMove={(task, status) => void move(task, status)}
        revision={revision} readOnly={readOnly} moving={moving} />)}
    </div>
  </section>
}

function Conversation({ projectId, token, onExpired, readOnly }: Connection & { readOnly: boolean }) {
  const [messages, setMessages] = useState<Message[]>([])
  const [loaded, setLoaded] = useState(false)
  const [hasOlder, setHasOlder] = useState(false)
  const [loadingOlder, setLoadingOlder] = useState(false)
  const [body, setBody] = useState('')
  const [sending, setSending] = useState(false)
  const [pollError, setPollError] = useState('')
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const newest = useRef<string | null>(null)
  const path = `/projects/${projectId}/messages`

  useEffect(() => {
    let active = true
    let fetching = false
    async function refresh() {
      if (fetching) return
      fetching = true
      try {
        const cursor = newest.current
        const suffix = cursor ? `?after=${cursor}` : ''
        const data = await request<MessagePage>(path + suffix, 'GET', undefined, token)
        if (!active) return
        if (!cursor) setHasOlder(data.hasMore)
        if (data.items.length) {
          newest.current = data.items[data.items.length - 1].id
          setMessages(previous => [...previous, ...data.items])
        }
        setLoaded(true)
        setPollError('')
      } catch (issue) {
        if (active) report(issue, onExpired, setPollError)
      } finally {
        fetching = false
      }
    }
    void refresh()
    const timer = window.setInterval(() => void refresh(), refreshInterval)
    return () => { active = false; window.clearInterval(timer) }
  }, [path, token, onExpired, revision])

  async function loadOlder() {
    if (messages.length === 0) return
    setLoadingOlder(true)
    setError('')
    try {
      const result = await request<MessagePage>(`${path}?before=${messages[0].id}`, 'GET', undefined, token)
      setMessages(previous => [...result.items, ...previous])
      setHasOlder(result.hasMore)
    } catch (issue) {
      report(issue, onExpired, setError)
    } finally {
      setLoadingOlder(false)
    }
  }

  async function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!body.trim()) return
    setSending(true)
    setError('')
    try {
      await request(path, 'POST', { body }, token)
      setBody('')
      setRevision(value => value + 1)
    } catch (issue) {
      report(issue, onExpired, setError)
    } finally {
      setSending(false)
    }
  }

  return <section aria-labelledby="team-conversation" className="max-w-3xl">
    <h2 id="team-conversation" className="mb-4 text-xl font-semibold">Team conversation</h2>
    {pollError && <p role="alert" className="mb-3 text-sm text-rose-300">{pollError}</p>}
    {error && <p role="alert" className="mb-3 text-sm text-rose-300">{error}</p>}
    {!loaded && !pollError && <p className="mb-3 text-sm text-slate-300">Loading messages…</p>}
    {loaded && messages.length === 0 && <p className="mb-3 text-sm text-slate-300">No messages yet.</p>}
    {hasOlder && <button type="button" className={`mb-3 ${secondary}`} disabled={loadingOlder}
      onClick={() => void loadOlder()}>{loadingOlder ? 'Loading…' : 'Load older messages'}</button>}
    <ol aria-label="Messages" className="grid gap-3">
      {messages.map(message => <li key={message.id} className="rounded-lg border border-slate-700 bg-slate-950/60 p-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="break-words text-sm font-semibold">{message.senderName || 'Team member'}</p>
          <time className="text-xs text-slate-400" dateTime={message.createdAt}>{dateTime.format(new Date(message.createdAt))}</time>
        </div>
        <p className="mt-2 whitespace-pre-wrap break-words text-sm">{message.body}</p>
      </li>)}
    </ol>
    {!readOnly && <form className="mt-5 grid gap-3" onSubmit={send}>
      <label className="grid gap-1.5 text-sm font-medium">Message
        <textarea className={field} rows={3} maxLength={2000} required disabled={sending} value={body}
          onChange={event => setBody(event.target.value)} />
      </label>
      <button className={`justify-self-start ${primary}`} disabled={sending || !body.trim()}>{sending ? 'Sending…' : 'Send message'}</button>
    </form>}
  </section>
}

export function Workspace({ projectId, token, onExpired, onBack, backLabel }: Connection & { onBack: () => void; backLabel: string }) {
  const [project, setProject] = useState<WorkspaceProject | null>(null)
  const [view, setView] = useState<'tasks' | 'messages'>('tasks')
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    request<WorkspaceProject>(`/projects/${projectId}`, 'GET', undefined, token).then(data => {
      if (!active) return
      if (data.viewerRole) setProject(data)
      else setError('Workspace could not be found.')
    }).catch(issue => {
      if (active) report(issue, onExpired, setError)
    })
    return () => { active = false }
  }, [projectId, token, onExpired])

  return <section>
    <button type="button" className="mb-4 text-sm font-semibold text-emerald-300 hover:underline" onClick={onBack}>{backLabel}</button>
    {error && <p role="alert" className="text-rose-300">{error}</p>}
    {!project && !error && <p role="status">Loading workspace…</p>}
    {project && <>
      <h1 className="mb-4 break-words text-3xl font-semibold tracking-tight">{project.title} workspace</h1>
      {project.status === 'ARCHIVED' && <p role="status" className="mb-4 text-sm text-slate-300">This archived workspace is read-only.</p>}
      <nav aria-label="Workspace" className="mb-6 flex gap-2 border-b border-slate-700 pb-3">
        <button type="button" className={view === 'tasks' ? primary : secondary}
          aria-current={view === 'tasks' ? 'page' : undefined} onClick={() => setView('tasks')}>Tasks</button>
        <button type="button" className={view === 'messages' ? primary : secondary}
          aria-current={view === 'messages' ? 'page' : undefined} onClick={() => setView('messages')}>Messages</button>
      </nav>
      {view === 'tasks' ? <TaskBoard projectId={projectId} token={token} onExpired={onExpired} readOnly={project.status === 'ARCHIVED'} />
        : <Conversation projectId={projectId} token={token} onExpired={onExpired} readOnly={project.status === 'ARCHIVED'} />}
    </>}
  </section>
}

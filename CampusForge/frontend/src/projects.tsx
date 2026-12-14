import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, describeError, request } from './identity'
import { ProjectParticipation } from './applications'
import { Workspace } from './workspace'
import { scheduleLabel, ScheduleOptions } from './schedule'
import type { Schedule } from './schedule'

type Status = 'DRAFT' | 'OPEN' | 'CLOSED' | 'ARCHIVED'
type Project = {
  id: string
  title: string
  description: string
  capacity: number
  meetingSchedule: Schedule
  memberCount: number
  viewerRole: 'OWNER' | 'MEMBER' | null
  status: Status
  requiredSkills: string[]
  roles: { id: string; title: string; slots: number }[]
}
type Page = { items: Project[]; page: number; hasNext: boolean }
type Filters = { query: string; skill: string; role: string }
type ProjectView = { kind: 'list' } | { kind: 'create' } | { kind: 'detail'; id: string } | { kind: 'edit'; project: Project } | { kind: 'workspace'; id: string; fromDetail: boolean }
type RoleField = { key: number; title: string; slots: number }
type Props = { mode: 'discover' | 'mine' | 'workspaces'; token: string; onExpired: () => void }

const listTitles = { discover: 'Discover projects', mine: 'My projects', workspaces: 'My workspaces' }
const emptyFilters = { query: '', skill: '', role: '' }
const input = 'w-full rounded-lg border border-slate-600 bg-slate-950 px-3 py-2 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300'
const primary = 'rounded-lg bg-emerald-300 px-4 py-2 font-semibold text-slate-950 hover:bg-emerald-200 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 disabled:opacity-50'
const secondary = 'rounded-lg border border-slate-600 px-4 py-2 font-semibold text-slate-100 hover:border-emerald-300 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 disabled:opacity-50'
const statuses: Record<Status, string> = { DRAFT: 'Draft', OPEN: 'Open', CLOSED: 'Closed', ARCHIVED: 'Archived' }

function SkillTags({ names }: { names: string[] }) {
  return <ul className="flex flex-wrap gap-2" aria-label="Required skills">
    {names.map(name => <li key={name} className="rounded-full border border-slate-600 px-2.5 py-0.5 text-sm text-slate-200">{name}</li>)}
  </ul>
}

function ProjectList({ mode, token, onExpired, onOpen, onCreate }: Props & {
  onOpen: (id: string) => void
  onCreate: () => void
}) {
  const [filters, setFilters] = useState(emptyFilters)
  const [applied, setApplied] = useState<Filters>(emptyFilters)
  const [page, setPage] = useState(0)
  const [result, setResult] = useState<Page | null>(null)
  const [error, setError] = useState('')
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    let active = true
    const params = new URLSearchParams({ page: String(page) })
    if (mode === 'discover') {
      for (const [key, value] of Object.entries(applied)) {
        if (value.trim()) params.set(key, value.trim())
      }
    }
    if (mode === 'workspaces') params.set('includeJoined', 'true')
    const path = mode === 'discover' ? '/projects' : '/me/projects'
    request<Page>(`${path}?${params}`, 'GET', undefined, token).then(data => {
      if (active) setResult(data)
    }).catch(issue => {
      if (!active) return
      if (issue instanceof ApiError && issue.status === 401) onExpired()
      else setError(describeError(issue))
    })
    return () => { active = false }
  }, [applied, attempt, mode, onExpired, page, token])

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setResult(null)
    setError('')
    setPage(0)
    setApplied({ ...filters })
  }

  function changePage(next: number) {
    setResult(null)
    setError('')
    setPage(next)
  }

  return <section>
    <div className="flex flex-wrap justify-between gap-4">
      <h1 className="text-3xl font-semibold tracking-tight">{listTitles[mode]}</h1>
      {mode === 'mine' && <button type="button" className={primary} onClick={onCreate}>New project</button>}
    </div>
    {mode === 'discover' && <form onSubmit={search} className="my-6 grid gap-3 rounded-xl border border-slate-700 p-4 sm:grid-cols-2 lg:grid-cols-[2fr_1fr_1fr_auto] lg:items-end">
      <label className="grid gap-1.5 text-sm font-medium">Search
        <input className={input} maxLength={120} value={filters.query}
          onChange={event => setFilters({ ...filters, query: event.target.value })} />
      </label>
      <label className="grid gap-1.5 text-sm font-medium">Skill
        <input className={input} maxLength={50} value={filters.skill}
          onChange={event => setFilters({ ...filters, skill: event.target.value })} />
      </label>
      <label className="grid gap-1.5 text-sm font-medium">Role
        <input className={input} maxLength={80} value={filters.role}
          onChange={event => setFilters({ ...filters, role: event.target.value })} />
      </label>
      <button className={primary}>Search projects</button>
    </form>}
    {error ? <div className="mt-5 flex flex-wrap items-center gap-3">
      <p role="alert" className="text-rose-300">{error}</p>
      <button type="button" className={secondary} onClick={() => {
        setError('')
        setAttempt(value => value + 1)
      }}>Retry</button>
    </div> : result ? <>
      {!result.items.length && <p role="status" className="my-6 text-slate-300">
        {mode === 'discover' ? 'No open projects match this search.'
          : mode === 'workspaces' ? 'You have no workspaces on this page.' : 'You have no projects on this page.'}
      </p>}
      <ul className="my-6 grid gap-4 md:grid-cols-2 xl:grid-cols-3">
        {result.items.map(project => <li key={project.id} className="grid min-w-0 gap-3 rounded-xl border border-slate-700 bg-slate-950/60 p-5">
          <div className="flex items-start justify-between gap-3">
            <h2 className="min-w-0 break-words text-lg font-semibold">
              <button type="button" className="text-left text-emerald-300 hover:underline" onClick={() => onOpen(project.id)}>{project.title}</button>
            </h2>
            {mode !== 'discover' && <span className="shrink-0 text-sm text-slate-300">{statuses[project.status]}</span>}
          </div>
          <p className="line-clamp-3 break-words text-sm text-slate-300">{project.description}</p>
          {project.requiredSkills.length > 0 && <SkillTags names={project.requiredSkills} />}
        </li>)}
      </ul>
      {(result.page > 0 || result.hasNext) && <div className="flex flex-wrap items-center gap-3" aria-label="Project pages">
        <button type="button" className={secondary} disabled={result.page === 0} onClick={() => changePage(result.page - 1)}>Previous</button>
        <span className="text-sm text-slate-300">Page {result.page + 1}</span>
        <button type="button" className={secondary} disabled={!result.hasNext} onClick={() => changePage(result.page + 1)}>Next</button>
      </div>}
    </> : <p className="mt-5 text-slate-300" role="status">Loading projects…</p>}
  </section>
}

function ProjectDetail({ id, mode, token, onExpired, onBack, onEdit, onWorkspace, backLabel }: Props & {
  id: string
  onBack: () => void
  onEdit: (project: Project) => void
  onWorkspace: () => void
  backLabel?: string
}) {
  const [project, setProject] = useState<Project | null>(null)
  const [issue, setIssue] = useState('')
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')

  useEffect(() => {
    let active = true
    request<Project>(`/projects/${id}`, 'GET', undefined, token).then(data => {
      if (active) setProject(data)
    }).catch(error => {
      if (!active) return
      if (error instanceof ApiError && error.status === 401) onExpired()
      else setIssue(describeError(error))
    })
    return () => { active = false }
  }, [id, onExpired, token])

  async function changeStatus(status: Status) {
    setBusy(true)
    setIssue('')
    setNotice('')
    try {
      const updated = await request<Project>(`/projects/${id}`, 'PATCH', { status }, token)
      setProject(updated)
      setNotice(status === 'OPEN' ? 'Project published.' : status === 'CLOSED' ? 'Project closed.' : 'Project archived.')
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) onExpired()
      else setIssue(describeError(error))
    } finally {
      setBusy(false)
    }
  }

  return <section className="max-w-3xl">
    <button type="button" className="mb-5 text-sm font-semibold text-emerald-300 hover:underline" onClick={onBack}>
      {backLabel ?? (mode === 'mine' ? 'Back to my projects' : 'Back to discovery')}
    </button>
    {issue && <p role="alert" className="mb-4 text-rose-300">{issue}</p>}
    {!project && !issue && <p role="status">Loading project…</p>}
    {project && <>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <h1 className="break-words text-3xl font-semibold tracking-tight">{project.title}</h1>
        <p className="text-sm text-slate-300">{statuses[project.status]} · {project.memberCount} of {project.capacity} seats filled</p>
      </div>
      <p className="my-5 whitespace-pre-wrap break-words text-slate-200">{project.description}</p>
      {project.meetingSchedule !== 'UNSPECIFIED' && <p className="text-sm text-slate-300">
        Meeting time · {scheduleLabel(project.meetingSchedule)}
      </p>}
      {project.requiredSkills.length > 0 && <div className="my-6">
        <h2 className="mb-2 font-semibold">Required skills</h2>
        <SkillTags names={project.requiredSkills} />
      </div>}
      {project.roles.length > 0 && <div className="my-6">
        <h2 className="mb-2 font-semibold">Open roles</h2>
        <ul className="grid gap-2">
          {project.roles.map(role => <li key={role.id} className="flex justify-between gap-4 rounded-lg border border-slate-700 px-3 py-2">
            <span className="break-words">{role.title}</span>
            <span className="shrink-0 text-slate-300">{role.slots} {role.slots === 1 ? 'slot' : 'slots'}</span>
          </li>)}
        </ul>
      </div>}
      {notice && <p role="status" className="my-4 text-emerald-300">{notice}</p>}
      {mode === 'mine' && project.status !== 'ARCHIVED' && <div className="mt-6 flex flex-wrap gap-3">
        {project.status === 'DRAFT' && <button type="button" disabled={busy} className={primary} onClick={() => void changeStatus('OPEN')}>Publish project</button>}
        <button type="button" disabled={busy} className={secondary} onClick={() => onEdit(project)}>Edit project</button>
        {project.status === 'OPEN' && <button type="button" disabled={busy} className={secondary} onClick={() => void changeStatus('CLOSED')}>Close project</button>}
        {(project.status === 'OPEN' || project.status === 'CLOSED') &&
          <button type="button" disabled={busy} className={secondary} onClick={() => void changeStatus('ARCHIVED')}>Archive project</button>}
      </div>}
      {project.viewerRole && <button type="button" className={`mt-6 ${primary}`} onClick={onWorkspace}>Open workspace</button>}
      <ProjectParticipation project={project} token={token} onExpired={onExpired} onAccepted={() => {
        setProject(current => current && ({ ...current, memberCount: current.memberCount + 1 }))
      }} />
    </>}
  </section>
}

function ProjectEditor({ project, token, onExpired, onCancel, onSaved }: {
  project?: Project
  token: string
  onExpired: () => void
  onCancel: () => void
  onSaved: (id: string) => void
}) {
  const [title, setTitle] = useState(project?.title ?? '')
  const [description, setDescription] = useState(project?.description ?? '')
  const [capacity, setCapacity] = useState(project?.capacity ?? 4)
  const [meetingSchedule, setMeetingSchedule] = useState<Schedule>(project?.meetingSchedule ?? 'UNSPECIFIED')
  const [skills, setSkills] = useState(project?.requiredSkills.join('\n') ?? '')
  const [roles, setRoles] = useState<RoleField[]>(project?.roles.map((role, index) => ({ ...role, key: index })) ?? [])
  const [nextKey, setNextKey] = useState(roles.length)
  const [busy, setBusy] = useState(false)
  const [issue, setIssue] = useState<{ message: string; fields?: Record<string, string> } | null>(null)

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setIssue(null)
    const path = project ? `/projects/${project.id}` : '/projects'
    try {
      const saved = await request<Project>(path, project ? 'PATCH' : 'POST', {
        title, description, capacity, meetingSchedule,
        requiredSkills: skills.split('\n').map(skill => skill.trim()).filter(Boolean),
        roles: roles.map(role => ({ title: role.title, slots: role.slots })),
      }, token)
      onSaved(saved.id)
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) onExpired()
      else setIssue({ message: describeError(error), fields: error instanceof ApiError ? error.fieldErrors : undefined })
    } finally {
      setBusy(false)
    }
  }

  function editRole(key: number, values: Partial<RoleField>) {
    setRoles(roles.map(role => role.key === key ? { ...role, ...values } : role))
  }

  return <section className="max-w-3xl">
    <h1 className="text-3xl font-semibold tracking-tight">{project ? 'Edit project' : 'New project'}</h1>
    {issue && <div role="alert" className="mt-4 rounded-lg border border-rose-800 p-3 text-sm text-rose-300">
      <p>{issue.message}</p>
      {Object.entries(issue.fields ?? {}).map(([field, message]) => <p key={field} className="mt-1">{field === 'requiredSkills' || field.startsWith('requiredSkills[') ? 'Required skills' : field.startsWith('roles') ? 'Roles' : field} — {message}</p>)}
    </div>}
    <form className="mt-6" onSubmit={save}>
      <fieldset disabled={busy} className="grid gap-4">
        <label className="grid gap-1.5 text-sm font-medium">Project title
          <input className={input} required maxLength={120} value={title} onChange={event => setTitle(event.target.value)} />
        </label>
        <label className="grid gap-1.5 text-sm font-medium">Description
          <textarea className={input} required rows={5} maxLength={3000} value={description} onChange={event => setDescription(event.target.value)} />
        </label>
        <label className="grid gap-1.5 text-sm font-medium">Team capacity
          <input className={`max-w-28 ${input}`} type="number" min={1} max={50} required value={Number.isNaN(capacity) ? '' : capacity}
            onChange={event => setCapacity(event.target.valueAsNumber)} />
          <span className="text-slate-400">Includes you as the owner.</span>
        </label>
        <label className="grid gap-1.5 text-sm font-medium">Meeting time
          <select className={input} value={meetingSchedule} onChange={event => setMeetingSchedule(event.target.value as Schedule)}>
            <ScheduleOptions />
          </select>
        </label>
        <label className="grid gap-1.5 text-sm font-medium">Required skills
          <textarea className={input} rows={3} value={skills} onChange={event => setSkills(event.target.value)} />
          <span className="text-slate-400">Enter one skill per line.</span>
        </label>
        <fieldset className="grid gap-3 rounded-xl border border-slate-700 px-4 pb-4 pt-2">
          <legend className="px-1 text-sm font-semibold">Open roles</legend>
          {roles.map((role, index) => <div key={role.key} className="grid items-end gap-3 sm:grid-cols-[1fr_5rem_auto]">
            <label className="grid gap-1.5 text-sm">Role {index + 1} title
              <input className={input} maxLength={80} required value={role.title}
                onChange={event => editRole(role.key, { title: event.target.value })} />
            </label>
            <label className="grid gap-1.5 text-sm">Slots
              <input className={input} type="number" min={1} max={49} required value={Number.isNaN(role.slots) ? '' : role.slots}
                onChange={event => editRole(role.key, { slots: event.target.valueAsNumber })} />
            </label>
            <button type="button" className={secondary} aria-label={`Remove role ${index + 1}`}
              onClick={() => setRoles(roles.filter(item => item.key !== role.key))}>Remove</button>
          </div>)}
          <button type="button" className={`justify-self-start ${secondary}`} disabled={roles.length >= 20} onClick={() => {
            setRoles([...roles, { key: nextKey, title: '', slots: 1 }])
            setNextKey(nextKey + 1)
          }}>Add role</button>
        </fieldset>
        <div className="flex flex-wrap gap-3">
          <button className={primary}>{busy ? 'Saving…' : project ? 'Save changes' : 'Save draft'}</button>
          <button type="button" className={secondary} onClick={onCancel}>Cancel</button>
        </div>
      </fieldset>
    </form>
  </section>
}

export function ProjectWorkspace({ initialProjectId, onBackToRecommendations, ...props }: Props & {
  initialProjectId?: string
  onBackToRecommendations?: () => void
}) {
  const [view, setView] = useState<ProjectView>(() => {
    if (!initialProjectId) return { kind: 'list' }
    return props.mode === 'workspaces' ? { kind: 'workspace', id: initialProjectId, fromDetail: false }
      : { kind: 'detail', id: initialProjectId }
  })
  function open(id: string) {
    setView(props.mode === 'workspaces' ? { kind: 'workspace', id, fromDetail: false } : { kind: 'detail', id })
  }

  // Keep the list mounted while viewing a result so returning preserves its search and page.
  // Reopen a fresh list after an owner saves or changes a project, when its ordering or status may change.
  const [listVersion, setListVersion] = useState(0)
  const back = () => {
    if (props.mode === 'mine') setListVersion(version => version + 1)
    setView({ kind: 'list' })
  }

  return <>
    <div hidden={view.kind !== 'list'}>
      <ProjectList key={listVersion} {...props} onOpen={open} onCreate={() => setView({ kind: 'create' })} />
    </div>
    {view.kind === 'detail' && <ProjectDetail key={view.id} {...props} id={view.id} onBack={onBackToRecommendations ?? back}
      backLabel={onBackToRecommendations ? 'Back to recommendations' : undefined}
      onEdit={project => setView({ kind: 'edit', project })}
      onWorkspace={() => setView({ kind: 'workspace', id: view.id, fromDetail: true })} />}
    {view.kind === 'workspace' && <Workspace key={view.id} projectId={view.id} token={props.token} onExpired={props.onExpired}
      backLabel={view.fromDetail ? 'Back to project' : 'Back to my workspaces'}
      onBack={() => view.fromDetail ? setView({ kind: 'detail', id: view.id }) : back()} />}
    {(view.kind === 'create' || view.kind === 'edit') && <ProjectEditor project={view.kind === 'edit' ? view.project : undefined}
      token={props.token} onExpired={props.onExpired} onSaved={open}
      onCancel={() => view.kind === 'edit' ? open(view.project.id) : back()} />}
  </>
}

import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, describeError, request } from './identity'

type Status = 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'WITHDRAWN'
type Decision = Exclude<Status, 'PENDING'>
type Application = {
  id: string
  projectId: string
  projectTitle: string
  applicantName: string
  roleTitle: string | null
  pitch: string
  status: Status
}
type Page = { items: Application[]; page: number; hasNext: boolean }
type Member = { userId: string; displayName: string; role: 'OWNER' | 'MEMBER'; roleTitle: string | null }
type SessionProps = { token: string; onExpired: () => void }
type ProjectForApplication = {
  id: string
  status: string
  viewerRole: 'OWNER' | 'MEMBER' | null
  memberCount: number
  capacity: number
  roles: { id: string; title: string; slots: number }[]
}

const primary = 'rounded-lg bg-emerald-300 px-4 py-2 font-semibold text-slate-950 hover:bg-emerald-200 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 disabled:opacity-50'
const secondary = 'rounded-lg border border-slate-600 px-4 py-2 font-semibold text-slate-100 hover:border-emerald-300 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 disabled:opacity-50'
const field = 'w-full rounded-lg border border-slate-600 bg-slate-950 px-3 py-2 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300'
const statusLabels: Record<Status, string> = {
  PENDING: 'Pending', ACCEPTED: 'Accepted', REJECTED: 'Rejected', WITHDRAWN: 'Withdrawn',
}

function report(error: unknown, onExpired: () => void, setError: (message: string) => void) {
  if (error instanceof ApiError && error.status === 401) onExpired()
  else setError(describeError(error))
}

function decisionPath(application: Application) {
  return `/projects/${application.projectId}/applications/${application.id}`
}

function TeamRoster({ projectId, token, onExpired }: SessionProps & { projectId: string }) {
  const [members, setMembers] = useState<Member[] | null>(null)
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    request<Member[]>(`/projects/${projectId}/members`, 'GET', undefined, token).then(result => {
      if (active) setMembers(result)
    }).catch(issue => {
      if (active) report(issue, onExpired, setError)
    })
    return () => { active = false }
  }, [projectId, token, onExpired])

  if (error) return <p role="alert" className="text-sm text-rose-300">{error}</p>
  if (!members) return <p role="status" className="text-sm text-slate-300">Loading team…</p>
  return <ul className="grid gap-2">
    {members.map(member => <li key={member.userId} className="flex flex-wrap justify-between gap-2 rounded-lg border border-slate-700 px-3 py-2">
      <span className="break-words">{member.displayName || (member.role === 'OWNER' ? 'Project owner' : 'Student')}</span>
      <span className="text-sm text-slate-300">{member.role === 'OWNER' ? 'Owner' : member.roleTitle || 'Member'}</span>
    </li>)}
  </ul>
}

function ApplicationList({ token, onExpired, projectId, canAccept, onAccepted }: SessionProps & {
  projectId?: string
  canAccept?: boolean
  onAccepted?: () => void
}) {
  const [applicationPage, setApplicationPage] = useState<Page | null>(null)
  const [page, setPage] = useState(0)
  const [loadAttempt, setLoadAttempt] = useState(0)
  const [loadError, setLoadError] = useState('')
  const [actionError, setActionError] = useState('')
  const [notice, setNotice] = useState('')
  const [working, setWorking] = useState(false)
  const [team, setTeam] = useState<string | null>(null)
  const owner = Boolean(projectId)

  useEffect(() => {
    let active = true
    const path = projectId ? `/projects/${projectId}/applications` : '/me/applications'
    request<Page>(`${path}?page=${page}`, 'GET', undefined, token).then(result => {
      if (active) setApplicationPage(result)
    }).catch(issue => {
      if (active) report(issue, onExpired, setLoadError)
    })
    return () => { active = false }
  }, [projectId, page, loadAttempt, token, onExpired])

  async function decide(application: Application, status: Decision) {
    setWorking(true)
    setActionError('')
    setNotice('')
    try {
      const updated = await request<Application>(decisionPath(application), 'PATCH', { status }, token)
      setApplicationPage(previous => previous && ({
        ...previous, items: previous.items.map(item => item.id === updated.id ? updated : item),
      }))
      if (status === 'ACCEPTED') onAccepted?.()
      setNotice(`Application ${statusLabels[status].toLowerCase()}.`)
    } catch (error) {
      report(error, onExpired, setActionError)
    } finally {
      setWorking(false)
    }
  }

  function load(next: number) {
    setApplicationPage(null)
    setLoadError('')
    setActionError('')
    setNotice('')
    setTeam(null)
    setPage(next)
    setLoadAttempt(value => value + 1)
  }

  return <>
    {notice && <p role="status" className="mb-3 text-sm text-emerald-300">{notice}</p>}
    {actionError && <p role="alert" className="mb-3 text-sm text-rose-300">{actionError}</p>}
    {loadError ? <div className="flex flex-wrap items-center gap-3">
      <p role="alert" className="text-sm text-rose-300">{loadError}</p>
      <button type="button" className={secondary} onClick={() => load(page)}>Retry</button>
    </div> : !applicationPage ? <p role="status" className="text-sm text-slate-300">Loading applications…</p>
      : <>
        {!applicationPage.items.length && <p className="text-sm text-slate-300">
          {owner ? 'No applications for this project yet.' : 'You have no applications on this page.'}
        </p>}
        <ul className="grid gap-3">
          {applicationPage.items.map(application => <li key={application.id} className="grid gap-3 rounded-xl border border-slate-700 bg-slate-950/50 p-4">
            <div className="flex flex-wrap items-start justify-between gap-2">
              <h3 className="break-words font-semibold">{owner ? application.applicantName || 'Student' : application.projectTitle}</h3>
              <span className="text-sm text-slate-300">{statusLabels[application.status]}</span>
            </div>
            {application.roleTitle && <p className="text-sm text-slate-300">{application.roleTitle}</p>}
            <p className="whitespace-pre-wrap break-words text-sm text-slate-100">{application.pitch}</p>
            {application.status === 'PENDING' && <div className="flex flex-wrap gap-2">
              {owner ? <>
                {canAccept && <button type="button" className={primary} disabled={working}
                  onClick={() => void decide(application, 'ACCEPTED')}>Accept</button>}
                <button type="button" className={secondary} disabled={working}
                  onClick={() => void decide(application, 'REJECTED')}>Reject</button>
              </> : <button type="button" className={secondary} disabled={working}
                onClick={() => void decide(application, 'WITHDRAWN')}>Withdraw</button>}
            </div>}
            {!owner && application.status === 'ACCEPTED' && <>
              <button type="button" className={`justify-self-start ${secondary}`} aria-expanded={team === application.id}
                onClick={() => setTeam(team === application.id ? null : application.id)}>
                {team === application.id ? 'Hide team' : 'View team'}
              </button>
              {team === application.id && <TeamRoster projectId={application.projectId} token={token} onExpired={onExpired} />}
            </>}
          </li>)}
        </ul>
        {(page > 0 || applicationPage.hasNext) && <div className="mt-4 flex flex-wrap items-center gap-3" aria-label="Application pages">
          <button type="button" className={secondary} disabled={working || page === 0} onClick={() => load(page - 1)}>Previous</button>
          <span className="text-sm text-slate-300">Page {page + 1}</span>
          <button type="button" className={secondary} disabled={working || !applicationPage.hasNext} onClick={() => load(page + 1)}>Next</button>
        </div>}
      </>}
  </>
}

function Apply({ project, token, onExpired }: SessionProps & { project: ProjectForApplication }) {
  const [application, setApplication] = useState<Application | null>(null)
  const [loaded, setLoaded] = useState(false)
  const [pitch, setPitch] = useState('')
  const [role, setRole] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [attempt, setAttempt] = useState(0)
  const projectId = project.id

  useEffect(() => {
    let active = true
    const query = new URLSearchParams({ projectId })
    request<Page>(`/me/applications?${query}`, 'GET', undefined, token).then(result => {
      if (!active) return
      setApplication(result.items[0] ?? null)
      setLoaded(true)
    }).catch(issue => {
      if (active) report(issue, onExpired, setError)
    })
    return () => { active = false }
  }, [projectId, token, onExpired, attempt])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      setApplication(await request<Application>(`/projects/${projectId}/applications`, 'POST',
        { pitch, roleOpeningId: role || null }, token))
    } catch (issue) {
      report(issue, onExpired, setError)
    } finally {
      setBusy(false)
    }
  }

  return <section className="mt-8 border-t border-slate-700 pt-6">
    <h2 className="mb-3 text-xl font-semibold">Your application</h2>
    {error && <p role="alert" className="mb-3 text-sm text-rose-300">{error}</p>}
    {!loaded ? error ? <button type="button" className={secondary} onClick={() => {
      setError('')
      setAttempt(value => value + 1)
    }}>Retry</button> : <p role="status" className="text-sm text-slate-300">Checking application status…</p>
      : application ? <p role="status" className="text-slate-200">{statusLabels[application.status]}. Manage this in My applications.</p>
        : project.status !== 'OPEN' ? <p className="text-slate-300">This project has closed applications.</p>
          : project.memberCount >= project.capacity ? <p className="text-slate-300">This project is full.</p>
            : <form onSubmit={submit}>
              <fieldset disabled={busy} className="grid gap-3">
                {project.roles.length > 0 && <label className="grid gap-1.5 text-sm font-medium">Role
                  <select className={field} value={role} onChange={event => setRole(event.target.value)}>
                    <option value="">No specific role</option>
                    {project.roles.map(opening => <option key={opening.id} value={opening.id}>{opening.title}</option>)}
                  </select>
                </label>}
                <label className="grid gap-1.5 text-sm font-medium">Pitch
                  <textarea className={field} required maxLength={1000} rows={4} value={pitch}
                    onChange={event => setPitch(event.target.value)} aria-describedby="application-pitch-hint" />
                  <span id="application-pitch-hint" className="text-slate-400">Tell the owner what you’d contribute. Up to 1,000 characters.</span>
                </label>
                <button className={`justify-self-start ${primary}`}>{busy ? 'Sending…' : 'Submit application'}</button>
              </fieldset>
            </form>}
  </section>
}

export function ProjectParticipation({ project, token, onExpired, onAccepted }: SessionProps & {
  project: ProjectForApplication
  onAccepted: () => void
}) {
  const [teamVersion, setTeamVersion] = useState(0)
  if (!project.viewerRole) return <Apply project={project} token={token} onExpired={onExpired} />
  return <>
    <section className="mt-8 border-t border-slate-700 pt-6">
      <h2 className="mb-3 text-xl font-semibold">Team</h2>
      <TeamRoster key={teamVersion} projectId={project.id} token={token} onExpired={onExpired} />
    </section>
    {project.viewerRole === 'OWNER' && <section className="mt-8 border-t border-slate-700 pt-6">
      <h2 className="mb-3 text-xl font-semibold">Applications</h2>
      <ApplicationList projectId={project.id} token={token} onExpired={onExpired}
        canAccept={(project.status === 'OPEN' || project.status === 'CLOSED') && project.memberCount < project.capacity}
        onAccepted={() => { setTeamVersion(version => version + 1); onAccepted() }} />
    </section>}
  </>
}

export function MyApplications(props: SessionProps) {
  return <section className="max-w-3xl">
    <h1 className="mb-6 text-3xl font-semibold tracking-tight">My applications</h1>
    <ApplicationList {...props} />
  </section>
}

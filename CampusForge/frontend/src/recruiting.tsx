import { useEffect, useState } from 'react'
import { ApiError, describeError, request } from './identity'
import { ApplicationList } from './applications'

type Session = { token: string; onExpired: () => void }
type Project = { id: string; title: string; status: 'DRAFT' | 'OPEN' | 'CLOSED' | 'ARCHIVED' }
type Page = { items: Project[]; hasNext: boolean }
type RecruitingFeed = {
  remainingSeats: number
  roles: { id: string; title: string; available: number; slots: number }[]
  items: { id: string; displayName: string; matchedSkills: string[]; relatedAreas: string[]; scheduleMatch: boolean }[]
}

const button = 'btn btn-secondary'

function report(issue: unknown, onExpired: () => void, showError: (message: string) => void) {
  if (issue instanceof ApiError && issue.status === 401) onExpired()
  else showError(describeError(issue))
}

export function Recruiting({ token, onExpired }: Session) {
  const [projects, setProjects] = useState<Page | null>(null)
  const [page, setPage] = useState(0)
  const [attempt, setAttempt] = useState(0)
  const [selected, setSelected] = useState('')
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    request<Page>(`/me/projects?page=${page}`, 'GET', undefined, token).then(result => {
      if (!active) return
      setProjects(result)
      setSelected(result.items[0]?.id ?? '')
    }).catch(issue => {
      if (active) report(issue, onExpired, setError)
    })
    return () => { active = false }
  }, [token, page, attempt, onExpired])

  function load(next: number) {
    setProjects(null)
    setError('')
    setSelected('')
    setPage(next)
    setAttempt(value => value + 1)
  }

  const project = projects?.items.find(item => item.id === selected)
  return <section>
    <h1 className="mb-5 page-heading">Recruiting</h1>
    {error && <div className="flex items-center gap-3">
      <p role="alert" className="text-rose-300">{error}</p>
      <button type="button" className={button} onClick={() => load(page)}>Retry</button>
    </div>}
    {!projects && !error && <p role="status">Loading your projects…</p>}
    {projects && projects.items.length === 0 && <p role="status" className="text-slate-300">Create a project in My projects to start recruiting.</p>}
    {projects && projects.items.length > 0 && <label className="glass mb-5 grid max-w-md gap-2 p-4 text-sm font-medium">Your project
      <select value={selected} className="field"
        onChange={event => setSelected(event.target.value)}>
        {projects.items.map(item => <option key={item.id} value={item.id}>{item.title}</option>)}
      </select>
    </label>}
    {projects && (page > 0 || projects.hasNext) && <div className="mb-5 flex flex-wrap gap-2">
      <button type="button" className={button} disabled={page === 0} onClick={() => load(page - 1)}>Previous projects</button>
      <button type="button" className={button} disabled={!projects.hasNext} onClick={() => load(page + 1)}>Next projects</button>
    </div>}
    {project && <ProjectRecruiting key={project.id} project={project} token={token} onExpired={onExpired} />}
  </section>
}

function ProjectRecruiting({ project, token, onExpired }: Session & { project: Project }) {
  const [feed, setFeed] = useState<RecruitingFeed | null>(null)
  const [error, setError] = useState('')
  const [attempt, setAttempt] = useState(0)
  useEffect(() => {
    let active = true
    request<RecruitingFeed>(`/projects/${project.id}/recruiting`, 'GET', undefined, token)
      .then(result => { if (active) setFeed(result) })
      .catch(issue => { if (active) report(issue, onExpired, setError) })
    return () => { active = false }
  }, [token, project.id, attempt, onExpired])

  const acceptsApplications = project.status === 'OPEN' || project.status === 'CLOSED'
  return <div className="recruiting-columns grid items-start gap-5">
    <section className="grid content-start gap-4 glass p-5 sm:p-6">
      <h2 className="text-xl font-semibold">Applications</h2>
      <ApplicationList projectId={project.id} token={token} onExpired={onExpired}
        canAccept={acceptsApplications && (feed?.remainingSeats ?? 0) > 0}
        onAccepted={() => {
          setFeed(current => current && ({ ...current, remainingSeats: Math.max(0, current.remainingSeats - 1) }))
          setAttempt(value => value + 1)
        }} />
    </section>
    <section className="grid content-start gap-4 glass p-5 sm:p-6">
      <h2 className="text-xl font-semibold">Suggested teammates</h2>
      {!feed && !error && <p role="status" className="text-sm">Loading teammate suggestions…</p>}
      {error && <div className="flex flex-wrap items-center gap-2">
        <p role="alert" className="text-sm text-rose-300">{error}</p>
        <button type="button" className={button} onClick={() => { setError(''); setAttempt(value => value + 1) }}>Retry</button>
      </div>}
      {feed && <>
        <p className="text-sm text-slate-300">{feed.remainingSeats} of the team’s seats available</p>
        {feed.roles.length > 0 && <ul aria-label="Role availability" className="grid gap-1 text-sm text-slate-300">
          {feed.roles.map(role => <li key={role.id}>{role.title} · {Math.min(feed.remainingSeats, role.available)} available of {role.slots}</li>)}
        </ul>}
        {project.status !== 'OPEN' ? <p className="text-sm text-slate-300">Publish an open project to see suggested teammates.</p>
          : feed.items.length === 0 ? <p className="text-sm text-slate-300">{feed.remainingSeats === 0 ? 'The team is full.' : 'No matching students have opted in yet.'}</p>
            : <ul className="grid gap-3">
              {feed.items.map(person => <li key={person.id} className="grid gap-2 glass-inset p-3">
                <h3 className="font-semibold">{person.displayName || 'Student'}</h3>
                {person.matchedSkills.length > 0 && <p className="text-sm">Matches {person.matchedSkills.join(', ')}.</p>}
                {person.relatedAreas.length > 0 && <p className="text-sm">The skill model found related skills in {person.relatedAreas.join(', ')}.</p>}
                {person.scheduleMatch && <p className="text-sm">Prefers the same meeting time.</p>}
              </li>)}
            </ul>}
      </>}
    </section>
  </div>
}

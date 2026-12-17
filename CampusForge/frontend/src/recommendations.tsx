import { useEffect, useState } from 'react'
import { ArrowRight } from 'lucide-react'
import { ApiError, describeError, request } from './identity'

type Recommendation = {
  project: { id: string; title: string; description: string; remainingSeats: number }
  reasons: { kind: string; text: string }[]
}

export function Recommendations({ token, onExpired, onOpen }: {
  token: string
  onExpired: () => void
  onOpen: (projectId: string) => void
}) {
  const [items, setItems] = useState<Recommendation[] | null>(null)
  const [error, setError] = useState('')
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    let active = true
    request<{ items: Recommendation[] }>('/me/recommendations', 'GET', undefined, token)
      .then(data => { if (active) setItems(data.items) })
      .catch(issue => {
        if (!active) return
        if (issue instanceof ApiError && issue.status === 401) onExpired()
        else setError(describeError(issue))
      })
    return () => { active = false }
  }, [token, attempt, onExpired])

  return <section>
    <header className="mb-6">
      <div>
        <h1 className="page-heading">Recommended projects</h1>
        <p className="page-subtitle mt-2">Explore open projects ranked on your skills, interests, and meeting time.</p>
      </div>
    </header>
    {error && <div className="flex flex-wrap items-center gap-3">
      <p role="alert" className="text-rose-300">{error}</p>
      <button type="button" className="btn btn-secondary" onClick={() => {
        setError('')
        setAttempt(value => value + 1)
      }}>Retry</button>
    </div>}
    {!items && !error && <p role="status">Loading recommendations…</p>}
    {items?.length === 0 && <p role="status" className="text-slate-300">There are no open projects you can apply to right now.</p>}
    {items && items.length > 0 && <ol className="project-directory glass">
      {items.map(({ project, reasons }) => <li key={project.id} className="directory-row recommendation-row">
        <div className="directory-info">
          <h2 className="project-title break-words">
            <button type="button" className="directory-link" onClick={() => onOpen(project.id)}>{project.title}
              <ArrowRight size={15} aria-hidden="true" />
            </button>
          </h2>
          <p className="line-clamp-3 break-words text-sm leading-relaxed text-slate-300">{project.description}</p>
          <span className="status-pill self-start" data-tone="positive">{project.remainingSeats} {project.remainingSeats === 1 ? 'seat' : 'seats'} open</span>
        </div>
        <div className="recommendation-reasons">
          <h3>Why it’s recommended</h3>
          <ul aria-label="Why this project was recommended">
            {reasons.map(reason => <li key={reason.kind}>{reason.text}</li>)}
          </ul>
        </div>
      </li>)}
    </ol>}
  </section>
}

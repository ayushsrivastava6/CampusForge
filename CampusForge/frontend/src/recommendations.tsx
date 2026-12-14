import { useEffect, useState } from 'react'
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
    <h1 className="mb-5 text-3xl font-semibold tracking-tight">Recommended projects</h1>
    {error && <div className="flex flex-wrap items-center gap-3">
      <p role="alert" className="text-rose-300">{error}</p>
      <button type="button" className="rounded-lg border border-slate-600 px-3 py-2 text-sm" onClick={() => {
        setError('')
        setAttempt(value => value + 1)
      }}>Retry</button>
    </div>}
    {!items && !error && <p role="status">Loading recommendations…</p>}
    {items?.length === 0 && <p role="status" className="text-slate-300">There are no open projects you can apply to right now.</p>}
    {items && items.length > 0 && <ol className="grid gap-4 lg:grid-cols-2">
      {items.map(({ project, reasons }) => <li key={project.id} className="grid min-w-0 gap-3 rounded-xl border border-slate-700 bg-slate-950/60 p-5">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <h2 className="min-w-0 break-words text-lg font-semibold">
            <button type="button" className="text-left text-emerald-300 hover:underline focus-visible:outline-2 focus-visible:outline-emerald-300"
              onClick={() => onOpen(project.id)}>{project.title}</button>
          </h2>
          <span className="text-sm text-slate-300">{project.remainingSeats} {project.remainingSeats === 1 ? 'seat' : 'seats'} open</span>
        </div>
        <p className="line-clamp-3 break-words text-sm text-slate-300">{project.description}</p>
        <ul aria-label="Why this project was recommended" className="grid gap-1 border-t border-slate-700 pt-3 text-sm">
          {reasons.map(reason => <li key={reason.kind} className="break-words">{reason.text}</li>)}
        </ul>
      </li>)}
    </ol>}
  </section>
}

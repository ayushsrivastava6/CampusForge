import { useState } from 'react'
import { ApiError, describeError, request } from './identity'

export function ResumeSkills({ token, onExpired, onImport }: {
  token: string
  onExpired: () => void
  onImport: (skills: string[]) => boolean
}) {
  const [suggested, setSuggested] = useState<string[]>([])
  const [selected, setSelected] = useState<string[]>([])
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')

  async function analyze(file: File) {
    setBusy(true)
    setError('')
    setNotice('')
    setSuggested([])
    setSelected([])
    try {
      const body = new FormData()
      body.append('file', file)
      const result = await request<{ skills: string[] }>('/me/resume/skills', 'POST', body, token)
      setSuggested(result.skills)
      if (result.skills.length === 0) setNotice('No supported skills were found. You can enter your skills manually.')
    } catch (issue) {
      if (issue instanceof ApiError && issue.status === 401) onExpired()
      else setError(describeError(issue))
    } finally {
      setBusy(false)
    }
  }

  return <section className="grid gap-3 glass p-4">
    <label className="grid gap-2 text-sm font-semibold">
      Import skills from a resume
      <input type="file" accept=".pdf,.docx,.txt" disabled={busy}
        className="w-full text-sm file:mr-3 file:rounded file:border-0 file:bg-[var(--file-fill)] file:px-3 file:py-2 file:text-white"
        onChange={event => {
          const file = event.target.files?.[0]
          event.target.value = ''
          if (file) void analyze(file)
        }} />
    </label>
    <p className="text-sm text-slate-400">PDF, DOCX, or TXT, up to 2 MB. Choose which suggestions to add to your profile.</p>
    {busy && <p role="status" className="text-sm">Analyzing resume…</p>}
    {notice && <p role="status" className="text-sm text-emerald-300">{notice}</p>}
    {error && <p role="alert" className="text-sm text-rose-300">{error}</p>}
    {suggested.length > 0 && <fieldset className="grid gap-2">
      <legend className="mb-2 text-sm font-medium">Suggested skills</legend>
      <div className="flex flex-wrap gap-2">
        {suggested.map(skill => <label key={skill} className="flex items-center gap-1.5 skill-tag">
          <input type="checkbox" checked={selected.includes(skill)} onChange={event => {
            setSelected(current => event.target.checked ? [...current, skill] : current.filter(item => item !== skill))
            setError('')
          }} />{skill}
        </label>)}
      </div>
      <button type="button" className="justify-self-start btn btn-secondary disabled:opacity-50"
        disabled={selected.length === 0} onClick={() => {
          if (!onImport(selected)) {
            setError('A profile can have up to 20 skills. Remove a skill or choose fewer suggestions.')
            return
          }
          setSuggested([])
          setNotice('Skills added to the form. Save your profile to keep them.')
        }}>Add selected skills</button>
    </fieldset>}
  </section>
}

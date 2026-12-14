import { useCallback, useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { ApiError, describeError, request } from './identity'
import type { AccessToken, Profile } from './identity'
import { ProjectWorkspace } from './projects'
import { Recommendations } from './recommendations'
import { ScheduleOptions } from './schedule'
import type { Schedule } from './schedule'
import { MyApplications } from './applications'
import { Notifications, useUnreadNotifications } from './notifications'
import type { NotificationTarget } from './notifications'
import './styles.css'

type Session = { token: string; expiresAt: number }
type Issue = { message: string; fields?: Record<string, string> }
const field = 'w-full rounded-lg border border-slate-600 bg-slate-950 px-3 py-2 text-slate-50 focus:border-emerald-400 focus:outline-2 focus:outline-emerald-400'
const primary = 'rounded-lg bg-emerald-300 px-4 py-2.5 font-semibold text-slate-950 hover:bg-emerald-200 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 disabled:opacity-60'
const secondary = 'font-semibold text-emerald-300 underline-offset-4 hover:underline disabled:opacity-60'

function Field({ name, label, error, children }: { name: string; label: string; error?: string; children: ReactNode }) {
  return <div className="grid gap-1.5">
    <label htmlFor={name} className="text-sm font-medium">{label}</label>
    {children}
    {error && <p id={`${name}-error`} className="text-sm text-rose-300">{error}</p>}
  </div>
}

function issueFor(error: unknown): Issue {
  return { message: describeError(error), fields: error instanceof ApiError ? error.fieldErrors : undefined }
}

function fieldError(issue: Issue | null, name: string) {
  const message = issue?.fields?.[name]
    ?? Object.entries(issue?.fields ?? {}).find(([key]) => key.startsWith(`${name}[`))?.[1]
  return {
    message,
    props: { 'aria-invalid': Boolean(message), 'aria-describedby': message ? `${name}-error` : undefined },
  }
}

function AuthForm({ onLogin, sessionNotice }: { onLogin: (token: AccessToken) => void; sessionNotice: string }) {
  const [registering, setRegistering] = useState(false)
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState(sessionNotice)
  const [issue, setIssue] = useState<Issue | null>(null)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setIssue(null)
    setNotice('')
    try {
      const credentials = { email: email.trim(), password }
      if (registering) {
        await request('/auth/register', 'POST', credentials)
        setRegistering(false)
        setNotice('Account created. Sign in to set up your profile.')
      } else {
        onLogin(await request<AccessToken>('/auth/login', 'POST', credentials))
      }
      setPassword('')
    } catch (error) {
      setIssue(issueFor(error))
    } finally {
      setBusy(false)
    }
  }

  const emailError = fieldError(issue, 'email')
  const passwordError = fieldError(issue, 'password')
  return <>
    <h1 className="text-3xl font-semibold tracking-tight">{registering ? 'Create your account' : 'Sign in'}</h1>
    {notice && <p role="status" className="mt-4 text-sm text-emerald-300">{notice}</p>}
    {issue && <p role="alert" className="mt-4 text-sm text-rose-300">{issue.message}</p>}
    <form onSubmit={submit} className="mt-6 grid gap-4">
      <Field name="email" label="Email" error={emailError.message}>
        <input id="email" type="email" autoComplete="username" className={field} required maxLength={254}
          value={email} onChange={event => setEmail(event.target.value)} {...emailError.props} />
      </Field>
      <Field name="password" label="Password" error={passwordError.message}>
        <input id="password" type="password" autoComplete={registering ? 'new-password' : 'current-password'}
          className={field} required minLength={registering ? 12 : undefined} maxLength={128}
          value={password} onChange={event => setPassword(event.target.value)} {...passwordError.props}
          aria-describedby={passwordError.message ? 'password-error' : registering ? 'password-hint' : undefined} />
        {registering && <p id="password-hint" className="text-sm text-slate-400">Use at least 12 characters.</p>}
      </Field>
      <button disabled={busy} className={primary}>{registering ? 'Create account' : 'Sign in'}</button>
    </form>
    <button type="button" disabled={busy} className={`mt-5 text-sm ${secondary}`} onClick={() => {
      setRegistering(!registering)
      setPassword('')
      setIssue(null)
      setNotice('')
    }}>{registering ? 'Already have an account? Sign in' : 'Create an account'}</button>
  </>
}

function ProfileForm({ profile, token, onExpired, onSaved }: { profile: Profile; token: string; onExpired: () => void; onSaved: (profile: Profile) => void }) {
  const [displayName, setDisplayName] = useState(profile.displayName)
  const [bio, setBio] = useState(profile.bio)
  const [availability, setAvailability] = useState(profile.availability)
  const [preferredSchedule, setPreferredSchedule] = useState(profile.preferredSchedule)
  const [interests, setInterests] = useState(profile.interests)
  const [skills, setSkills] = useState(profile.skills.join('\n'))
  const [busy, setBusy] = useState(false)
  const [saved, setSaved] = useState(false)
  const [issue, setIssue] = useState<Issue | null>(null)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setSaved(false)
    setIssue(null)
    try {
      const updated = await request<Profile>('/me/profile', 'PATCH', {
        displayName, bio, availability, interests, preferredSchedule,
        skills: skills.split('\n').map(skill => skill.trim()).filter(Boolean),
      }, token)
      setDisplayName(updated.displayName)
      setBio(updated.bio)
      setAvailability(updated.availability)
      setPreferredSchedule(updated.preferredSchedule)
      setInterests(updated.interests)
      setSkills(updated.skills.join('\n'))
      onSaved(updated)
      setSaved(true)
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) onExpired()
      else setIssue(issueFor(error))
    } finally {
      setBusy(false)
    }
  }

  const nameError = fieldError(issue, 'displayName')
  const bioError = fieldError(issue, 'bio')
  const availabilityError = fieldError(issue, 'availability')
  const interestsError = fieldError(issue, 'interests')
  const skillsError = fieldError(issue, 'skills')
  return <>
    <h1 className="text-3xl font-semibold tracking-tight">Your profile</h1>
    {issue && <p role="alert" className="mt-4 text-sm text-rose-300">{issue.message}</p>}
    <form className="mt-6" onSubmit={submit} onChange={() => setSaved(false)}>
      <fieldset disabled={busy} className="grid gap-4">
        <Field name="displayName" label="Display name" error={nameError.message}>
          <input id="displayName" className={field} maxLength={80} value={displayName}
            onChange={event => setDisplayName(event.target.value)} {...nameError.props} />
        </Field>
        <Field name="bio" label="Bio" error={bioError.message}>
          <textarea id="bio" className={field} rows={3} maxLength={500} value={bio}
            onChange={event => setBio(event.target.value)} {...bioError.props} />
        </Field>
        <Field name="availability" label="Availability" error={availabilityError.message}>
          <input id="availability" className={field} maxLength={120} value={availability}
            onChange={event => setAvailability(event.target.value)} {...availabilityError.props} />
        </Field>
        <Field name="preferredSchedule" label="Preferred meeting time">
          <select id="preferredSchedule" className={field} value={preferredSchedule}
            onChange={event => setPreferredSchedule(event.target.value as Schedule)}>
            <ScheduleOptions />
          </select>
        </Field>
        <Field name="interests" label="Interests" error={interestsError.message}>
          <input id="interests" className={field} maxLength={250} value={interests}
            onChange={event => setInterests(event.target.value)} {...interestsError.props} />
        </Field>
        <Field name="skills" label="Skills" error={skillsError.message}>
          <textarea id="skills" className={field} rows={3} value={skills}
            onChange={event => setSkills(event.target.value)} {...skillsError.props}
            aria-describedby={skillsError.message ? 'skills-hint skills-error' : 'skills-hint'} />
          <p id="skills-hint" className="text-sm text-slate-400">Enter one skill per line, up to 20.</p>
        </Field>
        <button className={primary}>{busy ? 'Saving…' : 'Save profile'}</button>
      </fieldset>
      {saved && <p role="status" className="mt-4 text-sm text-emerald-300">Profile saved.</p>}
    </form>
  </>
}

const sections = [
  { id: 'discover', label: 'Discover' },
  { id: 'recommendations', label: 'Recommended' },
  { id: 'mine', label: 'My projects' },
  { id: 'workspaces', label: 'My workspaces' },
  { id: 'applications', label: 'My applications' },
  { id: 'notifications', label: 'Notifications' },
  { id: 'profile', label: 'Profile' },
] as const

function App() {
  const [view, setView] = useState<(typeof sections)[number]['id']>('discover')
  const [targetProjectId, setTargetProjectId] = useState<string>()
  const [notificationRevision, setNotificationRevision] = useState(0)
  const [session, setSession] = useState<Session | null>(null)
  const [sessionNotice, setSessionNotice] = useState('')
  const [profile, setProfile] = useState<Profile | null>(null)
  const [loadError, setLoadError] = useState('')
  const [loadAttempt, setLoadAttempt] = useState(0)

  const signOut = useCallback((notice = '') => {
    setView('discover')
    setTargetProjectId(undefined)
    setSession(null)
    setProfile(null)
    setLoadError('')
    setSessionNotice(notice)
  }, [])
  const expire = useCallback(() => signOut('Your sign-in expired. Sign in again to continue.'), [signOut])

  const unreadCount = useUnreadNotifications(session?.token, notificationRevision, expire)

  function openNotification(target: NotificationTarget, projectId: string) {
    setTargetProjectId(projectId)
    setView(target)
  }

  useEffect(() => {
    if (!session) return
    let active = true
    const timeout = window.setTimeout(expire, Math.max(0, session.expiresAt - Date.now()))
    request<Profile>('/me/profile', 'GET', undefined, session.token).then(result => {
      if (active) setProfile(result)
    }).catch(error => {
      if (!active) return
      if (error instanceof ApiError && error.status === 401) expire()
      else setLoadError(describeError(error))
    })
    return () => {
      active = false
      window.clearTimeout(timeout)
    }
  }, [session, loadAttempt, expire])

  return <main className="min-h-screen bg-slate-950 px-4 py-10 text-slate-50 sm:px-6">
    <section className={`mx-auto rounded-2xl border border-slate-700 bg-slate-900 p-5 sm:p-8 ${!session ? 'max-w-xl' : view === 'profile' ? 'max-w-2xl' : 'max-w-6xl'}`}>
      <header className="mb-6 flex items-center justify-between gap-4 border-b border-slate-700 pb-4">
        <p className="font-semibold text-emerald-300">CampusForge</p>
        {session && <button type="button" className={`text-sm ${secondary}`} onClick={() => signOut()}>Sign out</button>}
      </header>
      {session && <nav aria-label="CampusForge" className="mb-7 flex flex-wrap gap-2">
        {sections.map(section => <button key={section.id} type="button" aria-current={view === section.id ? 'page' : undefined}
          aria-label={section.id === 'notifications' && unreadCount > 0 ? `Notifications, ${unreadCount} unread` : undefined}
          className={`rounded-lg px-3 py-2 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300 ${view === section.id ? 'bg-emerald-300 text-slate-950' : 'bg-slate-800 text-slate-100 hover:bg-slate-700'}`}
          onClick={() => {
            setTargetProjectId(undefined)
            setView(section.id)
          }}>{section.label}
          {section.id === 'notifications' && unreadCount > 0 && <span
            className="ml-2 rounded-full bg-slate-950 px-1.5 py-0.5 text-xs text-emerald-300"
            aria-hidden="true">{unreadCount > 99 ? '99+' : unreadCount}</span>}
        </button>)}
      </nav>}
      {!session ? <AuthForm sessionNotice={sessionNotice} onLogin={token => {
        setSession({ token: token.accessToken, expiresAt: Date.now() + token.expiresIn * 1000 })
      }} /> : view === 'applications' ? <MyApplications token={session.token} onExpired={expire} />
        : view === 'recommendations' ? <Recommendations token={session.token} onExpired={expire}
          onOpen={projectId => { setTargetProjectId(projectId); setView('discover') }} />
        : view === 'notifications' ? <Notifications token={session.token} onExpired={expire}
          onChanged={() => setNotificationRevision(value => value + 1)} onOpen={openNotification} />
        : view !== 'profile' ? <ProjectWorkspace key={targetProjectId ? `${view}/${targetProjectId}` : view} mode={view} token={session.token} onExpired={expire}
          initialProjectId={targetProjectId}
          onBackToRecommendations={view === 'discover' && targetProjectId ? () => {
            setTargetProjectId(undefined)
            setView('recommendations')
          } : undefined} />
        : profile ? <ProfileForm profile={profile} token={session.token} onExpired={expire} onSaved={setProfile} />
        : loadError ? <>
          <p role="alert" className="mb-3 text-rose-300">{loadError}</p>
          <button type="button" className={primary} onClick={() => {
            setLoadError('')
            setLoadAttempt(attempt => attempt + 1)
          }}>Retry</button>
        </> : <p role="status">Loading profile…</p>}
    </section>
  </main>
}

createRoot(document.getElementById('root')!).render(<App />)

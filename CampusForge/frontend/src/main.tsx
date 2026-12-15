import { useCallback, useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { ApiError, describeError, request } from './identity'
import type { AccessToken, Profile } from './identity'
import { ProjectWorkspace } from './projects'
import { Recommendations } from './recommendations'
import { Recruiting } from './recruiting'
import { ResumeSkills } from './resumes'
import { ProfilePhoto, useProfilePhoto } from './profile-photo'
import { ScheduleOptions } from './schedule'
import type { Schedule } from './schedule'
import { MyApplications } from './applications'
import { Notifications, useUnreadNotifications } from './notifications'
import type { NotificationTarget } from './notifications'
import { AccessLayout, AppLayout } from './layout'
import type { SectionId } from './layout'
import '@fontsource-variable/pixelify-sans'
import '@fontsource/ibm-plex-mono/latin-400.css'
import '@fontsource/ibm-plex-mono/latin-600.css'
import '@fontsource/ibm-plex-mono/latin-700.css'
import './styles.css'

type Session = { token: string; expiresAt: number }
type Issue = { message: string; fields?: Record<string, string> }
const field = 'field'
const primary = 'btn btn-primary'
const secondary = 'text-action'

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
    <h1 className="page-heading">{registering ? 'Create your account' : 'Sign in'}</h1>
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

const profileDetailSections = [
  { legend: 'College details', fields: [
    { key: 'collegeName', label: 'College name', maxLength: 160, autoComplete: 'off' },
    { key: 'rollNumber', label: 'Roll number', maxLength: 50, autoComplete: 'off' },
    { key: 'academicYear', label: 'Year of study', maxLength: 40, autoComplete: 'off' },
  ] },
  { legend: 'Work details', fields: [
    { key: 'companyName', label: 'Company name', maxLength: 160, autoComplete: 'organization' },
    { key: 'jobRole', label: 'Job role', maxLength: 100, autoComplete: 'organization-title' },
  ] },
] as const

type ProfileDetailKey = (typeof profileDetailSections)[number]['fields'][number]['key']

function profileDetails(profile: Profile): Pick<Profile, ProfileDetailKey> {
  return {
    collegeName: profile.collegeName,
    rollNumber: profile.rollNumber,
    academicYear: profile.academicYear,
    companyName: profile.companyName,
    jobRole: profile.jobRole,
  }
}

function ProfileForm({ profile, token, photoUrl, onExpired, onSaved, onPhotoChanged }: {
  profile: Profile
  token: string
  photoUrl?: string
  onExpired: () => void
  onSaved: (profile: Profile) => void
  onPhotoChanged: (version: string | null) => void
}) {
  const [displayName, setDisplayName] = useState(profile.displayName)
  const [bio, setBio] = useState(profile.bio)
  const [details, setDetails] = useState(() => profileDetails(profile))
  const [availability, setAvailability] = useState(profile.availability)
  const [preferredSchedule, setPreferredSchedule] = useState(profile.preferredSchedule)
  const [interests, setInterests] = useState(profile.interests)
  const [recruitingVisible, setRecruitingVisible] = useState(profile.recruitingVisible)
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
        displayName, bio, availability, interests, preferredSchedule, recruitingVisible, ...details,
        skills: skills.split('\n').map(skill => skill.trim()).filter(Boolean),
      }, token)
      setDisplayName(updated.displayName)
      setBio(updated.bio)
      setDetails(profileDetails(updated))
      setAvailability(updated.availability)
      setPreferredSchedule(updated.preferredSchedule)
      setInterests(updated.interests)
      setRecruitingVisible(updated.recruitingVisible)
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
    <h1 className="page-heading">Your profile</h1>
    {issue && <p role="alert" className="mt-4 text-sm text-rose-300">{issue.message}</p>}
    <div className="mt-7 grid items-start gap-5 xl:grid-cols-[minmax(0,1fr)_minmax(16rem,.74fr)]"><div className="grid min-w-0 gap-5 xl:col-start-2 xl:row-start-1">
      <ProfilePhoto name={profile.displayName} photoUrl={photoUrl} version={profile.photoVersion}
        token={token} onExpired={onExpired} onChanged={onPhotoChanged} />
      <ResumeSkills token={token} onExpired={onExpired} onImport={incoming => {
        const merged = [...new Set([...skills.split('\n'), ...incoming].map(skill => skill.trim().toLowerCase()).filter(Boolean))]
        if (merged.length > 20) return false
        setSkills(merged.join('\n'))
        setSaved(false)
        return true
      }} />
    </div>
    <form className="glass p-5 sm:p-7 xl:col-start-1 xl:row-start-1" onSubmit={submit} onChange={() => setSaved(false)}>
      <fieldset disabled={busy} className="grid gap-4">
        <Field name="displayName" label="Display name" error={nameError.message}>
          <input id="displayName" className={field} maxLength={80} value={displayName}
            onChange={event => setDisplayName(event.target.value)} {...nameError.props} />
        </Field>
        <Field name="bio" label="Bio" error={bioError.message}>
          <textarea id="bio" className={field} rows={3} maxLength={500} value={bio}
            onChange={event => setBio(event.target.value)} {...bioError.props} />
        </Field>
        {profileDetailSections.map(({ legend, fields }) => <fieldset key={legend} className="glass grid gap-3 px-4 pb-4 pt-2">
          <legend className="px-1 text-sm font-semibold">{legend}</legend>
          {fields.map(({ key, label, maxLength, autoComplete }) => {
            const error = fieldError(issue, key)
            return <Field key={key} name={key} label={label} error={error.message}>
              <input id={key} className={field} maxLength={maxLength} autoComplete={autoComplete} value={details[key]}
                onChange={event => setDetails({ ...details, [key]: event.target.value })} {...error.props} />
            </Field>
          })}
        </fieldset>)}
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
        <label className="grid gap-1.5 text-sm">
          <span className="flex items-center gap-2">
            <input type="checkbox" checked={recruitingVisible} onChange={event => setRecruitingVisible(event.target.checked)} />
            Appear in teammate suggestions
          </span>
          <span className="text-slate-400">Project owners can see your name and matching skills in Recruiting.</span>
        </label>
        <button className={primary}>{busy ? 'Saving…' : 'Save profile'}</button>
      </fieldset>
      {saved && <p role="status" className="mt-4 text-sm text-emerald-300">Profile saved.</p>}
    </form></div>
  </>
}

function App() {
  const [view, setView] = useState<SectionId>('discover')
  const [discoveryVisit, setDiscoveryVisit] = useState(0)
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

  const photoUrl = useProfilePhoto(session?.token, profile?.photoVersion)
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

  if (!session) return <AccessLayout>
    <AuthForm sessionNotice={sessionNotice} onLogin={token => {
      setSession({ token: token.accessToken, expiresAt: Date.now() + token.expiresIn * 1000 })
    }} />
  </AccessLayout>

  return <AppLayout view={view} unread={unreadCount} name={profile?.displayName ?? ''} photoUrl={photoUrl} onSignOut={() => signOut()}
    onNavigate={next => {
      setTargetProjectId(undefined)
      if (next === 'discover') setDiscoveryVisit(visit => visit + 1)
      setView(next)
    }}>
      {view === 'applications' ? <MyApplications token={session.token} onExpired={expire} />
        : view === 'recommendations' ? <Recommendations token={session.token} onExpired={expire}
          onOpen={projectId => { setTargetProjectId(projectId); setView('discover') }} />
        : view === 'recruiting' ? <Recruiting token={session.token} onExpired={expire} />
        : view === 'notifications' ? <Notifications token={session.token} onExpired={expire}
          onChanged={() => setNotificationRevision(value => value + 1)} onOpen={openNotification} />
        : view !== 'profile' ? <ProjectWorkspace key={targetProjectId ? `${view}/${targetProjectId}` : view === 'discover' ? `discover/${discoveryVisit}` : view} mode={view} token={session.token} onExpired={expire}
          initialProjectId={targetProjectId}
          onBackToRecommendations={view === 'discover' && targetProjectId ? () => {
            setTargetProjectId(undefined)
            setView('recommendations')
          } : undefined} />
        : profile ? <ProfileForm profile={profile} token={session.token} photoUrl={photoUrl} onExpired={expire}
          onSaved={updated => setProfile(current => current?.userId === updated.userId
            ? { ...updated, photoVersion: current.photoVersion } : current)}
          onPhotoChanged={photoVersion => setProfile(current => current?.userId === profile.userId
            ? { ...current, photoVersion } : current)} />
        : loadError ? <>
          <p role="alert" className="mb-3 text-rose-300">{loadError}</p>
          <button type="button" className={primary} onClick={() => {
            setLoadError('')
            setLoadAttempt(attempt => attempt + 1)
          }}>Retry</button>
        </> : <p role="status">Loading profile…</p>}
  </AppLayout>
}

createRoot(document.getElementById('root')!).render(<App />)

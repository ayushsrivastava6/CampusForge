import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, describeError, request } from './identity'

export function useProfilePhoto(token?: string, version?: string | null) {
  const [photo, setPhoto] = useState<{ version: string; url: string }>()

  useEffect(() => {
    if (!token || !version) return
    const controller = new AbortController()
    let url: string | undefined

    async function load() {
      try {
        const response = await fetch('/api/v1/me/profile/photo', {
          headers: { Authorization: `Bearer ${token}` },
          cache: 'no-store',
          signal: controller.signal,
        })
        if (!response.ok || !version) return
        const image = await response.blob()
        if (controller.signal.aborted) return
        url = URL.createObjectURL(image)
        setPhoto({ version, url })
      } catch {
        // Keep the initials available if the photo cannot be loaded.
      }
    }

    void load()
    return () => {
      controller.abort()
      if (url) URL.revokeObjectURL(url)
    }
  }, [token, version])

  return token && version && photo?.version === version ? photo.url : undefined
}

export function Avatar({ name, photoUrl, large = false }: { name: string; photoUrl?: string; large?: boolean }) {
  const initials = name.trim().split(/\s+/).slice(0, 2).map(word => word[0]).join('').toUpperCase() || 'CF'
  return <span className={large ? 'account-avatar account-avatar-large' : 'account-avatar'} aria-hidden="true">
    {photoUrl ? <img src={photoUrl} alt="" /> : initials}
  </span>
}

export function ProfilePhoto({ name, photoUrl, version, token, onChanged, onExpired }: {
  name: string
  photoUrl?: string
  version: string | null
  token: string
  onChanged: (version: string | null) => void
  onExpired: () => void
}) {
  const input = useRef<HTMLInputElement>(null)
  const [file, setFile] = useState<File>()
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')

  async function changePhoto(method: 'POST' | 'DELETE', body?: FormData) {
    setBusy(true)
    setNotice('')
    setError('')
    try {
      const { photoVersion } = await request<{ photoVersion: string | null }>('/me/profile/photo', method, body, token)
      onChanged(photoVersion)
      setFile(undefined)
      if (input.current) input.current.value = ''
      setNotice(method === 'POST' ? 'Photo saved.' : 'Photo removed.')
    } catch (issue) {
      if (issue instanceof ApiError && issue.status === 401) onExpired()
      else setError(describeError(issue))
    } finally {
      setBusy(false)
    }
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!file) return
    if (file.size > 2 * 1024 * 1024) {
      setError('Choose a photo up to 2 MB.')
      return
    }
    const body = new FormData()
    body.set('file', file)
    void changePhoto('POST', body)
  }

  return <section className="glass grid min-w-0 gap-3 p-4" aria-labelledby="profile-photo-title">
    <div className="flex min-w-0 items-center gap-4">
      <Avatar name={name} photoUrl={photoUrl} large />
      <div>
        <h2 id="profile-photo-title" className="font-semibold">Profile photo</h2>
        <p id="photo-hint" className="mt-1 text-sm text-slate-300">JPEG or PNG, up to 2 MB. Cropped to a square.</p>
      </div>
    </div>
    <form onSubmit={submit} className="grid min-w-0 gap-3">
      <label htmlFor="profile-photo" className="sr-only">Choose a profile photo</label>
      <input ref={input} id="profile-photo" type="file" accept=".jpg,.jpeg,.png,image/jpeg,image/png" aria-describedby="photo-hint"
        disabled={busy} className="w-full min-w-0 text-sm file:mr-3 file:border-0 file:bg-[var(--file-fill)] file:px-3 file:py-2 file:text-white"
        onChange={event => { setFile(event.target.files?.[0]); setError(''); setNotice('') }} />
      <div className="flex flex-wrap gap-2">
        <button className="btn btn-primary" disabled={!file || busy}>Save photo</button>
        {version && <button type="button" className="btn btn-secondary" disabled={busy} onClick={() => void changePhoto('DELETE')}>
          Remove photo
        </button>}
      </div>
    </form>
    {error && <p role="alert" className="text-sm text-rose-300">{error}</p>}
    {notice && <p role="status" className="text-sm text-emerald-300">{notice}</p>}
  </section>
}

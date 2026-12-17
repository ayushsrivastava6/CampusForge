import { useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { Avatar } from './profile-photo'
import { ThemeToggle } from './theme'
import { Bell, BriefcaseBusiness, Compass, FolderKanban, Terminal, Layers3, LogOut, Menu, ListFilter, UserRound, UsersRound, X } from 'lucide-react'

const navigation = [
  { id: 'discover', label: 'Discover', icon: Compass },
  { id: 'recommendations', label: 'Recommended', icon: ListFilter },
  { id: 'mine', label: 'My projects', icon: FolderKanban },
  { id: 'recruiting', label: 'Recruiting', icon: UsersRound },
  { id: 'workspaces', label: 'Workspaces', icon: Layers3 },
  { id: 'applications', label: 'Applications', icon: BriefcaseBusiness },
  { id: 'notifications', label: 'Notifications', icon: Bell },
  { id: 'profile', label: 'Profile', icon: UserRound },
] as const

export type SectionId = (typeof navigation)[number]['id']

function Brand({ onHome }: { onHome?: () => void }) {
  const wordmark = <>
    <span className="brand-mark"><Terminal size={22} aria-hidden="true" /></span>
    <span>CampusForge</span>
  </>

  return onHome
    ? <button type="button" className="brand brand-home" aria-label="CampusForge home" onClick={onHome}>{wordmark}</button>
    : <div className="brand">{wordmark}</div>
}

export function AccessLayout({ children }: { children: ReactNode }) {
  return <main className="access-layout">
    <section className="access-glass glass">
      <div className="access-header">
        <Brand />
        <ThemeToggle />
      </div>
      <div className="access-form">{children}</div>
    </section>
  </main>
}

export function AppLayout({ view, unread, name, photoUrl, onNavigate, onSignOut, children }: {
  view: SectionId
  unread: number
  name: string
  photoUrl?: string
  onNavigate: (view: SectionId) => void
  onSignOut: () => void
  children: ReactNode
}) {
  const [menu, setMenu] = useState(false)
  const toggle = useRef<HTMLButtonElement>(null)
  const content = useRef<HTMLElement>(null)
  useEffect(() => {
    window.scrollTo(0, 0)
  }, [view])

  return <div className="app-shell">
    <a className="skip-link" href="#main-content">Skip to content</a>
    <header className="app-header" onKeyDown={event => {
      if (menu && event.key === 'Escape') {
        event.preventDefault()
        setMenu(false)
        toggle.current?.focus()
      }
    }}>
      <div className="header-brand">
        <Brand onHome={() => {
          onNavigate('discover')
          content.current?.focus({ preventScroll: true })
          setMenu(false)
          window.scrollTo(0, 0)
        }} />
      </div>
      <div className="header-controls">
        <ThemeToggle />
        <button ref={toggle} type="button" className="menu-toggle icon-button" aria-label={menu ? 'Close navigation' : 'Open navigation'}
          aria-expanded={menu} aria-controls="app-navigation" onClick={() => setMenu(!menu)}>
          {menu ? <X size={19} aria-hidden="true" /> : <Menu size={19} aria-hidden="true" />}
        </button>
      </div>
      <div id="app-navigation" className={menu ? 'header-body is-open' : 'header-body'}>
        <nav className="app-nav" aria-label="CampusForge">
          {navigation.map(({ id, label, icon: Icon }) => <button type="button" key={id}
              aria-current={view === id ? 'page' : undefined}
              aria-label={id === 'notifications' && unread > 0 ? `Notifications, ${unread} unread` : undefined}
              onClick={() => {
              onNavigate(id)
              content.current?.focus({ preventScroll: true })
              setMenu(false)
            }}>
              <Icon size={17} strokeWidth={1.8} aria-hidden="true" />
              <span>{label}</span>
              {id === 'notifications' && unread > 0 && <span className="nav-count" aria-hidden="true">{unread > 99 ? '99+' : unread}</span>}
            </button>)}
        </nav>
        <div className="header-account">
          <Avatar name={name} photoUrl={photoUrl} />
          <div className="account-name">{name.trim() || 'Your account'}</div>
          <button type="button" className="icon-button" aria-label="Sign out" title="Sign out" onClick={onSignOut}>
            <LogOut size={17} aria-hidden="true" />
          </button>
        </div>
      </div>
    </header>
    <main ref={content} id="main-content" className="app-content" tabIndex={-1}>{children}</main>
  </div>
}

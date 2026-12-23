import { useEffect, useState } from 'react'
import { Link, NavLink, Outlet, useLocation } from 'react-router'
import { api } from '../api'
import type { SessionUser } from '../api/types'
import { REPORTS_CHANGED } from '../lib/reference'
import { useToast } from '../lib/toast'
import { Icon, type IconName } from './Icon'

interface NavItem {
  to: string
  label: string
  icon: IconName
}

const NAV: { group: string; items: NavItem[] }[] = [
  { group: '', items: [{ to: '/', label: 'Overview', icon: 'overview' }] },
  {
    group: 'Library',
    items: [
      { to: '/sources', label: 'Pictures', icon: 'sources' },
      { to: '/stickers', label: 'Stickers', icon: 'stickers' },
      { to: '/packs', label: 'Packs', icon: 'packs' },
      { to: '/upload', label: 'Upload packs', icon: 'upload' },
    ],
  },
  {
    group: 'Your jobs',
    items: [
      { to: '/reports', label: 'Reports', icon: 'reports' },
      { to: '/grade', label: 'Grade', icon: 'star' },
    ],
  },
  {
    group: 'Automation',
    items: [
      { to: '/collect', label: 'Collect', icon: 'refresh' },
      { to: '/trends', label: 'Trends', icon: 'trends' },
      { to: '/settings', label: 'Settings', icon: 'settings' },
    ],
  },
]

function useOpenReports(): number {
  const [n, setN] = useState(0)
  useEffect(() => {
    let alive = true
    const load = () =>
      api.reports.countOpen().then(
        (c) => alive && setN(c),
        () => undefined,
      )
    load()
    const timer = window.setInterval(load, 60_000)
    window.addEventListener(REPORTS_CHANGED, load)
    return () => {
      alive = false
      window.clearInterval(timer)
      window.removeEventListener(REPORTS_CHANGED, load)
    }
  }, [])
  return n
}

export function Brand({ small }: { small?: boolean }) {
  return (
    <span className="brand">
      <span className="brand-mark" aria-hidden="true">
        SD
      </span>
      {!small && (
        <span className="brand-text">
          StickerDock <span className="brand-sub">admin</span>
        </span>
      )}
    </span>
  )
}

export function DemoBanner() {
  if (api.mode !== 'demo') return null
  return (
    <div className="demo-banner" role="note">
      <strong>Demo data</strong> — no backend connected; edits live in memory and reset on reload.
      <span className="demo-hint"> Set VITE_SUPABASE_URL and VITE_SUPABASE_ANON_KEY to go live.</span>
    </div>
  )
}

export function Layout({ user }: { user: SessionUser }) {
  const openReports = useOpenReports()
  const toast = useToast()
  const { pathname } = useLocation()
  // On a phone the sections sit behind one Menu button; it closes again when a page is chosen.
  const [menuAt, setMenuAt] = useState<string | null>(null)
  const menu = menuAt === pathname
  const current = NAV.flatMap((g) => g.items).find((i) => i.to === `/${pathname.split('/')[1] ?? ''}`)

  useEffect(() => {
    document.title = current ? `${current.label} · StickerDock admin` : 'StickerDock admin'
  }, [current])

  useEffect(() => {
    if (!menu) return
    const close = (e: KeyboardEvent) => e.key === 'Escape' && setMenuAt(null)
    window.addEventListener('keydown', close)
    return () => window.removeEventListener('keydown', close)
  }, [menu])

  const signOut = () => api.auth.signOut().catch((e: unknown) => toast(e instanceof Error ? e.message : String(e), 'error'))
  return (
    <div className="app">
      <a className="skip-link" href="#main" onClick={(e) => { e.preventDefault(); document.getElementById('main')?.focus() }}>
        Skip to content
      </a>
      <div className="shell">
        <aside className="side">
          <Link to="/" className="side-brand" aria-label="Overview">
            <Brand />
          </Link>
          <button type="button" className="nav-toggle" aria-expanded={menu} aria-controls="main-nav" onClick={() => setMenuAt(menu ? null : pathname)}>
            <Icon name={menu ? 'x' : (current?.icon ?? 'overview')} />
            <span>{menu ? 'Close menu' : (current?.label ?? 'Menu')}</span>
            {!menu && openReports > 0 && <span className="nav-count" aria-label={`${openReports} open reports`}>{openReports}</span>}
            {!menu && <Icon name="down" />}
          </button>
          <nav className={`nav ${menu ? 'is-open' : ''}`} id="main-nav" aria-label="Main">
            {NAV.map(({ group, items }) => (
              <div key={group} className="nav-group" role={group ? 'group' : undefined} aria-label={group || undefined}>
                {group && <span className="nav-heading" aria-hidden="true">{group}</span>}
                {items.map((item) => (
                  <NavLink key={item.to} to={item.to} end={item.to === '/'} onClick={() => setMenuAt(null)} className={({ isActive }) => (isActive ? 'is-active' : '')}>
                    <Icon name={item.icon} />
                    <span className="nav-label">{item.label}</span>
                    {item.to === '/reports' && openReports > 0 && (
                      <span className="nav-count" aria-label={`${openReports} open`}>
                        {openReports}
                      </span>
                    )}
                  </NavLink>
                ))}
              </div>
            ))}
          </nav>
          <div className="side-foot">
            <span className="side-user" title={user.email ?? user.id}>
              {user.email ?? user.id}
            </span>
            <button className="btn-icon btn-icon-dark" onClick={signOut} title="Sign out of this device" aria-label="Sign out">
              <Icon name="logout" />
            </button>
          </div>
        </aside>
        <main className="main" id="main" tabIndex={-1}>
          <DemoBanner />
          <Outlet />
        </main>
      </div>
    </div>
  )
}

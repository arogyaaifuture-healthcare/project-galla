import { pollEvery } from '../lib/poll'
import { useEffect, useRef, useState, type KeyboardEvent as ReactKeyboardEvent, type ReactNode } from 'react'
import { api } from '../lib/api'
import { SAVED_EVENT, LIVE_EVENT } from '../lib/offline/snapshot'
import './shell.css'

/** A page link, or (with children) a group that opens a small menu of page links. A group's glyph is named by `glyph`, since its id is not a page. */
export type NavItem = { id: string; label: string; icon: string; badge?: number; glyph?: string; children?: NavItem[] }
type Props = {
  main: NavItem[]; topNav: NavItem[]; page: string; onPage: (id: string) => void
  userName: string; role: string; restaurant: string; trial?: { days: number; onPlan: () => void } | null
  ready: number; onLogout: () => void; children: ReactNode; soundControl?: ReactNode
}

const fmtTime = (d: Date) => d.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', hour12: true })
const fmtDate = (d: Date) => d.toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })
const svg = (children: ReactNode, size = 21) => <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">{children}</svg>

function MainNavGlyph({ id }: { id: string }) {
  const props = { width: 24, height: 24, viewBox: '0 0 24 24', fill: 'currentColor', 'aria-hidden': true as const, focusable: 'false' as const }
  if (id === 'pos') return <svg {...props}><path d="M12 2.5 1.8 10.7h2.7V21h15V10.7h2.7z" /><path d="M9 14h6v7H9z" fill="#1d1a19" /></svg>
  if (id === 'kitchen') return <svg {...props}><path d="M7.3 13.2a5 5 0 1 1 1.1-9.9 6.2 6.2 0 0 1 8.9 0 5 5 0 1 1 1.4 9.9v7.3H7.3z" /><path d="M8 16h11" fill="none" stroke="#1d1a19" strokeWidth="1.6" /><path d="M10 20v2m6-2v2" fill="none" stroke="currentColor" strokeWidth="1.6" /></svg>
  if (id === 'menu') return <svg {...props}><path d="M4.2 2h2v7h1.1V2h2v7a3.2 3.2 0 0 1-2.1 3v10H5.2V12a3.2 3.2 0 0 1-2-3V2zm13 0c-2.1 0-3.7 2.8-3.7 6.5v2h2V22h3V2h-1.3z" /></svg>
  if (id === 'orders') return <svg {...props}><path d="M5 2h10l5 5v15l-2-1.4L16 22l-2-1.4L12 22l-2-1.4L8 22l-3-1.8z" /><path d="M14 3v5h5M9 12h7M9 16h7" fill="none" stroke="#1d1a19" strokeWidth="1.5" /></svg>
  if (id === 'online') return <svg {...props}><circle cx="6" cy="17.5" r="3" /><circle cx="18.5" cy="17.5" r="3" /><path d="M9 17h6.5l-2.2-9H10v2h2.2l.5 2H8z" fill="#1d1a19" /><path d="M15 6h3l1.5 5" fill="none" stroke="currentColor" strokeWidth="1.8" /></svg>
  if (id === 'pricing') return <svg {...props}><path d="M2.5 12.2 12.2 2.5H21v8.8l-9.7 9.7z" /><circle cx="16.5" cy="7.5" r="1.6" fill="#1d1a19" /></svg>
  if (id === 'reports') return <svg {...props}><rect x="3" y="12" width="5" height="9" rx="1" /><rect x="9.5" y="5" width="5" height="16" rx="1" /><rect x="16" y="8" width="5" height="13" rx="1" /></svg>
  if (id === 'dayclose') return <svg {...props}><rect x="3" y="4" width="18" height="18" rx="2.5" /><path d="M3 9h18M8 2v5m8-5v5" fill="none" stroke="#1d1a19" strokeWidth="1.7" /><path d="M7 12h2v2H7zm4 0h2v2h-2zm4 0h2v2h-2zM7 16h2v2H7zm4 0h2v2h-2z" fill="#1d1a19" /></svg>
  if (id === 'settings') return <svg {...props}><path d="m19.4 13 .1-2 2-1.5-2-3.4-2.4 1a7.5 7.5 0 0 0-1.8-1L15 3h-4l-.4 3.1a7.5 7.5 0 0 0-1.8 1l-2.4-1-2 3.4 2 1.5a7.8 7.8 0 0 0 0 2l-2 1.5 2 3.4 2.4-1a7.5 7.5 0 0 0 1.8 1L11 21h4l.4-3.1a7.5 7.5 0 0 0 1.8-1l2.4 1 2-3.4z" /><circle cx="13" cy="12" r="3" fill="#1d1a19" /></svg>
  if (id === 'help') return <svg {...props}><circle cx="12" cy="12" r="10" /><path d="M9.8 9.4a2.3 2.3 0 1 1 3.8 1.7c-1.1.9-1.6 1.1-1.6 2.7M12 17.4h.01" fill="none" stroke="#1d1a19" strokeWidth="2" /></svg>
  return <svg {...props}><circle cx="12" cy="12" r="10" /></svg>
}

function NavGlyph({ id, area }: { id: string; area: 'main' | 'primary' | 'secondary' }) {
  if (area === 'main') return <MainNavGlyph id={id} />
  if (id === 'pos') return svg(<><path d="M3 9h18M5 9v9m14-9v9M4 13h16M6 4h12l2 5H4z" /></>)
  if (id === 'kitchen') return svg(<><path d="M7.5 10a3.5 3.5 0 1 1 2.4-6.1 4.3 4.3 0 0 1 4.2 0A3.5 3.5 0 1 1 16.5 10v9h-9z" /><path d="M7.5 15h9M10 19v2m4-2v2" /></>)
  if (id === 'menu') return area === 'secondary'
    ? svg(<><path d="M4 19h16M5 19v-2a7 7 0 0 1 14 0v2M12 5V3M9 5a3 3 0 0 1 6 0" /></>)
    : svg(<><path d="M6 3v7M4 3v4a2 2 0 0 0 4 0V3m-2 7v11M16 3c-2 0-3 2-3 4s1 4 3 4V3m0 8v10" /></>)
  if (id === 'orders') return svg(<><path d="M6 3h9l4 4v14H6z" /><path d="M14 3v5h5M9 12h7M9 16h7" /></>)
  if (id === 'online') return svg(<><circle cx="6" cy="17" r="3" /><circle cx="18" cy="17" r="3" /><path d="M9 17h5l-2-8H8M15 6h3l1.5 5" /></>)
  if (id === 'pricing') return svg(<><path d="M3 12.5 12.5 3H21v8.5L11.5 21z" /><circle cx="16.5" cy="7.5" r="1.4" fill="currentColor" /></>)
  if (id === 'reports') return svg(<><path d="M4 20V10h4v10M10 20V4h4v16M16 20v-7h4v7" /></>)
  if (id === 'dayclose') return svg(<><rect x="3" y="5" width="18" height="16" rx="2" /><path d="M7 3v4m10-4v4M3 10h18M8 14h3m2 0h3m-8 3h3" /></>)
  if (id === 'settings' || id === 'setup') return svg(<><circle cx="12" cy="12" r="3" /><path d="m19.4 15 .1.1 1.4 1.1-1.4 2.4-1.8-.6a8 8 0 0 1-1.6.9l-.3 1.9h-2.8l-.3-1.9a8 8 0 0 1-1.6-.9l-1.8.6-1.4-2.4 1.4-1.1a7 7 0 0 1 0-1.9l-1.4-1.1 1.4-2.4 1.8.6a8 8 0 0 1 1.6-.9l.3-1.9h2.8l.3 1.9a8 8 0 0 1 1.6.9l1.8-.6 1.4 2.4-1.4 1.1a7 7 0 0 1-.1 1.8z" transform="translate(-1 -1) scale(1.08)" /></>)
  if (id === 'tools') return svg(<><path d="M4 6h16M4 12h16M4 18h16" /><circle cx="9" cy="6" r="2" fill="currentColor" /><circle cx="15" cy="12" r="2" fill="currentColor" /><circle cx="8" cy="18" r="2" fill="currentColor" /></>)
  if (id === 'staff') return svg(<><circle cx="9" cy="8" r="3" /><path d="M3.5 20v-1a5.5 5.5 0 0 1 11 0v1zM16 5.5a3 3 0 0 1 0 5.8m2 3a4.5 4.5 0 0 1 2.5 4.1V20h-3" /></>)
  if (id === 'subscription') return svg(<path d="m3 8 5 4 4-7 4 7 5-4-2 12H5z" />)
  if (id === 'help') return svg(<><circle cx="12" cy="12" r="9" /><path d="M9.8 9a2.3 2.3 0 1 1 3.8 1.7c-1.2 1-1.6 1.2-1.6 2.8M12 17h.01" /></>)
  if (id === 'activity') return svg(<><path d="M5 4h14v16H5zM8 8h8M8 12h8M8 16h5" /><path d="M3 7v14h14" /></>)
  if (id === 'guests') return svg(<><circle cx="9" cy="8" r="3" /><path d="M3.5 20v-1a5.5 5.5 0 0 1 11 0v1M16 6a3 3 0 0 1 0 6M18 20v-1a5 5 0 0 0-2-4" /></>)
  if (id === 'delivery' || id === 'rider') return svg(<><circle cx="6" cy="17" r="3" /><circle cx="18" cy="17" r="3" /><path d="M9 17h5l-2-8H8M15 6h3l1.5 5" /></>)
  if (id === 'tokens') return svg(<><rect x="3" y="6" width="18" height="12" rx="2" /><path d="M8 10v4m4-4v4m4-4v4" /></>)
  if (id === 'coupons') return svg(<><path d="M3 9a2 2 0 0 0 0 6v3h18v-3a2 2 0 0 1 0-6V6H3z" /><path d="M10 6v12" strokeDasharray="2 2" /></>)
  if (id === 'menutimes') return svg(<><circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" /></>)
  if (id === 'shifts') return svg(<><rect x="3" y="7" width="18" height="12" rx="2" /><circle cx="12" cy="13" r="2.5" /><path d="M6 10v.01M18 16v.01" /></>)
  if (id === 'stock') return svg(<><path d="M3 8l9-5 9 5v8l-9 5-9-5z" /><path d="M3 8l9 5 9-5M12 13v8" /></>)
  if (id === 'askgalla') return svg(<><path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM19 16l.7 2 2 .7-2 .7-.7 2-.7-2-2-.7 2-.7z" /></>)
  if (id === 'owneralerts' || id === 'insights') return svg(<><path d="M6 17V11a6 6 0 0 1 12 0v6l1.5 2h-15zM10 21h4" /></>)
  if (id === 'accounting') return svg(<><rect x="5" y="3" width="14" height="18" rx="2" /><path d="M8 7h8M8 12h.01M12 12h.01M16 12h.01M8 16h.01M12 16h.01M16 16h.01" /></>)
  if (id === 'centralmenu') return svg(<><rect x="4" y="3" width="16" height="18" rx="2" /><path d="M8 7h8M8 11h8M8 15h4" /></>)
  return svg(<circle cx="12" cy="12" r="9" />)
}

function BrandMark() {
  return <svg className="sh-brand-mark" width="64" height="64" viewBox="0 0 64 64" aria-hidden="true">
    <rect x="4" y="4" width="56" height="56" rx="16" fill="#ed6b14" />
    <path d="M14 29a7 7 0 0 1 1.8-13.8A10 10 0 0 1 23 8a10 10 0 0 1 9 5.7A10 10 0 0 1 41 8a10 10 0 0 1 7.2 7.2A7 7 0 0 1 50 29v4H14z" fill="#fff" />
    <path d="M11 31h42l-4 7H15z" fill="#fff" />
    <path d="M15 37h34v18H15z" fill="#ff9a45" />
    <path d="M21 41h6v14h-6zm16 0h6v14h-6z" fill="#fff" />
  </svg>
}

function RestaurantIcon() {
  return <svg width="32" height="32" viewBox="0 0 32 32" aria-hidden="true" focusable="false">
    <path d="M6 13h20v15H6z" fill="#fff" stroke="#755446" strokeWidth="1.2" />
    <path d="m5 13 2-8h18l2 8z" fill="#df382b" />
    <path d="M9 5h5l-1 8H7zM18 5h5l2 8h-6z" fill="#fff" />
    <path d="M5 12h22v3a3 3 0 0 1-5 2 3 3 0 0 1-5 0 3 3 0 0 1-5 0 3 3 0 0 1-7-2z" fill="#df382b" />
    <path d="M10 19h5v9h-5z" fill="#f2bc68" />
    <path d="M18 19h5v5h-5z" fill="#78bfcd" />
  </svg>
}

function ClockIcon() {
  return svg(<><circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" /></>, 24)
}

function BellIcon() {
  return svg(<><path d="M18 9a6 6 0 0 0-12 0c0 7-3 8-3 8h18s-3-1-3-8M10 21h4" /></>, 22)
}

function ChevronDownIcon() {
  return svg(<path d="m7 10 5 5 5-5" />, 16)
}

/** Whole-app frame: dark sidebar for daily work, top bar, pill row for the owner's tools, status strip. */
export default function Shell({ main, topNav, page, onPage, userName, role, restaurant, trial, ready, onLogout, children, soundControl }: Props) {
  const [now, setNow] = useState(() => new Date())
  const [online, setOnline] = useState(() => navigator.onLine)
  const [bell, setBell] = useState(false)
  const [savedAt, setSavedAt] = useState<number | null>(null)
  const [profileOpen, setProfileOpen] = useState(false)
  const profileRef = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const t = setInterval(() => setNow(new Date()), 30000)
    const up = () => setOnline(true), down = () => setOnline(false)
    window.addEventListener('online', up); window.addEventListener('offline', down)
    return () => { clearInterval(t); window.removeEventListener('online', up); window.removeEventListener('offline', down) }
  }, [])
  // Shown while what is on screen came from the copy saved on this terminal instead of the server.
  useEffect(() => {
    const saved = (e: Event) => setSavedAt((e as CustomEvent<{ savedAt: number }>).detail.savedAt), live = () => setSavedAt(null)
    window.addEventListener(SAVED_EVENT, saved); window.addEventListener(LIVE_EVENT, live)
    return () => { window.removeEventListener(SAVED_EVENT, saved); window.removeEventListener(LIVE_EVENT, live) }
  }, [])
  useEffect(() => {
    if (!profileOpen) return
    const closeOnOutside = (event: PointerEvent) => {
      if (event.target instanceof Node && !profileRef.current?.contains(event.target)) setProfileOpen(false)
    }
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setProfileOpen(false)
        profileRef.current?.querySelector<HTMLButtonElement>('.sh-avatar')?.focus()
      }
    }
    document.addEventListener('pointerdown', closeOnOutside)
    document.addEventListener('keydown', closeOnEscape)
    return () => {
      document.removeEventListener('pointerdown', closeOnOutside)
      document.removeEventListener('keydown', closeOnEscape)
    }
  }, [profileOpen])
  const initial = (userName.trim()[0] ?? '?').toUpperCase()
  return (
    <div className="shell">
      <aside className="sh-side">
        <div className="sh-logo"><BrandMark /><strong>Galla</strong><small>Restaurant POS</small></div>
        <nav aria-label="Main" className="sh-nav">
          {main.map((n) => <button key={n.id} className={page === n.id ? 'on' : ''} aria-current={page === n.id ? 'page' : undefined} onClick={() => onPage(n.id)}><span aria-hidden="true" className="ic"><NavGlyph id={n.id} area="main" /></span>{n.label}{!!n.badge && <span className="sh-badge" aria-label={`${n.badge} waiting`}>{n.badge}</span>}</button>)}
        </nav>
        <div className="sh-chef" aria-hidden="true"><img src="/chef-mascot.jpg" alt="" /></div>
      </aside>
      <div className="sh-main">
        <header className="sh-top">
          {trial ? <div className="sh-trial" role="status"><span className="sh-trial-icon"><ClockIcon /></span><span>Free trial: {trial.days} {trial.days === 1 ? 'day' : 'days'} left</span><button className="link" onClick={trial.onPlan}>Choose a plan</button></div> : <div className="sh-trial plain"><span>Welcome back, {userName}</span></div>}
          <span className="sh-rest"><RestaurantIcon /><span>{restaurant || 'Your restaurant'}</span><ChevronDownIcon /></span>
          {soundControl}
          <div className="sh-bell-wrap"><button className="sh-round" aria-expanded={bell} aria-label={ready ? `${ready} ready for pickup` : 'Notifications'} onClick={() => setBell((b) => !b)}><BellIcon />{ready > 0 && <span className="sh-badge top">{ready}</span>}</button>
            {bell && <div className="sh-pop" role="status">{ready ? <>{ready} item{ready === 1 ? ' is' : 's are'} ready for pickup. <button className="link" onClick={() => { setBell(false); onPage('kitchen') }}>Open kitchen</button></> : 'Nothing is waiting for pickup.'}</div>}</div>
          <div className="sh-profile-wrap" ref={profileRef}>
            <button className="sh-avatar" aria-label="Profile and account information" aria-haspopup="dialog" aria-expanded={profileOpen} aria-controls="sh-profile-popover" title={userName} onClick={() => setProfileOpen((open) => !open)}>{initial}</button>
            {profileOpen && <div className="sh-profile-pop" id="sh-profile-popover" role="dialog" aria-label="Profile information">
              <div className="sh-profile-head"><span className="sh-profile-initial" aria-hidden="true">{initial}</span><div><strong>{userName}</strong><span>{role}</span></div></div>
              <div className="sh-profile-restaurant"><span>Restaurant</span><strong>{restaurant || 'Your restaurant'}</strong></div>
              <div className="sh-profile-actions">
                <button onClick={() => { setProfileOpen(false); onPage('settings') }}>Account settings</button>
                <button onClick={() => { setProfileOpen(false); onPage('password') }}>Change password</button>
                <button className="signout" onClick={onLogout}>Sign out</button>
              </div>
            </div>}
          </div>
        </header>
        {topNav.length > 0 && <nav aria-label="Primary" className="sh-pills sh-primary">{topNav.map((n) => n.children ? <NavGroup key={n.id} item={n} page={page} onPage={onPage} /> : <button key={n.id} className={page === n.id ? 'on' : ''} aria-current={page === n.id ? 'page' : undefined} onClick={() => onPage(n.id)}><span aria-hidden="true"><NavGlyph id={n.glyph ?? n.id} area="primary" /></span>{n.label}{!!n.badge && <span className="sh-badge">{n.badge}</span>}</button>)}</nav>}
        <div className="sh-content">{savedAt !== null && <div className="sh-offline" role="status"><strong>No internet.</strong> Showing the menu and tables saved at {new Date(savedAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}. New orders and bills need the internet for now.</div>}{children}</div>
        <footer className="sh-foot"><span className={online ? 'on' : 'off'}><i aria-hidden="true" />{online ? 'Online' : 'Offline'}</span><span><ClockIcon />{fmtTime(now)}</span><span>{svg(<><rect x="3" y="5" width="18" height="16" rx="2" /><path d="M7 3v4m10-4v4M3 10h18" /></>, 16)}{fmtDate(now)}</span><em>Taste the Happiness… ♡</em></footer>
      </div>
    </div>)
}

/**
 * A top-bar button that opens a small menu of pages. It is "on" when the current page is inside it and carries the total of its pages' badges, so a waiting
 * count is not hidden. The menu is placed with fixed coordinates so the scrolling top bar on a phone cannot clip it.
 */
function NavGroup({ item, page, onPage }: { item: NavItem; page: string; onPage: (id: string) => void }) {
  const [open, setOpen] = useState(false)
  const [pos, setPos] = useState({ top: 0, left: 0 })
  const wrap = useRef<HTMLDivElement>(null)
  const kids = item.children ?? []
  const inside = kids.some((k) => k.id === page)
  const badge = kids.reduce((n, k) => n + (k.badge ?? 0), 0)
  const place = () => {
    const r = wrap.current?.getBoundingClientRect(); if (!r) return
    setPos({ top: r.bottom + 6, left: Math.max(8, Math.min(r.left, window.innerWidth - 232)) })
  }
  const show = () => { place(); setOpen(true) }
  useEffect(() => {
    if (!open) return
    const outside = (e: PointerEvent) => { if (e.target instanceof Node && !wrap.current?.contains(e.target)) setOpen(false) }
    const key = (e: KeyboardEvent) => { if (e.key === 'Escape') { setOpen(false); wrap.current?.querySelector<HTMLButtonElement>('.sh-group-btn')?.focus() } }
    // The menu is fixed, so when the bar scrolls sideways (on a phone) it follows its button instead of being left behind.
    const close = () => setOpen(false)
    document.addEventListener('pointerdown', outside); document.addEventListener('keydown', key)
    window.addEventListener('resize', close); window.addEventListener('scroll', place, true)
    return () => { document.removeEventListener('pointerdown', outside); document.removeEventListener('keydown', key); window.removeEventListener('resize', close); window.removeEventListener('scroll', place, true) }
  }, [open])
  useEffect(() => { if (open) wrap.current?.querySelector<HTMLButtonElement>('[role="menuitem"]')?.focus({ preventScroll: true }) }, [open])
  const move = (e: ReactKeyboardEvent) => {
    if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return
    e.preventDefault()
    const items = [...(wrap.current?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]') ?? [])]; const at = items.indexOf(document.activeElement as HTMLButtonElement)
    items[(at + (e.key === 'ArrowDown' ? 1 : -1) + items.length) % items.length]?.focus({ preventScroll: true })
  }
  return (
    <div className="sh-group" ref={wrap}>
      <button className={'sh-group-btn' + (inside ? ' on' : '')} aria-haspopup="menu" aria-expanded={open} onClick={() => (open ? setOpen(false) : show())}
        onKeyDown={(e) => { if (e.key === 'ArrowDown' && !open) { e.preventDefault(); show() } }}>
        <span aria-hidden="true"><NavGlyph id={item.glyph ?? item.id} area="primary" /></span>{item.label}{badge > 0 && <span className="sh-badge">{badge}</span>}<ChevronDownIcon />
      </button>
      {open && <div className="sh-menu" role="menu" aria-label={item.label} style={{ top: pos.top, left: pos.left }} onKeyDown={move}>
        {kids.map((k) => <button key={k.id} role="menuitem" className={page === k.id ? 'on' : ''} aria-current={page === k.id ? 'page' : undefined} onClick={() => { setOpen(false); onPage(k.id) }}>
          <span aria-hidden="true"><NavGlyph id={k.glyph ?? k.id} area="primary" /></span>{k.label}{!!k.badge && <span className="sh-badge">{k.badge}</span>}</button>)}
      </div>}
    </div>)
}

/** How many kitchen lines are READY, for the bell. Quietly 0 if the board can't be read. */
export function useReadyCount(enabled: boolean): number {
  const [n, setN] = useState(0)
  useEffect(() => {
    if (!enabled) return
    let alive = true
    const tick = async () => {
      try {
        const o = (await api<{ id: string }[]>('/outlets'))[0]; if (!o) return
        const b = await api<{ stations: { cards: { items: { status: string }[] }[] }[] }>('/kitchen/board?outletId=' + o.id)
        const c = b.stations.reduce((s, st) => s + st.cards.reduce((x, k) => x + k.items.filter((i) => i.status === 'READY').length, 0), 0)
        if (alive) setN(c)
      } catch { /* keep the last count */ }
    }
    void tick(); const stop = pollEvery(() => void tick(), 15000)
    return () => { alive = false; stop() }
  }, [enabled])
  return enabled ? n : 0
}

/** How many online orders (Zomato, Swiggy and others) wait for someone to accept them, for the sidebar. Quietly 0 when the inbox can't be read. */
export function useWaitingOnlineCount(enabled: boolean): number {
  const [n, setN] = useState(0)
  useEffect(() => {
    if (!enabled) return
    let alive = true
    const tick = async () => {
      try {
        const list = await api<{ status: string }[]>('/integrations/orders')
        let own = 0
        try {      // orders waiting from the restaurant's own link; never lets a failure hide the platform count
          const outlets = await api<{ id: string }[]>('/outlets')
          if (Array.isArray(outlets) && outlets[0]) { const mine = await api<unknown[]>(`/own-orders?outletId=${outlets[0].id}`); own = Array.isArray(mine) ? mine.length : 0 }
        } catch { /* ignore */ }
        if (alive) setN(list.filter((o) => o.status === 'RECEIVED' || o.status === 'NEEDS_MAPPING' || o.status === 'MAPPED').length + own)
      } catch { /* keep the last count */ }
    }
    void tick(); const stop = pollEvery(() => void tick(), 20000)
    return () => { alive = false; stop() }
  }, [enabled])
  return enabled ? n : 0
}

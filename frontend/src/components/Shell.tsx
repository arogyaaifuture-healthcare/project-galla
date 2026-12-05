import { useEffect, useState, type ReactNode } from 'react'
import { api } from '../lib/api'
import { LogoMark } from './brand/Logo'
import './shell.css'

export type NavItem = { id: string; label: string; icon: string; badge?: number }
type Props = {
  main: NavItem[]; pills: NavItem[]; page: string; onPage: (id: string) => void
  userName: string; role: string; restaurant: string; trial?: { days: number; onPlan: () => void } | null
  ready: number; onLogout: () => void; children: ReactNode
}

const fmtTime = (d: Date) => d.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', hour12: true })
const fmtDate = (d: Date) => d.toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })

/** Whole-app frame: dark sidebar for daily work, top bar, pill row for the owner's tools, status strip. */
export default function Shell({ main, pills, page, onPage, userName, role, restaurant, trial, ready, onLogout, children }: Props) {
  const [now, setNow] = useState(() => new Date())
  const [online, setOnline] = useState(() => navigator.onLine)
  const [bell, setBell] = useState(false)
  useEffect(() => {
    const t = setInterval(() => setNow(new Date()), 30000)
    const up = () => setOnline(true), down = () => setOnline(false)
    window.addEventListener('online', up); window.addEventListener('offline', down)
    return () => { clearInterval(t); window.removeEventListener('online', up); window.removeEventListener('offline', down) }
  }, [])
  const initial = (userName.trim()[0] ?? '?').toUpperCase()
  return (
    <div className="shell">
      <aside className="sh-side">
        <div className="sh-logo"><LogoMark size={52} /><strong>Galla</strong><small>Restaurant POS</small></div>
        <nav aria-label="Main" className="sh-nav">
          {main.map((n) => <button key={n.id} className={page === n.id ? 'on' : ''} aria-current={page === n.id ? 'page' : undefined} onClick={() => onPage(n.id)}><span aria-hidden="true" className="ic">{n.icon}</span>{n.label}{!!n.badge && <span className="sh-badge" aria-label={`${n.badge} waiting`}>{n.badge}</span>}</button>)}
        </nav>
        <div className="sh-chef" aria-hidden="true"><span>👨‍🍳</span><p>Good Food<br /><em>Good Mood! 😊</em></p></div>
      </aside>
      <div className="sh-main">
        <header className="sh-top">
          {trial ? <div className="sh-trial" role="status"><span aria-hidden="true">⏱</span>Free trial: {trial.days} day{trial.days === 1 ? '' : 's'} left<button className="link" onClick={trial.onPlan}>Choose a plan</button></div> : <div className="sh-trial plain"><span aria-hidden="true">👋</span>Welcome back, {userName}</div>}
          <span className="sh-rest"><span aria-hidden="true">🏪</span>{restaurant || 'Your restaurant'}</span>
          <div className="sh-bell-wrap"><button className="sh-round" aria-expanded={bell} aria-label={ready ? `${ready} ready for pickup` : 'Notifications'} onClick={() => setBell((b) => !b)}>🔔{ready > 0 && <span className="sh-badge top">{ready}</span>}</button>
            {bell && <div className="sh-pop" role="status">{ready ? <>{ready} item{ready === 1 ? ' is' : 's are'} ready for pickup. <button className="link" onClick={() => { setBell(false); onPage('kitchen') }}>Open kitchen</button></> : 'Nothing is waiting for pickup.'}</div>}</div>
          <span className="sh-avatar" title={`${userName} · ${role.toLowerCase()}`} aria-hidden="true">{initial}</span>
          <button className="sh-out" onClick={onLogout}>Sign out</button>
        </header>
        {pills.length > 0 && <nav aria-label="Sections" className="sh-pills">{pills.map((n) => <button key={n.id} className={page === n.id ? 'on' : ''} aria-current={page === n.id ? 'page' : undefined} onClick={() => onPage(n.id)}><span aria-hidden="true">{n.icon}</span>{n.label}</button>)}</nav>}
        <div className="sh-content">{children}</div>
        <footer className="sh-foot"><span className={online ? 'on' : 'off'}><i aria-hidden="true" />{online ? 'Online' : 'Offline'}</span><span>🕒 {fmtTime(now)}</span><span>📅 {fmtDate(now)}</span><em>Taste the Happiness… ♡</em></footer>
      </div>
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
    void tick(); const t = setInterval(tick, 15000)
    return () => { alive = false; clearInterval(t) }
  }, [enabled])
  return enabled ? n : 0
}

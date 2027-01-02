import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { sendToPrinter } from '../lib/printing'
import ExpoView from './kitchen/ExpoView'
import { arrange, BACK, expoOrders, isDone, levelIcon, levelText, NEXT, recallTargets, statusText, toMake, where, type Board, type Card, type ExpoOrder, type Item, type Status } from './kitchen/model'
import { chime, enableSound, soundRunning } from './kitchen/sound'
import './kitchen.css'

const REFRESH_MS = 5000
const LIVE_QUIET_MS = 45000   // live answers arrive at least every ~20 s, so this means the live connection is down
type LiveBoard = { hash: string; changed: boolean; board?: Board | null }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Could not load the kitchen board.')
const TYPES = [['ALL', 'All orders'], ['DINE_IN', 'Dine-in'], ['TAKEAWAY', 'Takeaway'], ['DELIVERY', 'Delivery']] as const
const matches = (c: Card, q: string) => { const t = q.trim().toLowerCase(); return !t || `${c.orderNo} ${c.kotNo} ${where(c)} ${c.items.map((i) => i.name).join(' ')}`.toLowerCase().includes(t) }
/** The one big button on a ticket moves every line forward one step (this is the server's bump). Its label says what that step is. */
const stepLabel = (c: Card) => {
  const st = c.items.filter((i) => i.status !== 'SERVED').map((i) => i.status)
  if (st.includes('NEW')) return 'Accept'
  if (st.includes('PREPARING')) return 'Mark Ready'
  return c.orderType === 'DELIVERY' ? 'Out for Delivery' : c.orderType === 'TAKEAWAY' ? 'Picked Up' : 'Mark Served'
}
const TYPE_ICON: Record<string, string> = { DINE_IN: '🍽', TAKEAWAY: '🛍', DELIVERY: '🛵' }
const pref = (k: string, d: string) => { try { return localStorage.getItem(k) ?? d } catch { return d } }
const setPref = (k: string, v: string) => { try { localStorage.setItem(k, v) } catch { /* private mode */ } }

/** Plan S8 / S24: what the kitchen has to cook, by station. Item statuses, bump, recall, expo, filters, keys and sounds; refreshes itself every few seconds. */
export default function KitchenPage({ canAct = false }: { canAct?: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [board, setBoard] = useState<Board | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [updated, setUpdated] = useState<Date | null>(null)
  const [printNote, setPrintNote] = useState<string | null>(null)
  const liveAt = useRef(0)
  const alive = useRef(true)
  const [view, setView] = useState<'tickets' | 'expo'>('tickets')
  const [picked, setPicked] = useState<string[]>(() => { try { return JSON.parse(pref('galla_kds_stations', '[]')) as string[] } catch { return [] } })
  const [type, setType] = useState<string>(() => pref('galla_kds_type', 'ALL'))
  const [soundOn, setSoundOn] = useState(() => pref('galla_kds_sound', '1') === '1')
  const [audioOk, setAudioOk] = useState(false)
  const [selected, setSelected] = useState<string | null>(null)
  const [q, setQ] = useState('')
  const [feed, setFeed] = useState<string | null>(null)
  const [open, setOpen] = useState<Set<string>>(() => new Set())
  const toggleOpen = (id: string) => setOpen((o) => { const n = new Set(o); if (n.has(id)) n.delete(id); else n.add(id); return n })
  async function move(call: () => Promise<unknown>) {
    setActionError(null)
    try { await call(); if (outlet) await load(outlet) } catch (e) { if (alive.current) setActionError(msg(e)); if (outlet) await load(outlet) }
  }
  const recallCard = (c: Card) => move(async () => { for (const i of recallTargets(c)) await api(`/order-items/${i.id}/kitchen-status`, { method: 'POST', body: JSON.stringify({ to: BACK[i.status] }) }) })
  const serveAll = (o: ExpoOrder) => move(async () => { for (const t of o.tickets) for (const i of t.items) if (i.status === 'READY') await api(`/order-items/${i.id}/kitchen-status`, { method: 'POST', body: JSON.stringify({ to: 'SERVED' }) }) })
  const setItem = (i: Item, to: Status) => move(() => api(`/order-items/${i.id}/kitchen-status`, { method: 'POST', body: JSON.stringify({ to }) }))
  const bump = (c: Card) => move(() => api(`/kots/${c.kotId}/bump`, { method: 'POST', body: '{}' }))
  async function printKot(id: string) { setPrintNote(null); try { setPrintNote(await sendToPrinter('kots', id, { duplicate: true })) } catch (e) { setError(msg(e)) } }

  const load = useCallback(async (o: string) => {
    try { const b = await api<Board>('/kitchen/board?outletId=' + o); if (!alive.current) return; setBoard(b); setUpdated(new Date()); setError(null) }
    catch (e) { if (alive.current) setError(msg(e)) }
  }, [])
  useEffect(() => { alive.current = true; return () => { alive.current = false } }, [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) setOutlet(l[0].id); else setError('No outlet is set up yet.') }).catch((e) => setError(msg(e))) }, [])
  useEffect(() => {
    if (!outlet) return
    void load(outlet)
    // The slow refresh is the safety net; while the live connection is working it stays quiet.
    const t = setInterval(() => { if (document.visibilityState !== 'hidden' && Date.now() - liveAt.current > LIVE_QUIET_MS) void load(outlet) }, REFRESH_MS)
    return () => clearInterval(t)
  }, [outlet, load])
  /** Live updates: the server answers as soon as the board changes (or after ~20 s with "no change"), then we ask again. */
  useEffect(() => {
    if (!outlet) return
    let stop = false; let since = ''; let fails = 0
    const pause = (ms: number) => new Promise((r) => setTimeout(r, ms))
    void (async () => {
      while (!stop) {
        if (document.visibilityState === 'hidden') { await pause(2000); continue }
        try {
          const r = await api<LiveBoard>('/kitchen/board/live?outletId=' + outlet + (since ? '&since=' + since : ''))
          if (stop) return
          if (!r || typeof r.hash !== 'string') return           // not supported here: the normal refresh carries on
          fails = 0; liveAt.current = Date.now(); since = r.hash
          if (r.changed && r.board) { setBoard(r.board); setUpdated(new Date()); setError(null) }
        } catch (e) {
          if (stop) return
          if (e instanceof ApiError && e.status === 429) { liveAt.current = 0; await pause(30000); continue }
          liveAt.current = 0; fails += 1; await pause(Math.min(30000, 2000 * fails))
        }
      }
    })()
    return () => { stop = true }
  }, [outlet])

  const shown = useMemo(() => (board?.stations ?? [])
    .filter((st) => picked.length === 0 || picked.includes(st.id ?? 'none'))
    .map((st) => ({ ...st, cards: arrange(st.cards.filter((c) => (type === 'ALL' || c.orderType === type) && matches(c, q))) })), [board, picked, type, q])
  const everyCard = useMemo(() => (board?.stations ?? []).filter((st) => picked.length === 0 || picked.includes(st.id ?? 'none')).flatMap((st) => st.cards), [board, picked])
  const typeCount = (t: string) => everyCard.filter((c) => c.orderType === t).length
  const stations = shown
  const flat = useMemo(() => shown.flatMap((st) => st.cards), [shown])
  const tally = useMemo(() => { const t = { NEW: 0, PREPARING: 0, READY: 0, SERVED: 0 }; for (const c of flat) for (const i of c.items) t[i.status]++; return t }, [flat])
  const make = useMemo(() => toMake(flat), [flat])
  const expo = useMemo(() => expoOrders(shown), [shown])
  const toggleStation = (id: string) => setPicked((p) => { const n = p.includes(id) ? p.filter((x) => x !== id) : [...p, id]; setPref('galla_kds_stations', JSON.stringify(n)); return n })
  const pickType = (t: string) => { setType(t); setPref('galla_kds_type', t) }
  const toggleSound = () => { if (!soundOn) { setAudioOk(enableSound()); setSoundOn(true); setPref('galla_kds_sound', '1') } else { setSoundOn(false); setPref('galla_kds_sound', '0') } }

  // Chime when a new ticket arrives and a different tone when one turns late. The first load never chimes.
  const seen = useRef<Map<string, string> | null>(null)
  useEffect(() => {
    if (!board) return
    const now = new Map<string, string>(); for (const st of board.stations) for (const c of st.cards) now.set(c.kotId, c.level)
    const before = seen.current; seen.current = now
    if (!before) return
    let fresh = false, late = false
    now.forEach((lvl, id) => { if (!before.has(id)) fresh = true; else if (lvl === 'LATE' && before.get(id) !== 'LATE') late = true })
    if (late || fresh) {
      const c = board.stations.flatMap((st) => st.cards).find((x) => (late ? x.level === 'LATE' && before.get(x.kotId) !== 'LATE' : !before.has(x.kotId)))
      // eslint-disable-next-line react-hooks/set-state-in-effect
      if (c) setFeed(late ? `Order #${c.orderNo} (${where(c)}) is running late` : `New ticket KOT #${c.kotNo} for order #${c.orderNo} (${where(c)})`)
    }
    if (!soundOn) return
    if (late) chime('late'); else if (fresh) chime('new')
  }, [board, soundOn])
  // Keys: arrows select a ticket, B or Space bumps it, R recalls it. Ignored while typing or pressing a button.
  useEffect(() => {
    const on = (e: KeyboardEvent) => {
      const t = e.target as HTMLElement | null
      if (t && (['INPUT', 'SELECT', 'TEXTAREA'].includes(t.tagName) || t.isContentEditable)) return
      const idx = flat.findIndex((c) => c.kotId === selected)
      if (['ArrowDown', 'ArrowRight', 'ArrowUp', 'ArrowLeft'].includes(e.key)) {
        if (flat.length === 0) return; e.preventDefault()
        const step = e.key === 'ArrowDown' || e.key === 'ArrowRight' ? 1 : -1
        setSelected(flat[idx < 0 ? 0 : (idx + step + flat.length) % flat.length].kotId); return
      }
      if (!canAct || idx < 0 || (t && t.tagName === 'BUTTON')) return
      const c = flat[idx]
      if ((e.key === 'b' || e.key === 'B' || e.key === ' ') && c.items.some((i) => i.status !== 'SERVED')) { e.preventDefault(); void bump(c) }
      else if ((e.key === 'r' || e.key === 'R') && recallTargets(c).length) { e.preventDefault(); void recallCard(c) }
    }
    window.addEventListener('keydown', on); return () => window.removeEventListener('keydown', on)
  })
  // Slide tickets to their new place when the order of the list changes (FLIP). Skipped when the browser can't animate or the person asked for less motion.
  const els = useRef(new Map<string, HTMLElement>()); const spots = useRef(new Map<string, number>())
  useLayoutEffect(() => {
    const calm = typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches
    els.current.forEach((el, id) => {
      const top = el.offsetTop; const was = spots.current.get(id)
      if (was !== undefined && was !== top && !calm && typeof el.animate === 'function') el.animate([{ transform: `translateY(${was - top}px)` }, { transform: 'none' }], { duration: 520, easing: 'cubic-bezier(.2,.8,.2,1)' })
      spots.current.set(id, top)
    })
  })

  const ticket = (c: Card) => (
    <article key={c.kotId} ref={(el) => { if (el) els.current.set(c.kotId, el); else els.current.delete(c.kotId) }} className={'kot-card t-' + c.orderType.toLowerCase() + ' ' + (isDone(c) ? 'done' : c.level.toLowerCase()) + (isDone(c) ? ' finished' : '') + (selected === c.kotId ? ' selected' : '')} aria-label={`KOT ${c.kotNo}`} data-selected={selected === c.kotId} onClick={() => setSelected(c.kotId)}>
                <header className="kot-header">
                  <strong className="kot-title"><span className="kot-ico" aria-hidden="true">{TYPE_ICON[c.orderType] ?? '🍽'}</span>KOT #{c.kotNo} · {where(c)}</strong>
                  <span className={`kot-age ${isDone(c) ? 'done' : c.level.toLowerCase()}`}><span aria-hidden="true">{levelIcon[isDone(c) ? 'DONE' : c.level]} </span>{isDone(c) || c.level === 'DONE' ? 'Done' : `${c.ageMinutes} min${levelText[c.level]}`}</span>
                </header>
                <div className="kot-meta">
                  <span className="kot-order">Order <strong>#{c.orderNo}</strong></span>
                </div>
                <ul className="kitchen-items">{c.items.map((i) => (
                  <li key={i.id} className={'kitem ' + i.status.toLowerCase()}>
                    <div className="kitem-info">
                      <span className="kitem-description"><strong className="kitem-quantity">{i.quantity} ×</strong> <span>{i.name}{i.modifiers.length > 0 ? ` (${i.modifiers.join(', ')})` : ''}</span></span>
                      {i.notes && <em className="note">{i.notes}</em>}
                    </div>
                    <div className="kitem-actions">
                      <span className={'kstatus ' + i.status.toLowerCase()}>{statusText[i.status]}</span>
                      {open.has(c.kotId) && <>
                      {canAct && NEXT[i.status] && <button className="btn small" onClick={() => void setItem(i, NEXT[i.status]!.to)} aria-label={`${NEXT[i.status]!.label} ${i.name}`}>{NEXT[i.status]!.label}</button>}
                      {canAct && i.status === 'NEW' && <button className="btn small ready-now" onClick={() => void setItem(i, 'READY')} aria-label={`Mark ${i.name} ready`}>Ready now</button>}
                      {canAct && BACK[i.status] && <button className="link recall-action" onClick={() => void setItem(i, BACK[i.status]!)} aria-label={`Recall ${i.name}`}>Recall</button>}
                      </>}
                    </div>
                  </li>))}</ul>
                <div className="kot-foot">
                  <button className="btn kot-view" aria-expanded={open.has(c.kotId)} onClick={() => toggleOpen(c.kotId)}><span aria-hidden="true">👁 </span>{open.has(c.kotId) ? 'Hide Items' : 'View Items'}</button>
                  {canAct && c.items.some((i) => i.status !== 'SERVED') && <button className="btn primary bump-ticket" aria-label={`Bump ticket: ${stepLabel(c)}`} onClick={() => void bump(c)}><span aria-hidden="true">✓ </span>{stepLabel(c)}</button>}
                </div>
                <div className="kot-sub">
                  <button className="link kot-print" onClick={() => void printKot(c.kotId)}><span aria-hidden="true">🖨 </span>Print ticket</button>
                  {canAct && recallTargets(c).length > 0 && <button className="link recall-ticket" onClick={() => void recallCard(c)}><span aria-hidden="true">↩ </span>Recall ticket</button>}
                </div>
              </article>
  )
  const needTap = soundOn && !audioOk && !soundRunning()
  return (
    <section className="panel stack kitchen-board" aria-label="Kitchen">
      <header className="kb-hero">
        <div className="kb-hero-text"><h2 className="kitchen-title">Kitchen Orders</h2><p>Prepare. Serve. Delight.</p><small>Oldest order first. Finished orders move to Completed.</small></div>
        <ul className="kb-tiles" aria-label="Kitchen summary">
          <li><span aria-hidden="true">🎫</span><small>Tickets</small><strong>{everyCard.filter((c) => !isDone(c)).length}</strong></li>
          <li><span aria-hidden="true">🛎</span><small>Expo</small><strong>{expoOrders((board?.stations ?? []).filter((st) => picked.length === 0 || picked.includes(st.id ?? 'none'))).filter((o) => !o.served).length}</strong></li>
          <li><span aria-hidden="true">🍴</span><small>All Orders</small><strong>{everyCard.length}</strong></li>
          <li><span aria-hidden="true">🪑</span><small>Dine-in</small><strong>{typeCount('DINE_IN')}</strong></li>
          <li><span aria-hidden="true">🛍</span><small>Takeaway</small><strong>{typeCount('TAKEAWAY')}</strong></li>
          <li><span aria-hidden="true">🛵</span><small>Delivery</small><strong>{typeCount('DELIVERY')}</strong></li>
        </ul>
      </header>
      <div className="kb-bar kb-pillbar">
        <div className="kb-chips kb-type" role="group" aria-label="Order type">{TYPES.map(([k, l]) => <button key={k} aria-pressed={type === k} className={(type === k ? 'on ' : '') + 'p-' + k.toLowerCase()} onClick={() => pickType(k)}>{l}<span className="kb-n" aria-hidden="true"> ({k === 'ALL' ? everyCard.length : typeCount(k)})</span></button>)}</div>
        <div className="kb-tabs kb-view" role="group" aria-label="View"><button aria-pressed={view === 'tickets'} className={view === 'tickets' ? 'on' : ''} onClick={() => setView('tickets')}>Tickets<span className="kb-n" aria-hidden="true"> ({everyCard.filter((c) => !isDone(c)).length})</span></button><button aria-pressed={view === 'expo'} className={view === 'expo' ? 'on' : ''} onClick={() => setView('expo')}>Expo<span className="kb-n" aria-hidden="true"> ({expo.filter((o) => !o.served).length})</span></button></div>
        <button className={'kb-sound' + (soundOn ? ' on' : '')} aria-pressed={soundOn} onClick={toggleSound}>{soundOn ? '🔔 Sound on' : '🔕 Sound off'}</button>
        {needTap && <button className="kb-sound tap" onClick={() => setAudioOk(enableSound())}>Tap to enable sound</button>}
        <label className="kb-search"><span aria-hidden="true">🔍</span><input aria-label="Search orders" placeholder="Search order…" value={q} onChange={(e) => setQ(e.target.value)} /></label>
        <button type="button" className="kb-refresh" aria-label="Refresh" title="Refresh" onClick={() => { if (outlet) void load(outlet) }}>↻</button>
      </div>
      {board && board.stations.length > 1 && (
        <div className="kb-chips" role="group" aria-label="Stations">
          <button aria-pressed={picked.length === 0} className={picked.length === 0 ? 'on' : ''} onClick={() => { setPicked([]); setPref('galla_kds_stations', '[]') }}>All stations</button>
          {board.stations.map((st) => { const id = st.id ?? 'none'; const on = picked.includes(id); return <button key={id} aria-pressed={on} className={on ? 'on' : ''} onClick={() => toggleStation(id)}>{st.name}</button> })}</div>)}
      {error && <div role="alert" className="alert">{error}{board ? ' Showing the last update.' : ''}</div>}
      {actionError && <div role="alert" className="alert">{actionError}</div>}
      {!board && !error && <p role="status" className="kitchen-loading">Loading kitchen tickets…</p>}
      {board && board.stations.length === 0 && <p className="muted">Nothing to cook right now. New orders appear here as soon as they are sent to the kitchen.</p>}
      <div className="kb-layout"><div className="kb-main">
      {board && board.stations.length > 0 && view === 'tickets' && make.length > 0 && (
        <details className="kb-make" open><summary>To make now <span>{make.reduce((n, m) => n + m.qty, 0)} {make.reduce((n, m) => n + m.qty, 0) === 1 ? 'item' : 'items'}</span></summary>
          <ul>{make.map((m) => <li key={m.name}><strong>{m.qty} ×</strong> {m.name}</li>)}</ul></details>)}
      {board && board.stations.length > 0 && view === 'expo' && <ExpoView orders={expo} canAct={canAct} onServeAll={(o) => void serveAll(o)} />}
      {board && board.stations.length > 0 && view === 'tickets' && (
        <div className="kitchen-cols kb-stations">{stations.map((s) => (
          <section key={s.id ?? 'none'} className="kitchen-col" aria-label={`Station ${s.name}`}>
            <header className="kitchen-station-head">
              <h3>{s.name}</h3>
              <span className="kitchen-count">{s.cards.filter((c) => !isDone(c)).length} ticket{s.cards.filter((c) => !isDone(c)).length === 1 ? '' : 's'}</span>
            </header>
            {s.cards.filter((c) => !isDone(c)).length === 0 && <p className="kitchen-empty muted">{s.cards.length === 0 ? 'No tickets waiting at this station.' : 'All caught up. Finished tickets are under Completed.'}</p>}
            <div className="kb-grid">{s.cards.filter((c) => !isDone(c)).map((c) => ticket(c))}</div>
            {s.cards.some(isDone) && (
              <details className="kitchen-completed">
                <summary>Completed · {s.cards.filter(isDone).length}<span className="muted"> (shown for 15 minutes after serving)</span></summary>
                <div className="kb-grid">{s.cards.filter(isDone).map((c) => ticket(c))}</div>
              </details>)}
          </section>))}</div>)}
      </div>
        <aside className="kb-side" aria-label="Kitchen status">
          <div className="kb-status">
            <h3>📊 Kitchen Status</h3>
            <div className="kb-ring" role="img" aria-label={`${flat.length} total orders`}><span aria-hidden="true">🍳</span><strong>{flat.length}</strong><small>Total Orders</small></div>
            <ul><li className="new"><i />Waiting<b>{tally.NEW}</b></li><li className="prep"><i />Cooking<b>{tally.PREPARING}</b></li><li className="ready"><i />To serve<b>{tally.READY}</b></li><li className="served"><i />Completed<b>{tally.SERVED}</b></li></ul>
            <small className="muted">Counts are dishes across the tickets shown.</small>
          </div>
          <div className="kb-track"><span aria-hidden="true">🍴</span><strong>Keep the kitchen on track!</strong></div>
        </aside>
      </div>
      {board && board.stations.length > 0 && view === 'tickets' && canAct && <p className="muted kb-keys">Keys: arrows select a ticket · B or Space bumps it · R recalls it</p>}
      <div className="kb-live" role="status" aria-label="Live updates"><span aria-hidden="true">🔔</span><strong>Live Updates:</strong><span className="kb-live-msg"><i aria-hidden="true" />{feed ?? 'Waiting for new orders…'}</span><button type="button" className="btn kb-all" onClick={() => { setView('tickets'); pickType('ALL'); setQ('') }}>View All Orders →</button></div>
      {printNote && <p role="status" className="muted">{printNote}</p>}
      {updated && <p className="muted">Updated {updated.toLocaleTimeString()} · updates live, or every {REFRESH_MS / 1000} seconds if the live link drops</p>}
    </section>)
}

import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { sendToPrinter } from '../lib/printing'

type Status = 'NEW' | 'PREPARING' | 'READY' | 'SERVED'
type Item = { id: string; name: string; quantity: string; notes?: string | null; modifiers: string[]; status: Status }
type Card = { kotId: string; kotNo: number; orderNo: number; orderType: string; tableName?: string | null; ageMinutes: number; level: 'NORMAL' | 'WARN' | 'LATE' | 'DONE'; items: Item[] }
type Station = { id?: string | null; name: string; warnMinutes: number; lateMinutes: number; cards: Card[] }
type Board = { serverTime: string; stations: Station[] }

const REFRESH_MS = 5000
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Could not load the kitchen board.')
const where = (c: Card) => (c.orderType === 'DINE_IN' ? `Table ${c.tableName ?? '?'}` : c.orderType === 'TAKEAWAY' ? 'Takeaway' : 'Delivery')
const levelText = { NORMAL: '', WARN: ' · getting late', LATE: ' · late', DONE: ' · ready' } as const
/** The next step for a line, and the quick path for a NEW line (plan 25.13: forward by one, NEW straight to READY, back by one). */
const NEXT: Record<Status, { to: Status; label: string } | null> = { NEW: { to: 'PREPARING', label: 'Start' }, PREPARING: { to: 'READY', label: 'Ready' }, READY: { to: 'SERVED', label: 'Served' }, SERVED: null }
const BACK: Record<Status, Status | null> = { NEW: null, PREPARING: 'NEW', READY: 'PREPARING', SERVED: 'READY' }
const statusText: Record<Status, string> = { NEW: 'New', PREPARING: 'Preparing', READY: 'Ready', SERVED: 'Served' }

/** Plan S8: what the kitchen has to cook, by station. Read-only; refreshes itself every few seconds. */
export default function KitchenPage({ canAct = false }: { canAct?: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [board, setBoard] = useState<Board | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [updated, setUpdated] = useState<Date | null>(null)
  const [printNote, setPrintNote] = useState<string | null>(null)
  const alive = useRef(true)
  async function move(call: () => Promise<unknown>) {
    setError(null)
    try { await call(); if (outlet) await load(outlet) } catch (e) { setError(msg(e)); if (outlet) await load(outlet) }
  }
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
    const t = setInterval(() => { if (document.visibilityState !== 'hidden') void load(outlet) }, REFRESH_MS)
    return () => clearInterval(t)
  }, [outlet, load])

  return (
    <section className="panel stack kitchen-board" aria-label="Kitchen"><h2 className="kitchen-title">Kitchen</h2>
      {error && <div role="alert" className="alert">{error}{board ? ' Showing the last update.' : ''}</div>}
      {!board && !error && <p role="status" className="kitchen-loading">Loading kitchen tickets…</p>}
      {board && board.stations.length === 0 && <p className="muted">Nothing to cook right now. New orders appear here as soon as they are sent to the kitchen.</p>}
      {board && board.stations.length > 0 && (
        <div className="kitchen-cols">{board.stations.map((s) => (
          <section key={s.id ?? 'none'} className="kitchen-col" aria-label={`Station ${s.name}`}>
            <header className="kitchen-station-head">
              <h3>{s.name}</h3>
              <span className="kitchen-count">{s.cards.length} ticket{s.cards.length === 1 ? '' : 's'}</span>
            </header>
            {s.cards.length === 0 && <p className="kitchen-empty muted">No tickets waiting at this station.</p>}
            {s.cards.map((c) => (
              <article key={c.kotId} className={'kot-card ' + c.level.toLowerCase()} aria-label={`KOT ${c.kotNo}`}>
                <header className="kot-header">
                  <strong className="kot-title">KOT #{c.kotNo} · {where(c)}</strong>
                  <span className={`kot-age ${c.level.toLowerCase()}`}>{c.ageMinutes} min{levelText[c.level]}</span>
                </header>
                <div className="kot-meta">
                  <span className="kot-order">Order <strong>#{c.orderNo}</strong></span>
                  <button className="kot-print" onClick={() => void printKot(c.kotId)}>Print ticket</button>
                </div>
                <ul className="kitchen-items">{c.items.map((i) => (
                  <li key={i.id} className={'kitem ' + i.status.toLowerCase()}>
                    <div className="kitem-info">
                      <span className="kitem-description"><strong className="kitem-quantity">{i.quantity} ×</strong> <span>{i.name}{i.modifiers.length > 0 ? ` (${i.modifiers.join(', ')})` : ''}</span></span>
                      {i.notes && <em className="note">{i.notes}</em>}
                    </div>
                    <div className="kitem-actions">
                      <span className={'kstatus ' + i.status.toLowerCase()}>{statusText[i.status]}</span>
                      {canAct && NEXT[i.status] && <button className="btn small" onClick={() => void setItem(i, NEXT[i.status]!.to)} aria-label={`${NEXT[i.status]!.label} ${i.name}`}>{NEXT[i.status]!.label}</button>}
                      {canAct && i.status === 'NEW' && <button className="btn small ready-now" onClick={() => void setItem(i, 'READY')} aria-label={`Mark ${i.name} ready`}>Ready now</button>}
                      {canAct && BACK[i.status] && <button className="link recall-action" onClick={() => void setItem(i, BACK[i.status]!)} aria-label={`Recall ${i.name}`}>Recall</button>}
                    </div>
                  </li>))}</ul>
                {canAct && c.items.some((i) => i.status !== 'SERVED') && <button className="btn primary bump-ticket" onClick={() => void bump(c)}>Bump ticket</button>}
              </article>))}
          </section>))}</div>)}
      {printNote && <p role="status" className="muted">{printNote}</p>}
      {updated && <p className="muted">Updated {updated.toLocaleTimeString()} · refreshes every {REFRESH_MS / 1000} seconds</p>}
    </section>)
}

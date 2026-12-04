import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { sendToPrinter } from '../lib/printing'

type Item = { name: string; quantity: string; notes?: string | null; modifiers: string[] }
type Card = { kotId: string; kotNo: number; orderNo: number; orderType: string; tableName?: string | null; ageMinutes: number; level: 'NORMAL' | 'WARN' | 'LATE'; items: Item[] }
type Station = { id?: string | null; name: string; warnMinutes: number; lateMinutes: number; cards: Card[] }
type Board = { serverTime: string; stations: Station[] }

const REFRESH_MS = 5000
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Could not load the kitchen board.')
const where = (c: Card) => (c.orderType === 'DINE_IN' ? `Table ${c.tableName ?? '?'}` : c.orderType === 'TAKEAWAY' ? 'Takeaway' : 'Delivery')
const levelText = { NORMAL: '', WARN: ' · getting late', LATE: ' · late' } as const

/** Plan S8: what the kitchen has to cook, by station. Read-only; refreshes itself every few seconds. */
export default function KitchenPage() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [board, setBoard] = useState<Board | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [updated, setUpdated] = useState<Date | null>(null)
  const [printNote, setPrintNote] = useState<string | null>(null)
  const alive = useRef(true)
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
    <section className="panel stack" aria-label="Kitchen"><h2>Kitchen</h2>
      {error && <div role="alert" className="alert">{error}{board ? ' Showing the last update.' : ''}</div>}
      {!board && !error && <p role="status">Loading…</p>}
      {board && board.stations.length === 0 && <p className="muted">Nothing to cook right now. New orders appear here as soon as they are sent to the kitchen.</p>}
      {board && board.stations.length > 0 && (
        <div className="kitchen-cols">{board.stations.map((s) => (
          <div key={s.id ?? 'none'} className="kitchen-col" aria-label={`Station ${s.name}`}>
            <h3>{s.name} <span className="muted">({s.cards.length})</span></h3>
            {s.cards.map((c) => (
              <article key={c.kotId} className={'kot-card ' + c.level.toLowerCase()} aria-label={`KOT ${c.kotNo}`}>
                <header className="row between"><strong>KOT #{c.kotNo} · {where(c)}</strong><span>{c.ageMinutes} min{levelText[c.level]}</span></header>
                <p className="muted">Order {c.orderNo} · <button className="link" onClick={() => void printKot(c.kotId)}>Print ticket</button></p>
                <ul className="plain">{c.items.map((i, n) => (
                  <li key={n}><strong>{i.quantity} ×</strong> {i.name}{i.modifiers.length > 0 ? ` (${i.modifiers.join(', ')})` : ''}{i.notes ? <em className="note"> — {i.notes}</em> : null}</li>))}</ul>
              </article>))}
          </div>))}</div>)}
      {printNote && <p role="status" className="muted">{printNote}</p>}
      {updated && <p className="muted">Updated {updated.toLocaleTimeString()} · refreshes every {REFRESH_MS / 1000} seconds</p>}
    </section>)
}

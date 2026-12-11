import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError, newIdempotencyKey } from '../lib/api'
import { rupees } from '../lib/format'

type Readiness = { openOrders: number; unpaidBills: number; openShifts: number; pendingUpi?: number }
type Current = { outletId: string; businessDate: string; status: 'OPEN' | 'CLOSED'; closingId?: string | null; openingCash: string; expectedCash: string; readiness: Readiness; reopenCount: number }
type Closing = { id: string; businessDate: string; status: string; openingCash: string; expectedCash?: string | null; countedCash?: string | null; cashVariance?: string | null; closedAt?: string | null; reopenCount: number; emailQueued: boolean;
  summary?: { sales?: { grandTotal: string }; bills?: { count: number }; warnings?: string[] } | null }

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
const num = (s: string) => (s.trim() === '' || Number.isNaN(Number(s)) ? null : Number(s))

export default function DayClosePage({ isOwner }: { isOwner: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [cur, setCur] = useState<Current | null>(null)
  const [recent, setRecent] = useState<Closing[]>([])
  const [error, setError] = useState<string | null>(null)
  const [done, setDone] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [opening, setOpening] = useState(''); const [counted, setCounted] = useState(''); const [force, setForce] = useState(false)

  const load = useCallback(async (o: string) => {
    try {
      const c = await api<Current>('/day-closing/current?outletId=' + o)
      setCur(c); setOpening(c.openingCash); setError(null)
      setRecent(await api<Closing[]>('/day-closing/recent?outletId=' + o))
    } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutlet(l[0].id); return load(l[0].id) } setError('Add an outlet first.') }).catch((e) => setError(msg(e))) }, [load])

  if (error && !cur) return <div role="alert" className="alert">{error}</div>
  if (!cur || !outlet) return <p role="status">Loading…</p>

  const oid: string = outlet; const day = cur.businessDate
  const r = cur.readiness
  const takenToday = Number(cur.expectedCash) - Number(cur.openingCash)
  const openingNum = num(opening); const countedNum = num(counted)
  const expected = openingNum === null ? null : openingNum + takenToday
  const variance = expected === null || countedNum === null ? null : countedNum - expected
  const blocked = r.openShifts > 0 || (r.openOrders > 0 && !(force && isOwner))

  async function close(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null); setDone(null)
    try {
      const body: Record<string, unknown> = { outletId: oid, countedCash: counted.trim(), businessDate: day, force: force && isOwner }
      if (opening.trim() !== '') body.openingCash = opening.trim()
      await api('/day-closing/close', { method: 'POST', headers: { 'Idempotency-Key': newIdempotencyKey() }, body: JSON.stringify(body) })
      setDone('Day closed. The summary has been emailed.'); setCounted(''); setForce(false); await load(oid)
    } catch (err) { setError(msg(err)) } finally { setBusy(false) }
  }
  async function resend(id: string) {
    setError(null); setDone(null)
    try { await api('/day-closing/' + id + '/resend-email', { method: 'POST' }); setDone('The summary email has been queued again.'); await load(oid) } catch (err) { setError(msg(err)) }
  }
  async function reopen(id: string) {
    const reason = window.prompt('Why are you reopening this day? (this is recorded)'); if (!reason) return
    setError(null); setDone(null)
    try { await api('/day-closing/' + id + '/reopen', { method: 'POST', body: JSON.stringify({ reason }) }); setDone('The day is open again. Close it again when you are done.'); await load(oid) } catch (err) { setError(msg(err)) }
  }

  return (
    <section className="panel stack workspace-surface dayclose-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">📅</span><div><p className="workspace-eyebrow">END OF DAY</p><h2>Close the day</h2><p>Review the checks and cash before closing.</p></div></header>
      <p className="workspace-card dayclose-date">Business date: <strong>{cur.businessDate}</strong> · <span className="workspace-badge">{cur.status === 'CLOSED' ? 'Closed' : 'Open'}</span></p>
      {error && <div role="alert" className="alert">{error}</div>}
      {done && <div role="status" className="banner info">{done}</div>}

      {cur.status === 'CLOSED' ? (
        <div className="stack workspace-card"><p>This day is closed. New orders and bills for it are blocked.</p>
          {cur.closingId && <div className="inline"><button className="btn" onClick={() => void resend(cur.closingId!)}>Resend summary email</button>
            {isOwner && <button className="btn" onClick={() => void reopen(cur.closingId!)}>Reopen this day</button>}</div>}</div>
      ) : (
        <form className="stack" onSubmit={(e) => void close(e)} aria-label="Close the day">
          <div className="workspace-card">
          <h3>1. Check</h3>
          <ul>
            <li className={r.openOrders > 0 ? 'bad' : ''}>{r.openOrders === 0 ? 'No open orders.' : `${r.openOrders} order${r.openOrders === 1 ? ' is' : 's are'} still open (not paid or cancelled).`}</li>
            <li>{r.unpaidBills === 0 ? 'Every bill is paid.' : `${r.unpaidBills} bill${r.unpaidBills === 1 ? ' is' : 's are'} not paid yet.`}</li>
            {(r.pendingUpi ?? 0) > 0 && <li className="bad">{r.pendingUpi} UPI payment{r.pendingUpi === 1 ? ' is' : 's are'} waiting to be confirmed. Confirm or cancel them on the bill.</li>}
            <li className={r.openShifts > 0 ? 'bad' : ''}>{r.openShifts === 0 ? 'No cashier shift is open.' : `${r.openShifts} cashier shift${r.openShifts === 1 ? ' is' : 's are'} still open. Close them first (Shifts & cash).`}</li>
          </ul>
          {r.openOrders > 0 && isOwner && <label className="check"><input type="checkbox" checked={force} onChange={(e) => setForce(e.target.checked)} /> Close anyway (the open orders can no longer be billed unless you reopen the day)</label>}
          {r.openOrders > 0 && !isOwner && <p className="muted">Bill or cancel the open orders, or ask the owner to close anyway.</p>}
          </div>
          <div className="workspace-card dayclose-cash">
          <h3>2. Cash</h3>
          <label>Opening cash (₹)<input inputMode="decimal" value={opening} onChange={(e) => setOpening(e.target.value)} /></label>
          <p>Expected in the drawer: <strong>{expected === null ? '—' : rupees(String(expected))}</strong></p>
          <label>Counted cash (₹)<input inputMode="decimal" required value={counted} onChange={(e) => setCounted(e.target.value)} /></label>
          {variance !== null && <p role="status" className={Math.abs(variance) > 0.005 ? 'bad' : ''}>Difference: <strong>{rupees(String(variance))}</strong>{Math.abs(variance) > 0.005 ? (variance < 0 ? ' (short)' : ' (over)') : ' (matches)'}</p>}
          </div>
          <div className="workspace-card">
          <h3>3. Close</h3>
          <button className="btn primary" disabled={busy || blocked || countedNum === null || countedNum < 0}>{busy ? 'Closing…' : 'Close day & email summary'}</button>
          </div>
        </form>)}

      <section className="workspace-card">
      <h3>Recent days</h3>
      {recent.length === 0 ? <p className="muted">No day has been closed yet.</p> : (
        <table className="tbl"><thead><tr><th>Date</th><th>Status</th><th>Sales</th><th>Cash difference</th></tr></thead>
          <tbody>{recent.map((c) => <tr key={c.id}><td>{c.businessDate}</td><td>{c.status === 'CLOSED' ? 'Closed' : 'Reopened'}{c.reopenCount > 0 ? ` (${c.reopenCount}×)` : ''}</td>
            <td>{c.summary?.sales ? rupees(c.summary.sales.grandTotal) : '—'}</td><td>{c.cashVariance ? rupees(c.cashVariance) : '—'}</td></tr>)}</tbody></table>)}
      </section>
    </section>)
}

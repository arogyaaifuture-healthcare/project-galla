import { pollEvery } from '../../lib/poll'
import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { when } from '../../lib/format'

type Pending = { id: string; tableName: string; guestName?: string | null; note?: string | null; createdAt: string; lines: { name: string; variant?: string | null; quantity: string; notes?: string | null }[] }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** Orders guests sent from the QR on their table. Staff accept (goes to the kitchen) or turn down. Checks every 15 seconds. */
export default function GuestOrdersBar({ outletId, onChanged }: { outletId: string; onChanged: () => void }) {
  const [rows, setRows] = useState<Pending[]>([]); const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState<string | null>(null); const [rejecting, setRejecting] = useState<string | null>(null); const [why, setWhy] = useState('')
  const load = useCallback(() => { api<Pending[]>('/guest-orders?outletId=' + outletId).then(setRows).catch(() => { /* a failed refresh keeps what is shown; the next check retries */ }) }, [outletId])
  useEffect(() => { load(); return pollEvery(load, 15000) }, [load])
  async function decide(id: string, path: 'accept' | 'reject') {
    setBusy(id); setErr(null)
    try { await api(`/guest-orders/${id}/${path}`, { method: 'POST', ...(path === 'reject' ? { body: JSON.stringify({ reason: why.trim() }) } : {}) }); setRejecting(null); setWhy(''); load(); onChanged() }
    catch (e) { setErr(msg(e)); load() } finally { setBusy(null) }
  }
  if (rows.length === 0 && !err) return null
  return (
    <section className="panel stack" aria-label="Guest orders" role="region">
      <h3>Guest orders waiting ({rows.length})</h3>
      {err && <div role="alert" className="alert">{err}</div>}
      <ul className="plain">{rows.map((r) => (
        <li key={r.id} className="stack">
          <strong>Table {r.tableName}</strong> <span className="muted">{when(r.createdAt)}{r.guestName ? ` · ${r.guestName}` : ''}</span>
          <ul className="plain">{r.lines.map((l, i) => <li key={i}>{l.quantity} × {l.name}{l.variant ? ` (${l.variant})` : ''}{l.notes ? ` – ${l.notes}` : ''}</li>)}</ul>
          {r.note && <p className="muted">Note: {r.note}</p>}
          {rejecting === r.id ? (
            <div className="row"><input aria-label="Why not" placeholder="Reason" value={why} onChange={(e) => setWhy(e.target.value)} /><button className="btn" disabled={busy === r.id || why.trim().length < 3} onClick={() => void decide(r.id, 'reject')}>Turn down</button><button className="btn" onClick={() => setRejecting(null)}>Back</button></div>
          ) : (
            <div className="row"><button className="btn primary" disabled={busy === r.id} onClick={() => void decide(r.id, 'accept')}>Accept and send to kitchen</button><button className="btn" disabled={busy === r.id} onClick={() => { setRejecting(r.id); setWhy('') }}>Turn down</button></div>
          )}
        </li>))}
      </ul>
    </section>
  )
}

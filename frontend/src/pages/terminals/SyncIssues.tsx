import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { conflictText, rejectedText } from './model'
import './terminals.css'

type Conflict = { id: string; deviceName: string; billNumber: string | null; type: string; severity: string; details: string | null; createdAt: string }
type Command = { id: string; deviceName: string; errorCode: string | null; attempts: number; receivedAt: string }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')
const when = (iso: string) => new Date(iso).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })

/** Owner's view of what went wrong with offline orders. Nothing here is lost: every rejected order is kept, and a difference only asks to be looked at. */
export default function SyncIssues({ outletId, isOwner }: { outletId: string; isOwner: boolean }) {
  const [conflicts, setConflicts] = useState<Conflict[] | null>(null)
  const [rejected, setRejected] = useState<Command[]>([])
  const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const load = useCallback(async () => {
    try {
      setConflicts(await api<Conflict[]>(`/sync/conflicts?outletId=${outletId}&status=OPEN`))
      if (isOwner) setRejected(await api<Command[]>(`/sync/commands?outletId=${outletId}&status=REJECTED`))
    } catch (e) { setError(msg(e)) }
  }, [outletId, isOwner])
  useEffect(() => { void load() }, [load])
  async function run(fn: () => Promise<unknown>, done: string) { setBusy(true); setError(null); setOk(null); try { await fn(); setOk(done) } catch (e) { setError(msg(e)) } finally { setBusy(false); await load() } }
  const handled = (c: Conflict) => { const note = window.prompt('What did you check or do? (at least 5 letters)'); if (note && note.trim().length >= 5) void run(() => api(`/sync/conflicts/${c.id}/resolve`, { method: 'POST', body: JSON.stringify({ note: note.trim() }) }), 'Marked as handled.') }
  const retry = (c: Command) => void run(() => api(`/sync/commands/${c.id}/retry`, { method: 'POST', body: '{}' }), 'Accepted. The order is now in Galla.')
  if (!conflicts && !error) return null
  const none = (conflicts?.length ?? 0) === 0 && rejected.length === 0
  return (
    <section className="panel stack" aria-label="Offline orders to check">
      <h3>Offline orders to check</h3>
      {error && <div role="alert" className="alert">{error}</div>}{ok && <p role="status">{ok}</p>}
      {none && !error && <p className="muted">Nothing to check. Every order sent from a counter was accepted without differences.</p>}
      {(conflicts?.length ?? 0) > 0 && <ul className="price-list">{conflicts!.map((c) => (
        <li key={c.id} className="price-rule"><div className="price-rule-top"><strong>{c.billNumber ?? 'Order'}</strong><span className={'price-chip ' + (c.severity === 'CRITICAL' ? 'off' : 'wait')}>{c.severity === 'CRITICAL' ? 'Please check' : 'For information'}</span></div>
          <p>{conflictText(c.type)}</p><p className="muted">{c.deviceName} · {when(c.createdAt)}</p><div className="row"><button className="btn" disabled={busy} onClick={() => handled(c)}>Mark as handled</button></div></li>))}</ul>}
      {rejected.length > 0 && <>
        <h4>Orders Galla could not accept</h4>
        <ul className="price-list">{rejected.map((c) => (
          <li key={c.id} className="price-rule"><p>{rejectedText(c.errorCode)}</p><p className="muted">{c.deviceName} · {when(c.receivedAt)} · tried {c.attempts} time{c.attempts === 1 ? '' : 's'}</p>
            <div className="row"><button className="btn" disabled={busy} onClick={() => retry(c)}>Try again</button></div></li>))}</ul></>}
    </section>)
}

import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { when } from '../../lib/format'

type Row = { id: string; restaurant: string | null; recipient: string; template: string; status: string; attempts: number; lastError: string | null; createdAt: string; sentAt: string | null }
type Log = { counts: Record<string, number>; rows: Row[] }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong.')
const NAMES: Record<string, string> = { SENT: 'Sent', PENDING: 'Waiting', SENDING: 'Sending', FAILED: 'Failed' }
const nice = (code: string) => code.toLowerCase().replace(/_/g, ' ').replace(/^./, (c) => c.toUpperCase())

/** Every email the system queued, newest first: who it went to, whether it arrived, why it failed, and a button to try a failed one again. */
export default function MailLog() {
  const [log, setLog] = useState<Log | null>(null); const [err, setErr] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null)
  const [only, setOnly] = useState<string>('ALL'); const [q, setQ] = useState('')
  const load = useCallback(() => { api<Log>('/platform/mail-log').then((l) => { setLog(l); setErr(null) }).catch((e) => setErr(msg(e))) }, [])
  useEffect(() => { load() }, [load])
  async function again(r: Row) {
    setNote(null)
    try { await api(`/platform/mail-log/${r.id}/retry`, { method: 'POST', body: '{}' }); setNote('Queued again. It goes out within a minute.'); load() } catch (e) { setNote(msg(e)) }
  }
  if (err) return <p role="alert" className="error">{err}</p>
  if (!log) return <p className="muted">Loading…</p>
  const rows = log.rows.filter((r) => (only === 'ALL' || r.status === only) && (!q.trim() || `${r.recipient} ${r.restaurant ?? ''} ${r.template}`.toLowerCase().includes(q.trim().toLowerCase())))
  return (
    <section aria-label="Email log">
      <h2>Emails</h2>
      <p className="muted">Every email the system sent or tried to send. Latest 200 shown; the counts cover the last 30 days.</p>
      <div className="row wrap" role="group" aria-label="Filter emails">
        {['ALL', 'FAILED', 'PENDING', 'SENT'].map((s) => <button key={s} className={'btn' + (only === s ? ' primary' : '')} aria-pressed={only === s} onClick={() => setOnly(s)}>{s === 'ALL' ? 'All' : NAMES[s]}{s !== 'ALL' && ` (${(log.counts[s] ?? 0) + (s === 'PENDING' ? (log.counts.SENDING ?? 0) : 0)})`}</button>)}
        <input aria-label="Search emails" placeholder="Search restaurant, email or type" value={q} onChange={(e) => setQ(e.target.value)} />
        <button className="btn" onClick={load}>Refresh</button>
      </div>
      {note && <p role="status" className="muted">{note}</p>}
      {rows.length === 0 ? <p className="muted">No emails to show.</p> : (
        <table className="table"><thead><tr><th>When</th><th>To</th><th>Restaurant</th><th>Email</th><th>Status</th><th /></tr></thead>
          <tbody>{rows.map((r) => (
            <tr key={r.id}><td>{when(r.createdAt)}</td><td>{r.recipient}</td><td>{r.restaurant ?? '—'}</td><td>{nice(r.template)}</td>
              <td>{NAMES[r.status] ?? r.status}{r.status === 'FAILED' && r.lastError ? <div className="muted">{r.lastError}</div> : null}{r.attempts > 1 && r.status !== 'SENT' ? <div className="muted">{r.attempts} tries</div> : null}</td>
              <td>{r.status === 'FAILED' && <button className="btn" aria-label={`Send again to ${r.recipient}`} onClick={() => void again(r)}>Send again</button>}</td></tr>))}</tbody></table>)}
    </section>)
}

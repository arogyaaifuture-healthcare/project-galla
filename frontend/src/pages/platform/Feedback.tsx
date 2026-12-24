import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import { when } from '../../lib/format'
import { msg } from '../HelpPage'

type Overview = { average30d: number | null; count30d: number; byCategory: Record<string, number>; recent: { id: string; restaurant: string; rating: number; category: string; message: string | null; createdAt: string; showPublicly?: boolean; approved?: boolean }[] }

export default function Feedback() {
  const [d, setD] = useState<Overview | null>(null); const [error, setError] = useState<string | null>(null)
  useEffect(() => { api<Overview>('/platform/feedback').then(setD).catch((e) => setError(msg(e))) }, [])
  async function approve(id: string, approved: boolean) {
    try { await api(`/platform/feedback/${id}/approval`, { method: 'POST', body: JSON.stringify({ approved }) }); setD(await api<Overview>('/platform/feedback')) } catch (e) { setError(msg(e)) }
  }
  if (error) return <div role="alert" className="alert">{error}</div>
  if (!d) return <p role="status">Loading…</p>
  return (
    <section className="panel stack"><h2>Feedback</h2>
      <p>Last 30 days: <strong>{d.count30d}</strong> response{d.count30d === 1 ? '' : 's'}{d.average30d != null && <> · average <strong>{d.average30d.toFixed(1)}</strong> / 5</>}</p>
      {Object.keys(d.byCategory).length > 0 && <p className="muted">{Object.entries(d.byCategory).map(([k, v]) => `${k.toLowerCase()}: ${v}`).join(' · ')}</p>}
      {d.recent.length === 0 ? <p className="muted">No feedback yet.</p> : (
        <table className="tbl"><thead><tr><th>Restaurant</th><th>Rating</th><th>About</th><th>Comment</th><th>When</th><th>Home page</th></tr></thead>
          <tbody>{d.recent.map((r) => <tr key={r.id}><td>{r.restaurant}</td><td>{r.rating} / 5</td><td>{r.category.toLowerCase()}</td><td>{r.message ?? '—'}</td><td>{when(r.createdAt)}</td><td>{r.showPublicly ? <button className="btn small" onClick={() => void approve(r.id, !r.approved)}>{r.approved ? 'Hide' : 'Approve'}</button> : <span className="muted">Not allowed</span>}</td></tr>)}</tbody></table>)}
    </section>)
}

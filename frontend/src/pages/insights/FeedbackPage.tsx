import { type FormEvent, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { when } from '../../lib/format'
import { Table } from '../../components/ui/Table'

type Row = { id: string; billNumber: string; rating: number; comment: string | null; createdAt: string }
type Report = { count: number; average: string; stars: number[]; recent: Row[]; reviewUrl: string | null }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** Insights → Customer feedback: what customers rated from their bill page, and the Google review link shown only to happy customers. */
export default function FeedbackPage({ isOwner }: { isOwner: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null); const [days, setDays] = useState(30); const [r, setR] = useState<Report | null>(null)
  const [link, setLink] = useState(''); const [ok, setOk] = useState<string | null>(null); const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => setOutlet(l[0]?.id ?? null)).catch((e) => setErr(msg(e))) }, [])
  useEffect(() => {
    if (!outlet) return
    let live = true
    api<Report>(`/feedback?outletId=${outlet}&days=${days}`).then((x) => { if (live) { setR(x); setLink((v) => v || x.reviewUrl || '') } }).catch((e) => { if (live) setErr(msg(e)) })
    return () => { live = false }
  }, [outlet, days])
  async function save(e: FormEvent) {
    e.preventDefault(); if (!outlet) return
    setBusy(true); setErr(null); setOk(null)
    try { await api(`/feedback/review-link?outletId=${outlet}`, { method: 'PUT', body: JSON.stringify({ url: link.trim() }) }); setOk(link.trim() ? 'Saved. Customers who give 4 or 5 stars will see a Google review button.' : 'Removed. No review button is shown.') }
    catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }
  if (err && !r) return <section className="panel stack"><h2>Customer feedback</h2><div role="alert" className="alert">{err}</div></section>
  if (!r) return <p role="status" className="muted">Loading…</p>
  const top = Math.max(1, ...r.stars)
  return (
    <div className="workspace-page">
      <h2>Customer feedback</h2>
      <p className="muted">Customers rate their visit from the link on their bill. Low ratings stay here, with you. Only 4 and 5 stars are shown your Google review button.</p>
      <div className="panel stack">
        <label>Show<select value={days} onChange={(e) => setDays(Number(e.target.value))}><option value={7}>Last 7 days</option><option value={30}>Last 30 days</option><option value={90}>Last 90 days</option></select></label>
        {r.count === 0 ? <p className="muted">No feedback yet in this period. Share a bill link with customers to start collecting it.</p> : <>
          <p><strong style={{ fontSize: '1.6rem' }}>{r.average}</strong> / 5 from {r.count} {r.count === 1 ? 'rating' : 'ratings'}</p>
          <ul className="plain" aria-label="Ratings by star">{[5, 4, 3, 2, 1].map((s) => <li key={s} className="row"><span style={{ width: '3.5rem' }}>{s} ★</span><span style={{ flex: 1, background: 'rgba(0,0,0,.08)', borderRadius: 4, height: 10 }}><span style={{ display: 'block', height: 10, borderRadius: 4, background: '#e8a50c', width: `${(r.stars[s - 1] / top) * 100}%` }} /></span><span style={{ width: '2.5rem', textAlign: 'right' }}>{r.stars[s - 1]}</span></li>)}</ul></>}
      </div>
      {r.recent.length > 0 && <Table rows={r.recent} rowKey={(x) => x.id} columns={[
        { key: 'at', header: 'When', render: (x) => when(x.createdAt), sortValue: (x) => x.createdAt },
        { key: 'bill', header: 'Bill', render: (x) => x.billNumber },
        { key: 'rating', header: 'Rating', render: (x) => '★'.repeat(x.rating) + '☆'.repeat(5 - x.rating), sortValue: (x) => x.rating, numeric: true },
        { key: 'comment', header: 'Comment', render: (x) => x.comment ?? '—' },
      ]} />}
      {isOwner && <form className="panel stack" onSubmit={(e) => void save(e)}>
        <h3 style={{ margin: 0 }}>Google review link</h3>
        <label>Your business's Google review link<input type="url" value={link} onChange={(e) => setLink(e.target.value)} placeholder="https://g.page/r/…/review" maxLength={500} /></label>
        <p className="muted">Find it in your Google Business Profile → Ask for reviews → Share review form. Leave it empty to turn the button off.</p>
        {err && <p role="alert" className="alert">{err}</p>}{ok && <p role="status" className="ok">{ok}</p>}
        <button className="btn primary" disabled={busy}>Save link</button>
      </form>}
    </div>)
}

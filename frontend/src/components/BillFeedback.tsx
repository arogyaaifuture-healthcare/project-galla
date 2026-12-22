import { useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'

type Fb = { given: boolean; rating: number | null; reviewUrl: string | null }

/** On the customer's bill page: five stars and an optional note. A happy answer shows the restaurant's Google review button; a low one stays private with the restaurant. */
export default function BillFeedback({ token }: { token: string }) {
  const [fb, setFb] = useState<Fb | null>(null); const [rating, setRating] = useState(0); const [note, setNote] = useState(''); const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null)
  const url = `/public/bills/${encodeURIComponent(token)}/feedback`
  useEffect(() => { let live = true; api<Fb>(url).then((x) => { if (live) setFb(x) }).catch(() => undefined); return () => { live = false } }, [url])
  if (!fb) return null
  if (fb.given) return (
    <section className="stack no-print" aria-label="Your feedback">
      <p role="status" className="ok">Thank you for your feedback{fb.rating ? ` (${fb.rating} of 5)` : ''}.</p>
      {fb.reviewUrl && <a className="btn primary" href={fb.reviewUrl} target="_blank" rel="noreferrer noopener">Share it on Google</a>}
      {fb.rating != null && fb.rating < 4 && <p className="muted">Your message went to the restaurant owner.</p>}
    </section>)
  async function send() {
    if (rating < 1) { setErr('Tap a star first.'); return }
    setBusy(true); setErr(null)
    try { setFb(await api<Fb>(url, { method: 'POST', body: JSON.stringify({ rating, comment: note.trim() || undefined }) })) }
    catch (e) { if (e instanceof ApiError && e.code === 'FEEDBACK_ALREADY_GIVEN') setFb({ given: true, rating: null, reviewUrl: null }); else setErr(e instanceof ApiError ? e.message : 'Could not send. Please try again.') }
    finally { setBusy(false) }
  }
  return (
    <section className="stack no-print" aria-label="Rate your visit">
      <h2 style={{ margin: 0, fontSize: '1.05rem' }}>How was your visit?</h2>
      <div className="row" role="radiogroup" aria-label="Rating">
        {[1, 2, 3, 4, 5].map((n) => <button key={n} type="button" role="radio" aria-checked={rating === n} aria-label={`${n} star${n === 1 ? '' : 's'}`} className="star-btn" onClick={() => setRating(n)}>{n <= rating ? '★' : '☆'}</button>)}
      </div>
      {rating > 0 && <label>Anything to add? (optional)<textarea value={note} maxLength={1000} rows={3} onChange={(e) => setNote(e.target.value)} /></label>}
      {err && <p role="alert" className="alert">{err}</p>}
      {rating > 0 && <button className="btn primary" disabled={busy} onClick={() => void send()}>Send feedback</button>}
    </section>)
}

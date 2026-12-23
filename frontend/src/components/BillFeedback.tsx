import { useEffect, useState } from 'react'
import { createPortal } from 'react-dom'
import { api, ApiError } from '../lib/api'
import './feedbackPopup.css'

type Fb = { given: boolean; rating: number | null; reviewUrl: string | null }

/** On the customer's bill page. A few seconds after the bill opens, a small pop-up asks "How was your visit?" with five stars and an optional note. It never blocks the bill: "Not now" closes it, it is not shown again on that bill, and a small button stays on the page. A happy answer shows the restaurant's Google review button; a low one stays private with the restaurant. */
const seenKey = (token: string) => `galla.fb.seen.${token}`
const wasSeen = (token: string) => { try { return localStorage.getItem(seenKey(token)) === '1' } catch { return false } }
const markSeen = (token: string) => { try { localStorage.setItem(seenKey(token), '1') } catch { /* private mode: the pop-up may show again, which is harmless */ } }

export default function BillFeedback({ token, delayMs = 2500 }: { token: string; delayMs?: number }) {
  const [fb, setFb] = useState<Fb | null>(null); const [rating, setRating] = useState(0); const [note, setNote] = useState(''); const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null)
  const [open, setOpen] = useState(false)
  const url = `/public/bills/${encodeURIComponent(token)}/feedback`
  useEffect(() => { let live = true; api<Fb>(url).then((x) => { if (live) setFb(x) }).catch(() => undefined); return () => { live = false } }, [url])
  const askNow = fb !== null && !fb.given && !wasSeen(token)
  useEffect(() => {
    if (!askNow) return
    const t = window.setTimeout(() => { setOpen(true); markSeen(token) }, delayMs)
    return () => window.clearTimeout(t)
  }, [askNow, delayMs, token])
  useEffect(() => {
    if (!open) return
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') setOpen(false) }
    document.addEventListener('keydown', onKey); return () => document.removeEventListener('keydown', onKey)
  }, [open])
  if (!fb) return null
  async function send() {
    if (rating < 1) { setErr('Tap a star first.'); return }
    setBusy(true); setErr(null)
    try { setFb(await api<Fb>(url, { method: 'POST', body: JSON.stringify({ rating, comment: note.trim() || undefined }) })) }
    catch (e) { if (e instanceof ApiError && e.code === 'FEEDBACK_ALREADY_GIVEN') setFb({ given: true, rating: null, reviewUrl: null }); else setErr(e instanceof ApiError ? e.message : 'Could not send. Please try again.') }
    finally { setBusy(false) }
  }
  const thanks = fb.given && (
    <div className="stack">
      <p role="status" className="ok">Thank you for your feedback{fb.rating ? ` (${fb.rating} of 5)` : ''}.</p>
      {fb.reviewUrl && <a className="btn primary" href={fb.reviewUrl} target="_blank" rel="noreferrer noopener">Share it on Google</a>}
      {fb.rating != null && fb.rating < 4 && <p className="muted">Your message went to the restaurant owner.</p>}
    </div>)
  if (fb.given && !open) return <section className="stack no-print" aria-label="Your feedback">{thanks}</section>
  return (
    <>
      {!fb.given && <button type="button" className="btn no-print" onClick={() => setOpen(true)}>⭐ Rate your visit</button>}
      {open && createPortal(
        <div className="fb-backdrop no-print" onClick={(e) => { if (e.target === e.currentTarget) setOpen(false) }}>
          <div className="fb-sheet" role="dialog" aria-modal="true" aria-label="Rate your visit">
            {thanks || (<>
              <h2 style={{ margin: 0, fontSize: '1.15rem' }}>How was your visit?</h2>
              <div className="row fb-stars" role="radiogroup" aria-label="Rating">
                {[1, 2, 3, 4, 5].map((n) => <button key={n} type="button" role="radio" aria-checked={rating === n} aria-label={`${n} star${n === 1 ? '' : 's'}`} className="star-btn" onClick={() => setRating(n)}>{n <= rating ? '★' : '☆'}</button>)}
              </div>
              {rating > 0 && <label>Anything to add? (optional)<textarea value={note} maxLength={1000} rows={3} onChange={(e) => setNote(e.target.value)} /></label>}
              {err && <p role="alert" className="alert">{err}</p>}
              {rating > 0 && <button className="btn primary" disabled={busy} onClick={() => void send()}>Send feedback</button>}
            </>)}
            <button type="button" className="btn" onClick={() => setOpen(false)}>{fb.given ? 'Close' : 'Not now'}</button>
          </div>
        </div>, document.body)}
    </>)
}

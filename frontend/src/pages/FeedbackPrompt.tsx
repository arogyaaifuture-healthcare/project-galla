import { useEffect, useState } from 'react'
import { createPortal } from 'react-dom'
import { api } from '../lib/api'
import '../components/feedbackPopup.css'

const KEY = 'galla_feedback_snooze_until'
const DAYS = 3
const snoozed = () => { try { return Date.now() < Number(localStorage.getItem(KEY) ?? 0) } catch { return false } }
const snooze = () => { try { localStorage.setItem(KEY, String(Date.now() + DAYS * 86400000)) } catch { /* private mode: it will simply ask again */ } }
const DAY_KEY = 'galla_review_asked_on'
const today = () => new Date().toLocaleDateString('en-CA')   // yyyy-mm-dd in the person's own time zone
const askedToday = () => { try { return localStorage.getItem(DAY_KEY) === today() } catch { return false } }
const markAsked = () => { try { localStorage.setItem(DAY_KEY, today()) } catch { /* private mode: it may ask again, which is harmless */ } }
const CATEGORIES = ['GENERAL', 'BILLING', 'MENU', 'PRINTING', 'DELIVERY', 'PERFORMANCE', 'TRIAL', 'OTHER']

/** A pop-up asking the owner how Galla is working. It comes at the trial moments the server picks ("Not now" snoozes 3 days) and, until the restaurant has sent any feedback, once a day: closing it brings it back the next day. Never blocks the app. */
export default function FeedbackPrompt() {
  const [ctx, setCtx] = useState<string | null>(null); const [rating, setRating] = useState(0); const [done, setDone] = useState(false); const [error, setError] = useState<string | null>(null); const [daily, setDaily] = useState(false)
  useEffect(() => {
    if (snoozed()) return
    let live = true
    api<{ show: boolean; context: string }>('/feedback/prompt').then(async (p) => {
      if (!live) return
      if (p?.show) { setCtx(p.context || 'MANUAL'); return }
      if (askedToday()) return
      const st = await api<{ given?: boolean; ask?: boolean }>('/feedback/status')
      if (live && st?.given === false && st.ask === true) { markAsked(); setDaily(true); setCtx('MANUAL') }
    }).catch(() => undefined)
    return () => { live = false }
  }, [])
  if (ctx === null) return null
  if (done) return <div role="status" className="banner info">Thank you for your feedback! <button className="link" onClick={() => setCtx(null)}>Close</button></div>
  async function send(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!rating) { setError('Please choose a rating from 1 to 5.'); return }
    const f = new FormData(e.currentTarget)
    try { await api('/feedback', { method: 'POST', body: JSON.stringify({ rating, category: f.get('category'), message: f.get('message') || undefined, context: ctx, allowPublic: f.get('allowPublic') === 'on' }) }); setDone(true) } catch { setError('Could not send. Please try again.') }
  }
  const card = (
    <div role="dialog" aria-modal="true" aria-label="How is Galla working for you?" className="fb-sheet stack feedback">
      <h3>How is Galla working for you?</h3>
      <form className="stack" onSubmit={send}>
        {error && <div role="alert" className="alert">{error}</div>}
        <div role="radiogroup" aria-label="Rating" className="inline">{[1, 2, 3, 4, 5].map((n) => <button type="button" key={n} role="radio" aria-checked={rating === n} aria-label={`${n} out of 5`} className={'btn' + (rating === n ? ' primary' : '')} onClick={() => setRating(n)}>{n}</button>)}</div>
        <label>About<select name="category" defaultValue="GENERAL">{CATEGORIES.map((c) => <option key={c} value={c}>{c[0] + c.slice(1).toLowerCase()}</option>)}</select></label>
        <label>Anything to add? (optional)<textarea name="message" rows={2} maxLength={2000} /></label>
        <label className="row"><input type="checkbox" name="allowPublic" />You may show my words and my restaurant's name on the Galla home page (only after the Galla team approves them)</label>
        <div className="inline"><button className="btn primary">Send feedback</button><button type="button" className="btn" onClick={() => { if (!daily) snooze(); setCtx(null) }}>{daily ? 'Remind me tomorrow' : 'Not now'}</button></div>
      </form></div>)
  return createPortal(<div className="fb-backdrop no-print">{card}</div>, document.body)
}

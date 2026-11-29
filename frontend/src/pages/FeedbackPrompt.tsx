import { useEffect, useState } from 'react'
import { api } from '../lib/api'

const KEY = 'galla_feedback_snooze_until'
const DAYS = 3
const snoozed = () => { try { return Date.now() < Number(localStorage.getItem(KEY) ?? 0) } catch { return false } }
const snooze = () => { try { localStorage.setItem(KEY, String(Date.now() + DAYS * 86400000)) } catch { /* private mode: it will simply ask again */ } }
const CATEGORIES = ['GENERAL', 'BILLING', 'MENU', 'PRINTING', 'DELIVERY', 'PERFORMANCE', 'TRIAL', 'OTHER']

/** Asks the owner how it is going when the server says it is time; "Not now" snoozes for 3 days. Never blocks the app. */
export default function FeedbackPrompt() {
  const [ctx, setCtx] = useState<string | null>(null); const [rating, setRating] = useState(0); const [done, setDone] = useState(false); const [error, setError] = useState<string | null>(null)
  useEffect(() => { if (snoozed()) return; api<{ show: boolean; context: string }>('/feedback/prompt').then((p) => { if (p?.show) setCtx(p.context || 'MANUAL') }).catch(() => undefined) }, [])
  if (ctx === null) return null
  if (done) return <div role="status" className="banner info">Thank you for your feedback! <button className="link" onClick={() => setCtx(null)}>Close</button></div>
  async function send(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!rating) { setError('Please choose a rating from 1 to 5.'); return }
    const f = new FormData(e.currentTarget)
    try { await api('/feedback', { method: 'POST', body: JSON.stringify({ rating, category: f.get('category'), message: f.get('message') || undefined, context: ctx }) }); setDone(true) } catch { setError('Could not send. Please try again.') }
  }
  return (
    <div role="dialog" aria-modal="false" aria-label="How is Galla working for you?" className="panel stack feedback">
      <h3>How is Galla working for you?</h3>
      <form className="stack" onSubmit={send}>
        {error && <div role="alert" className="alert">{error}</div>}
        <div role="radiogroup" aria-label="Rating" className="inline">{[1, 2, 3, 4, 5].map((n) => <button type="button" key={n} role="radio" aria-checked={rating === n} aria-label={`${n} out of 5`} className={'btn' + (rating === n ? ' primary' : '')} onClick={() => setRating(n)}>{n}</button>)}</div>
        <label>About<select name="category" defaultValue="GENERAL">{CATEGORIES.map((c) => <option key={c} value={c}>{c[0] + c.slice(1).toLowerCase()}</option>)}</select></label>
        <label>Anything to add? (optional)<textarea name="message" rows={2} maxLength={2000} /></label>
        <div className="inline"><button className="btn primary">Send feedback</button><button type="button" className="btn" onClick={() => { snooze(); setCtx(null) }}>Not now</button></div>
      </form></div>)
}

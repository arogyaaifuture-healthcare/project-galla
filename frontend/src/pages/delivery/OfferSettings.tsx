import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import type { OfferSettings } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** Owner's switch for "ask the rider first": a ready delivery is offered to one free rider, who accepts or declines, otherwise it moves to the next. Off by default. */
export default function OfferSettingsCard({ outletId, canEdit }: { outletId: string; canEdit: boolean }) {
  const [cur, setCur] = useState<OfferSettings | null>(null); const [enabled, setEnabled] = useState(false); const [seconds, setSeconds] = useState('60')
  const [busy, setBusy] = useState(false); const [error, setError] = useState<string | null>(null); const [saved, setSaved] = useState(false)
  useEffect(() => {
    let live = true
    api<OfferSettings>(`/outlets/${outletId}/rider-offers`).then((s) => { if (live && s && typeof s.enabled === 'boolean') { setCur(s); setEnabled(s.enabled); setSeconds(String(s.seconds)) } }).catch(() => undefined)
    return () => { live = false }
  }, [outletId])
  if (!cur) return null
  const n = Number(seconds); const valid = Number.isInteger(n) && n >= 15 && n <= 300
  async function save() {
    setBusy(true); setError(null); setSaved(false)
    try { const s = await api<OfferSettings>(`/outlets/${outletId}/rider-offers`, { method: 'PUT', body: JSON.stringify({ enabled, seconds: n }) }); setCur(s); setSaved(true) } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  return (
    <div className="panel stack" aria-label="Rider offers">
      <strong>Ask the rider first</strong>
      <p className="muted">When on, a ready delivery is offered to one free rider at a time. They hear an alert and press Accept or Decline. If they decline or do not answer in time, it goes to the next free rider. You can always choose a rider yourself. Riders need their own login to get offers.</p>
      <label className="row"><input type="checkbox" checked={enabled} disabled={!canEdit} onChange={(e) => setEnabled(e.target.checked)} /> Offer deliveries to riders</label>
      <label>Seconds to answer<input type="number" min={15} max={300} value={seconds} disabled={!canEdit || !enabled} onChange={(e) => setSeconds(e.target.value)} /></label>
      {!valid && enabled && <p role="alert" className="alert">Use a number from 15 to 300 seconds.</p>}
      {error && <p role="alert" className="alert">{error}</p>}
      {saved && <p role="status" className="ok">Saved.</p>}
      {canEdit ? <div><button className="btn primary" disabled={busy || !valid || (cur.enabled === enabled && cur.seconds === n)} onClick={() => void save()}>Save</button></div> : <p className="muted">Only the owner can change this.</p>}
    </div>
  )
}

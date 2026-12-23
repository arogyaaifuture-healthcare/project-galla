import { pollEvery } from '../../lib/poll'
import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import RiderWhere from './RiderWhere'
import { STATUS_LABEL, trackLink, type Delivery, type Rider } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
const time = (iso: string) => new Date(iso).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' })

export default function BoardTab({ outletId, canOverride }: { outletId: string; canOverride: boolean }) {
  const [scope, setScope] = useState<'active' | 'recent'>('active'); const [rows, setRows] = useState<Delivery[]>([]); const [riders, setRiders] = useState<Rider[]>([])
  const [pick, setPick] = useState<Record<string, string>>({}); const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false); const [copied, setCopied] = useState<string | null>(null)
  const load = useCallback(async () => {
    try { setRows(await api<Delivery[]>(`/deliveries?outletId=${outletId}&scope=${scope}`)); setRiders(await api<Rider[]>('/riders?outletId=' + outletId)); setError(null) } catch (e) { setError(msg(e)) }
  }, [outletId, scope])
  useEffect(() => { void load(); return pollEvery(() => void load(), 15000) }, [load])
  async function act(path: string, body: object) { setBusy(true); setError(null); try { await api(path, { method: 'POST', body: JSON.stringify(body) }); await load() } catch (e) { setError(msg(e)) } finally { setBusy(false) } }
  const move = (d: Delivery, to: string, ask?: string) => { let note: string | undefined; if (ask) { const n = window.prompt(ask); if (!n || !n.trim()) return; note = n.trim() } void act(`/deliveries/${d.id}/status`, { to, note }) }
  async function copy(d: Delivery) { try { await navigator.clipboard.writeText(trackLink(d.trackingToken)); setCopied(d.id) } catch { window.prompt('Copy this tracking link', trackLink(d.trackingToken)) } }
  function override(d: Delivery) {
    const c = window.prompt('Delivery charge for this order (₹). Enter 0 to waive. Leave empty to go back to the normal rules.'); if (c === null) return
    const reason = window.prompt('Reason (at least 5 characters)'); if (!reason || reason.trim().length < 5) return
    void act(`/deliveries/${d.id}/charge-override`, { charge: c.trim() === '' ? null : c.trim(), reason: reason.trim() })
  }
  const free = riders.filter((r) => r.active && r.status === 'AVAILABLE')
  return (
    <section className="stack" aria-label="Delivery board">
      {error && <div role="alert" className="alert">{error}</div>}
      <div className="seg" role="group" aria-label="Show"><button className={scope === 'active' ? 'on' : ''} aria-pressed={scope === 'active'} onClick={() => setScope('active')}>On now</button><button className={scope === 'recent' ? 'on' : ''} aria-pressed={scope === 'recent'} onClick={() => setScope('recent')}>Last 24 hours</button></div>
      {rows.length === 0 ? <p className="muted">{scope === 'active' ? 'No deliveries on now. Add an address to a delivery order in Billing and it appears here.' : 'Nothing finished in the last 24 hours.'}</p> : (
        <ul className="plain stack">{rows.map((d) => (
          <li key={d.id} className="panel stack">
            <div className="row wrap between"><span><strong>Order #{d.orderNo}</strong> · {d.customerName} · <a href={`tel:${d.customerPhone}`}>{d.customerPhone}</a>{d.partnerOrder ? ` · ${d.partnerName ?? 'Partner'}${d.externalRef ? ' ' + d.externalRef : ''}` : ''}</span><em>{STATUS_LABEL[d.status] ?? d.status}</em></div>
            <div>{d.addressText}{d.distanceKm ? ` · ${d.distanceKm} km` : ''}{d.chargeOverride ? ` · charge set to ${rupees(d.chargeOverride)}` : ''}{d.riderName ? ` · Rider ${d.riderName}${d.riderType === 'PARTNER' ? ' (partner: no live location)' : ''}` : ''}{d.etaMinutes != null && d.status === 'PICKED_UP' ? ` · about ${d.etaMinutes} min` : ''}</div>
            {['ASSIGNED', 'PICKED_UP'].includes(d.status) && d.riderType !== 'PARTNER' && <RiderWhere deliveryId={d.id} />}
            {['ASSIGNED', 'PICKED_UP'].includes(d.status) && d.riderType === 'PARTNER' && <p className="muted">This is a partner rider, so there is no live location. Staff move the delivery along.</p>}
            <div className="muted">{d.timeline.map((t) => `${STATUS_LABEL[t.status] ?? t.status} ${time(t.at)}${t.note ? ' (' + t.note + ')' : ''}`).join(' → ')}</div>
            <div className="row wrap">
              {d.status === 'PLACED' && <button className="btn primary" disabled={busy} onClick={() => move(d, 'PREPARING')}>Start preparing</button>}
              {d.status === 'PREPARING' && <button className="btn primary" disabled={busy} onClick={() => move(d, 'READY')}>Ready</button>}
              {d.status === 'READY' && (<><label>Rider<select value={pick[d.id] ?? ''} onChange={(e) => setPick({ ...pick, [d.id]: e.target.value })}><option value="">Choose…</option>{free.map((r) => <option key={r.id} value={r.id}>{r.name}{r.riderType === 'PARTNER' ? ` (${r.partnerName})` : ''}</option>)}</select></label>
                <button className="btn primary" disabled={busy || !pick[d.id]} onClick={() => void act(`/deliveries/${d.id}/assign`, { riderId: pick[d.id] })}>Assign</button>{free.length === 0 && <span className="muted">No rider is free.</span>}</>)}
              {d.status === 'ASSIGNED' && (<><button className="btn primary" disabled={busy} onClick={() => move(d, 'PICKED_UP')}>Picked up</button><button className="btn" disabled={busy} onClick={() => move(d, 'READY')}>Take rider off</button></>)}
              {d.status === 'PICKED_UP' && (<><button className="btn primary" disabled={busy} onClick={() => move(d, 'DELIVERED')}>Delivered</button><button className="btn" disabled={busy} onClick={() => move(d, 'FAILED', 'Why could it not be delivered?')}>Could not deliver</button></>)}
              {['PLACED', 'PREPARING', 'READY', 'ASSIGNED'].includes(d.status) && <button className="btn" disabled={busy} onClick={() => move(d, 'CANCELLED', 'Why is this delivery cancelled?')}>Cancel</button>}
              {canOverride && ['PLACED', 'PREPARING', 'READY', 'ASSIGNED', 'PICKED_UP'].includes(d.status) && !d.partnerOrder && <button className="btn" disabled={busy} onClick={() => override(d)}>Set charge</button>}
              <button className="btn" onClick={() => void copy(d)}>{copied === d.id ? 'Link copied' : 'Copy tracking link'}</button>
            </div>
          </li>))}</ul>)}
    </section>
  )
}

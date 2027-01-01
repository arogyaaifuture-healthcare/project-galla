import { useState } from 'react'
import { api, ApiError } from '../../lib/api'
import type { Delivery, Rider } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** Every way staff can move a delivery along (same rules as before): start, ready, assign a rider, picked up, delivered, failed, cancel. */
export default function StatusActions({ d, riders, onDone }: { d: Delivery; riders: Rider[]; onDone: () => Promise<void> | void }) {
  const [pick, setPick] = useState(''); const [busy, setBusy] = useState(false); const [error, setError] = useState<string | null>(null)
  const free = riders.filter((r) => r.active && r.status === 'AVAILABLE')
  async function act(path: string, body: object) { setBusy(true); setError(null); try { await api(path, { method: 'POST', body: JSON.stringify(body) }); await onDone() } catch (e) { setError(msg(e)) } finally { setBusy(false) } }
  const move = (to: string, ask?: string) => { let note: string | undefined; if (ask) { const n = window.prompt(ask); if (!n || !n.trim()) return; note = n.trim() } void act(`/deliveries/${d.id}/status`, { to, note }) }
  const finished = ['DELIVERED', 'CANCELLED', 'FAILED'].includes(d.status)
  return (
    <div className="stack" aria-label="Update status">
      {error && <div role="alert" className="alert">{error}</div>}
      {finished && <p className="muted">This delivery is finished. Nothing more to update.</p>}
      <div className="row wrap">
        {d.status === 'PLACED' && <button className="btn primary" disabled={busy} onClick={() => move('PREPARING')}>Start preparing</button>}
        {d.status === 'PREPARING' && <button className="btn primary" disabled={busy} onClick={() => move('READY')}>Ready</button>}
        {d.status === 'READY' && (<>
          <label>Rider<select value={pick} onChange={(e) => setPick(e.target.value)}><option value="">Choose…</option>{free.map((r) => <option key={r.id} value={r.id}>{r.name}{r.riderType === 'PARTNER' ? ` (${r.partnerName ?? 'partner'})` : ''}</option>)}</select></label>
          <button className="btn primary" disabled={busy || !pick} onClick={() => void act(`/deliveries/${d.id}/assign`, { riderId: pick })}>Assign</button>
          {free.length === 0 && <span className="muted">No rider is free.</span>}</>)}
        {d.status === 'ASSIGNED' && (<><button className="btn primary" disabled={busy} onClick={() => move('PICKED_UP')}>Picked up</button><button className="btn" disabled={busy} onClick={() => move('READY')}>Take rider off</button></>)}
        {d.status === 'PICKED_UP' && (<><button className="btn primary" disabled={busy} onClick={() => move('DELIVERED')}>Delivered</button><button className="btn" disabled={busy} onClick={() => move('FAILED', 'Why could it not be delivered?')}>Could not deliver</button></>)}
        {['PLACED', 'PREPARING', 'READY', 'ASSIGNED'].includes(d.status) && <button className="btn" disabled={busy} onClick={() => move('CANCELLED', 'Why is this delivery cancelled?')}>Cancel</button>}
      </div>
    </div>
  )
}

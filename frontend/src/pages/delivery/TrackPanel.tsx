import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import { waMeUrl } from '../../lib/whatsapp'
import LiveMap from './LiveMap'
import { mapsLink, STATUS_LABEL, trackLink, type Delivery } from './types'

type Place = { location: { latitude: number; longitude: number; at: string } | null; riderName: string | null; riderHasLogin?: boolean }
const km = (a: { lat: number; lng: number }, b: { lat: number; lng: number }) => { const r = Math.PI / 180; const x = Math.sin((b.lat - a.lat) * r / 2) ** 2 + Math.cos(a.lat * r) * Math.cos(b.lat * r) * Math.sin((b.lng - a.lng) * r / 2) ** 2; return 12742 * Math.asin(Math.sqrt(x)) }
const ago = (iso: string) => { const m = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 60000)); return m < 1 ? 'just now' : `${m} min ago` }
const ACTIVE = ['ASSIGNED', 'PICKED_UP']

/** The right-hand Track Order panel: rider, ETA, live map (refreshed every 10 seconds), progress steps, Call Rider and Share Location. */
export default function TrackPanel({ d, riderPhone }: { d: Delivery; riderPhone: string | null }) {
  const [p, setP] = useState<Place | null>(null); const [failed, setFailed] = useState(false); const [shared, setShared] = useState<string | null>(null)
  const dest = d.destLat != null && d.destLng != null ? { lat: Number(d.destLat), lng: Number(d.destLng) } : null
  const partner = d.riderType === 'PARTNER'; const watching = ACTIVE.includes(d.status) && !partner
  useEffect(() => {
    setP(null); setFailed(false)
    if (!watching) return
    let live = true
    const load = () => api<Place>(`/deliveries/${d.id}/rider-location`).then((x) => { if (live) { setP(x); setFailed(false) } }).catch(() => { if (live) setFailed(true) })
    void load(); const t = setInterval(() => void load(), 10000)
    return () => { live = false; clearInterval(t) }
  }, [d.id, watching])
  const stale = p?.location ? Date.now() - new Date(p.location.at).getTime() > 5 * 60000 : false
  const prepared = ['READY', 'ASSIGNED', 'PICKED_UP', 'DELIVERED'].includes(d.status); const out = ['PICKED_UP', 'DELIVERED'].includes(d.status); const done = d.status === 'DELIVERED'
  const steps: [string, boolean][] = [['Order Prepared', prepared], ['Out for Delivery', out], ['Delivered', done]]
  async function share() {
    const link = trackLink(d.trackingToken)
    try { if (navigator.share) { await navigator.share({ title: `Order #${d.orderNo}`, url: link }); return } await navigator.clipboard.writeText(link); setShared('Tracking link copied') } catch { window.prompt('Copy this tracking link', link) }
  }
  const chatTo = riderPhone ? (() => { const x = riderPhone.replace(/\D/g, ''); return x.length === 10 ? '91' + x : x })() : null
  const chatUrl = chatTo ? waMeUrl(chatTo, `Hi ${d.riderName ?? ''}, about order #${d.orderNo} for ${d.customerName} (${d.addressText}).`.replace('Hi ,', 'Hi,')) : null
  return (
    <div className="dl-track" aria-label={`Tracking order ${d.orderNo}`}>
      <div className="dl-track-head"><h3>Track Order <span>#{d.orderNo}</span></h3>{watching && p?.location && !stale && <span className="dl-live">● Live</span>}</div>
      <div className="dl-track-rider">
        <span className="dl-avatar" aria-hidden="true">🧑‍🚀</span>
        <div><div>{d.riderName ? <>Rider: <strong>{d.riderName}</strong></> : <span className="muted">No rider yet</span>}</div>{riderPhone && <a href={`tel:${riderPhone}`}>📞 {riderPhone}</a>}</div>
        <div className="dl-eta"><span aria-hidden="true">🕒</span><div><small>ETA</small><strong>{d.etaMinutes != null && d.status === 'PICKED_UP' ? `${d.etaMinutes} min` : '—'}</strong></div></div>
      </div>
      <div className="dl-track-map">
        {partner && <p className="muted">This is a partner rider, so there is no live location. Staff move the delivery along.</p>}
        {!partner && !watching && <p className="muted">{STATUS_LABEL[d.status] ?? d.status}. The live map starts when a rider is assigned.</p>}
        {failed && <p role="alert" className="alert">Could not load the location. Trying again…</p>}
        {watching && !p && !failed && <p role="status" className="muted">Loading…</p>}
        {p && !p.location && p.riderHasLogin === false && <p className="muted">{p.riderName ?? 'This rider'} has no login linked, so no location can be shared. Go to Riders, edit the rider and pick their staff login (Rider role).</p>}
        {p && !p.location && p.riderHasLogin !== false && <p className="muted">No location yet. Ask {p.riderName ?? 'the rider'} to sign in on their own phone, open My deliveries and tap Start sharing location. The page must stay open.</p>}
        {p?.location && <>
          <LiveMap rider={{ lat: p.location.latitude, lng: p.location.longitude }} dest={dest} />
          <p className="muted">{p.riderName ?? 'Rider'} was last seen <strong>{ago(p.location.at)}</strong>{stale && <span className="tag warn"> may be out of date</span>}.{dest && <> About <strong>{km({ lat: p.location.latitude, lng: p.location.longitude }, dest).toFixed(1)} km</strong> from the customer (straight line).</>}</p></>}
        {!watching && dest && d.status !== 'DELIVERED' && d.status !== 'CANCELLED' && d.status !== 'FAILED' && <a className="btn small" href={mapsLink(d.destLat, d.destLng, d.addressText)} target="_blank" rel="noreferrer">Open destination in Maps</a>}
      </div>
      <ol className="dl-steps" aria-label="Progress">{steps.map(([t, on]) => <li key={t} className={on ? 'on' : ''}><span aria-hidden="true">{on ? '✔' : ''}</span>{t}</li>)}</ol>
      {shared && <p role="status" className="ok">{shared}</p>}
      <div className="dl-track-btns">
        {riderPhone ? <a className="btn" href={`tel:${riderPhone}`}>📞 Call Rider</a> : <button type="button" className="btn" disabled>📞 Call Rider</button>}
        {chatUrl ? <a className="btn" href={chatUrl} target="_blank" rel="noreferrer">💬 Chat</a> : <button type="button" className="btn" disabled title="No rider yet">💬 Chat</button>}
        <button type="button" className="btn primary" onClick={() => void share()}>➤ Share Location</button>
      </div>
    </div>
  )
}

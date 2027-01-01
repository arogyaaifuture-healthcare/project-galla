import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import RiderMap from '../../components/RiderMap'
import { mapsLink, STATUS_LABEL, type Delivery } from './types'

type Place = { location: { latitude: number; longitude: number; at: string } | null; riderName: string | null; riderHasLogin?: boolean }
const ago = (iso: string) => { const m = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 60000)); return m < 1 ? 'just now' : `${m} min ago` }

/** Track Order pop-up: the rider's last shared position on a map, refreshed every 10 seconds while it is open. */
export default function TrackModal({ d }: { d: Delivery }) {
  const [p, setP] = useState<Place | null>(null); const [failed, setFailed] = useState(false)
  const partner = d.riderType === 'PARTNER'
  useEffect(() => {
    if (partner) return
    let live = true
    const load = () => api<Place>(`/deliveries/${d.id}/rider-location`).then((x) => { if (live) { setP(x); setFailed(false) } }).catch(() => { if (live) setFailed(true) })
    void load(); const t = setInterval(() => void load(), 10000)
    return () => { live = false; clearInterval(t) }
  }, [d.id, partner])
  const stale = p?.location ? Date.now() - new Date(p.location.at).getTime() > 5 * 60000 : false
  return (
    <div className="stack dl-track">
      <p><strong>{STATUS_LABEL[d.status] ?? d.status}</strong>{d.riderName ? ` · Rider ${d.riderName}` : ''}{d.etaMinutes != null && d.status === 'PICKED_UP' ? ` · about ${d.etaMinutes} min away` : ''}</p>
      <p className="muted">{d.customerName} · {d.addressText}</p>
      {partner && <p className="muted">This is a partner rider, so there is no live location. Staff move the delivery along.</p>}
      {failed && <p role="alert" className="alert">Could not load the location. Trying again…</p>}
      {!partner && !p && !failed && <p role="status" className="muted">Loading…</p>}
      {p && !p.location && p.riderHasLogin === false && <p className="muted">{p.riderName ?? 'This rider'} has no login linked, so no location can be shared. Go to Riders, edit the rider and pick their staff login (Rider role).</p>}
      {p && !p.location && p.riderHasLogin !== false && <p className="muted">No location yet. Ask {p.riderName ?? 'the rider'} to sign in on their own phone, open My deliveries and tap Start sharing location. The page must stay open.</p>}
      {p?.location && <>
        <p>{p.riderName ?? 'Rider'} was last seen <strong>{ago(p.location.at)}</strong>{stale && <span className="tag warn"> may be out of date</span>}. Updates every 10 seconds.</p>
        <RiderMap lat={p.location.latitude} lng={p.location.longitude} title="Rider position" /></>}
      <div className="row wrap">
        <a className="btn" href={`tel:${d.customerPhone}`}>Call customer</a>
        <a className="btn" href={mapsLink(d.destLat, d.destLng, d.addressText)} target="_blank" rel="noreferrer">Open destination in Maps</a>
      </div>
    </div>
  )
}

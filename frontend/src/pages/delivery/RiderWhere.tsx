import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import RiderMap from '../../components/RiderMap'

type Place = { location: { latitude: number; longitude: number; at: string } | null; riderName: string | null; riderHasLogin?: boolean }
const ago = (iso: string) => { const m = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 60000)); return m < 1 ? 'just now' : `${m} min ago` }

/** For staff: where the rider last shared their location. Looks only while opened, and refreshes every 15 seconds. */
export default function RiderWhere({ deliveryId }: { deliveryId: string }) {
  const [open, setOpen] = useState(false); const [p, setP] = useState<Place | null>(null); const [failed, setFailed] = useState(false)
  useEffect(() => {
    if (!open) return
    let live = true
    const load = () => api<Place>(`/deliveries/${deliveryId}/rider-location`).then((x) => { if (live) { setP(x); setFailed(false) } }).catch(() => { if (live) setFailed(true) })
    void load(); const t = setInterval(() => void load(), 15000)
    return () => { live = false; clearInterval(t) }
  }, [open, deliveryId])
  const stale = p?.location ? Date.now() - new Date(p.location.at).getTime() > 5 * 60000 : false
  return (
    <details onToggle={(e) => setOpen((e.currentTarget as HTMLDetailsElement).open)}>
      <summary>Where is the rider?</summary>
      <div className="stack">
        {failed && <p role="alert" className="alert">Could not load the location. Trying again…</p>}
        {!p && !failed && <p role="status" className="muted">Loading…</p>}
        {p && !p.location && p.riderHasLogin === false && <p className="muted">{p.riderName ?? 'This rider'} has no login linked, so no location can be shared. Go to Riders, edit the rider and pick their staff login (Rider role).</p>}
        {p && !p.location && p.riderHasLogin !== false && <p className="muted">No location yet. Ask {p.riderName ?? 'the rider'} to sign in on their own phone, open My deliveries and tap Start sharing location. The page must stay open.</p>}
        {p?.location && <>
          <p>{p.riderName ?? 'Rider'} was last seen <strong>{ago(p.location.at)}</strong>{stale && <span className="tag warn"> may be out of date</span>}. <a href={`https://www.google.com/maps/search/?api=1&query=${p.location.latitude},${p.location.longitude}`} target="_blank" rel="noreferrer">Open in Google Maps</a></p>
          <RiderMap lat={p.location.latitude} lng={p.location.longitude} title="Rider position" /></>}
      </div>
    </details>
  )
}

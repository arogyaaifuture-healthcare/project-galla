import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { mapsLink, STATUS_LABEL, type RiderJob } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** A rider's phone: their deliveries, call and navigate buttons, status buttons and live location while the page is open. */
export default function RiderPage() {
  const [jobs, setJobs] = useState<RiderJob[] | null>(null); const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [sharing, setSharing] = useState(false); const [sent, setSent] = useState<{ at: number; saved: number; dropped: number } | null>(null); const [geoMsg, setGeoMsg] = useState<string | null>(null)
  const [perm, setPerm] = useState<string>('unknown')
  const watch = useRef<number | null>(null); const lock = useRef<{ release: () => Promise<void> } | null>(null); const last = useRef(0); const jobsRef = useRef<RiderJob[]>([])
  const load = useCallback(async () => { try { const j = await api<RiderJob[]>('/rider/deliveries'); setJobs(j); jobsRef.current = j; setError(null) } catch (e) { setError(msg(e)) } }, [])
  useEffect(() => { void load(); const t = setInterval(() => void load(), 20000); return () => clearInterval(t) }, [load])

  const stop = useCallback(() => {
    if (watch.current != null) { navigator.geolocation.clearWatch(watch.current); watch.current = null }
    void lock.current?.release().catch(() => undefined); lock.current = null; setSharing(false); setSent(null)
  }, [])
  useEffect(() => stop, [stop])
  useEffect(() => {
    let live = true
    try { void navigator.permissions?.query({ name: 'geolocation' as PermissionName }).then((r) => { if (!live) return; setPerm(r.state); r.onchange = () => setPerm(r.state) }).catch(() => undefined) } catch { /* older browsers */ }
    return () => { live = false }
  }, [])
  const liveJobs = (jobs ?? []).filter((j) => j.status === 'ASSIGNED' || j.status === 'PICKED_UP').length

  async function start() {
    if (!('geolocation' in navigator)) { setGeoMsg('This phone cannot share its location in the browser.'); return }
    setGeoMsg(null)
    try { const wl = (navigator as unknown as { wakeLock?: { request: (t: string) => Promise<{ release: () => Promise<void> }> } }).wakeLock; if (wl) lock.current = await wl.request('screen') } catch { /* the screen may sleep; the banner explains */ }
    watch.current = navigator.geolocation.watchPosition((p) => {
      const now = Date.now(); if (now - last.current < 5000) return
      const live = jobsRef.current.filter((j) => j.status === 'ASSIGNED' || j.status === 'PICKED_UP'); if (live.length === 0) return
      last.current = now
      const point = { latitude: p.coords.latitude, longitude: p.coords.longitude, accuracyM: p.coords.accuracy, speedMps: p.coords.speed ?? undefined, headingDeg: p.coords.heading != null && !Number.isNaN(p.coords.heading) ? p.coords.heading : undefined, recordedAt: new Date(Math.min(Date.now(), Math.max(p.timestamp, Date.now() - 60000))).toISOString() }
      for (const j of live) void api<{ saved: number; dropped: number }>('/rider/location', { method: 'POST', body: JSON.stringify({ deliveryId: j.id, points: [point] }) })
        .then((r) => { setSent({ at: Date.now(), saved: r.saved, dropped: r.dropped }); setGeoMsg(r.saved === 0 && r.dropped > 0 ? 'Your GPS signal is weak, so the position was not saved. Step outside or near a window.' : null) })
        .catch((e) => setGeoMsg(msg(e)))
    }, (e) => { setGeoMsg(e.code === 1 ? 'Location is blocked. Allow location for this site in the browser settings.' : 'Cannot find your location right now.'); stop() }, { enableHighAccuracy: true, maximumAge: 5000, timeout: 20000 })
    setSharing(true)
  }
  async function move(j: RiderJob, to: string) {
    let note: string | undefined
    if (to === 'FAILED') { const n = window.prompt('Why could it not be delivered?'); if (!n || !n.trim()) return; note = n.trim() }
    setBusy(true); setError(null)
    try { await api(`/rider/deliveries/${j.id}/status`, { method: 'POST', body: JSON.stringify({ to, note }) }); await load() } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  return (
    <div className="workspace-page">
      <h2>My deliveries</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      <div className="panel stack">
        {sharing ? <><p role="status" className="ok">Sharing your location. Keep this screen open while delivering.{sent && sent.saved > 0 ? ` Last sent ${Math.max(0, Math.round((Date.now() - sent.at) / 1000))} s ago.` : ' Waiting for the first position…'}</p><button className="btn" onClick={stop}>Stop sharing</button></>
          : <><p>Share your location so the customer can see you coming. It works only while this page is open on the screen.</p><button className="btn primary" onClick={() => void start()}>Start sharing location</button></>}
        {geoMsg && <p role="alert" className="alert">{geoMsg}</p>}
        <ul className="plain muted" aria-label="Location checks" style={{ fontSize: '.85rem' }}>
          <li>{window.isSecureContext ? '✓ Secure connection' : '✗ This page is not on a secure (https) address, so the phone will not share location'}</li>
          <li>{perm === 'granted' ? '✓ Location allowed for this site' : perm === 'denied' ? '✗ Location is blocked for this site. Open the browser menu → Site settings → Location → Allow' : 'Location permission: the phone will ask when you tap Start sharing'}</li>
          <li>{jobs === null ? 'Checking your deliveries…' : liveJobs > 0 ? `✓ ${liveJobs} ${liveJobs === 1 ? 'delivery' : 'deliveries'} ready to share for` : '✗ No delivery is Assigned or Picked up right now. Your location is sent only for those.'}</li>
        </ul>
      </div>
      {jobs === null ? <p role="status">Loading…</p> : jobs.length === 0 ? <p className="muted">No delivery is assigned to you right now.</p> : (
        <ul className="plain stack">{jobs.map((j) => (
          <li key={j.id} className="panel stack">
            <div className="row between"><strong>Order #{j.orderNo}</strong><em>{STATUS_LABEL[j.status] ?? j.status}</em></div>
            <div>{j.customerName} · {j.addressText}{j.distanceKm ? ` · ${j.distanceKm} km` : ''}</div>
            {Number(j.cashToCollect) > 0 && <div><strong>Collect {rupees(j.cashToCollect)}</strong> if the customer has not paid.</div>}
            <div className="row wrap"><a className="btn" href={`tel:${j.customerPhone}`}>Call {j.customerPhone}</a><a className="btn" href={mapsLink(j.destLat, j.destLng, j.addressText)} target="_blank" rel="noreferrer">Open in Maps</a>
              {j.status === 'ASSIGNED' && <button className="btn primary" disabled={busy} onClick={() => void move(j, 'PICKED_UP')}>I picked it up</button>}
              {j.status === 'PICKED_UP' && <><button className="btn primary" disabled={busy} onClick={() => void move(j, 'DELIVERED')}>Delivered</button><button className="btn" disabled={busy} onClick={() => void move(j, 'FAILED')}>Could not deliver</button></>}</div>
          </li>))}</ul>)}
    </div>
  )
}

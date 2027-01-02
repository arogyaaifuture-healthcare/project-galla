import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import './delivery.css'
import { chime, enableSound, soundRunning } from '../kitchen/sound'
import { mapsLink, STATUS_LABEL, type RiderJob, type RiderOffer, type RiderSummary } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** A rider's phone: their deliveries, call and navigate buttons, status buttons and live location while the page is open. */
export default function RiderPage() {
  const [jobs, setJobs] = useState<RiderJob[] | null>(null); const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [sharing, setSharing] = useState(false); const [sent, setSent] = useState<{ at: number; saved: number; dropped: number } | null>(null); const [geoMsg, setGeoMsg] = useState<string | null>(null)
  const [perm, setPerm] = useState<string>('unknown')
  const [summary, setSummary] = useState<RiderSummary | null>(null); const [offers, setOffers] = useState<RiderOffer[]>([])
  const [tick, setTick] = useState(0); const [loadedAt, setLoadedAt] = useState(() => Date.now()); const [soundOn, setSoundOn] = useState(false); const rung = useRef('')
  const watch = useRef<number | null>(null); const lock = useRef<{ release: () => Promise<void> } | null>(null); const last = useRef(0); const jobsRef = useRef<RiderJob[]>([])
  const load = useCallback(async () => { try { const j = await api<RiderJob[]>('/rider/deliveries'); setJobs(j); jobsRef.current = j; setError(null) } catch (e) { setError(msg(e)) } }, [])
  useEffect(() => { void load(); const t = setInterval(() => void load(), 20000); return () => clearInterval(t) }, [load])
  // offers and today's numbers are polled faster; a failure here never hides the deliveries below
  const loadExtras = useCallback(async () => {
    try { const [o, sm] = await Promise.all([api<RiderOffer[]>('/rider/offers'), api<RiderSummary>('/rider/summary')]); setOffers(Array.isArray(o) ? o : []); setSummary(sm && typeof sm.name === 'string' ? sm : null); setLoadedAt(Date.now()) } catch { /* try again on the next round */ }
  }, [])
  useEffect(() => { void loadExtras(); const t = setInterval(() => { if (document.visibilityState !== 'hidden') void loadExtras() }, 5000); return () => clearInterval(t) }, [loadExtras])
  useEffect(() => { if (offers.length === 0) return; const t = setInterval(() => setTick((n) => n + 1), 1000); return () => clearInterval(t) }, [offers.length])
  // ring (and buzz) for each new offer, and again every 6 seconds while one is waiting
  useEffect(() => {
    if (offers.length === 0) { rung.current = ''; return }
    const ring = () => { if (soundOn) chime('offer'); try { navigator.vibrate?.([300, 150, 300]) } catch { /* not supported */ } }
    const key = offers.map((o) => o.deliveryId).join(',')
    if (rung.current !== key) { rung.current = key; ring() }
    const t = setInterval(ring, 6000); return () => clearInterval(t)
  }, [offers, soundOn])
  const left = (o: RiderOffer) => { void tick; return Math.max(0, o.secondsLeft - Math.floor((Date.now() - loadedAt) / 1000)) }
  async function answer(o: RiderOffer, what: 'accept' | 'decline') {
    setBusy(true); setError(null)
    let failed: string | null = null
    try { await api(`/rider/offers/${o.deliveryId}/${what}`, { method: 'POST', body: '{}' }) } catch (e) { failed = msg(e) }
    await Promise.all([load(), loadExtras()]); setBusy(false)
    if (failed) setError(failed)
  }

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
      {offers.length > 0 && (
        <section className="rd-offers" aria-label="New delivery offers">
          {offers.map((o) => { const s = left(o); return (
            <div key={o.deliveryId} className="rd-offer" role="group" aria-label={`Offer for order ${o.orderNo}`}>
              <div className="row between"><strong>🔔 New delivery · Order #{o.orderNo}</strong><span className="rd-count" aria-live="off">{s}s</span></div>
              <div>{o.customerName} · {o.addressText}{o.distanceKm ? ` · ${o.distanceKm} km` : ''}</div>
              {Number(o.cashToCollect) > 0 && <div>Collect {rupees(o.cashToCollect)} if the customer has not paid.</div>}
              <div className="row wrap"><button className="btn primary" disabled={busy || s === 0} onClick={() => void answer(o, 'accept')}>Accept</button><button className="btn" disabled={busy} onClick={() => void answer(o, 'decline')}>Decline</button></div>
              <small className="muted">If you do not answer in time it goes to another rider.</small>
            </div>) })}
        </section>)}
      {!soundOn && <button className="btn rd-sound" onClick={() => { setSoundOn(true); enableSound() }}>🔔 Turn on the alert sound for new deliveries</button>}
      {soundOn && !soundRunning() && <p className="muted">Tap anywhere on the page once if you do not hear the alert.</p>}
      {summary && (
        <section className="rd-stats" aria-label="Your day">
          <div><small>Delivered today</small><strong>{summary.deliveredToday}</strong></div>
          <div><small>On the way now</small><strong>{summary.activeNow}</strong></div>
          <div><small>Avg. time today</small><strong>{summary.avgMinutesToday ? `${summary.avgMinutesToday} min` : '—'}</strong></div>
          <div><small>Rating</small><strong>{summary.rating ? `★ ${summary.rating}` : '—'}</strong>{summary.ratingCount > 0 ? <em>{summary.ratingCount} {summary.ratingCount === 1 ? 'rating' : 'ratings'}</em> : <em>No ratings yet</em>}</div>
          <div><small>All-time deliveries</small><strong>{summary.deliveredTotal}</strong></div>
          {summary.failedToday > 0 && <div><small>Not delivered today</small><strong>{summary.failedToday}</strong></div>}
        </section>)}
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
      <h3 className="rd-h">Current {liveJobs === 1 ? 'order' : 'orders'}</h3>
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

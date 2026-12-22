import { useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'
import RiderMap from '../components/RiderMap'
import RideProgress from '../components/RideProgress'
import { STATUS_LABEL, type Track } from './delivery/types'

const time = (iso: string) => new Date(iso).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' })

/** The page a customer opens from the tracking link. No sign-in; nothing but their own delivery. */
export default function TrackPage({ token }: { token: string }) {
  const [t, setT] = useState<Track | null>(null); const [state, setState] = useState<'loading' | 'ok' | 'gone' | 'error'>('loading')
  useEffect(() => {
    let live = true; let timer: ReturnType<typeof setTimeout>; document.title = 'Track your order'
    async function tick() {
      try { const x = await api<Track>(`/public/track/${encodeURIComponent(token)}`); if (!live) return; setT(x); setState('ok'); if (!['DELIVERED', 'CANCELLED', 'FAILED'].includes(x.status)) timer = setTimeout(() => void tick(), 15000) }
      catch (e) { if (live) setState(e instanceof ApiError && (e.status === 410 || e.status === 404) ? 'gone' : 'error') }
    }
    void tick()
    return () => { live = false; clearTimeout(timer) }
  }, [token])
  if (state === 'loading') return <main className="stage"><p role="status" className="muted">Loading…</p></main>
  if (state === 'gone') return <main className="stage"><section className="panel stack"><h1>This tracking link has expired</h1><p>Please contact the restaurant if you need help with your order.</p></section></main>
  if (state === 'error' || !t) return <main className="stage"><section className="panel stack"><h1>We could not open the tracking page</h1><p role="alert">Check your internet and open the link again.</p></section></main>
  const where = t.riderLocation ? `https://www.google.com/maps/search/?api=1&query=${t.riderLocation.latitude},${t.riderLocation.longitude}` : null
  return (
    <main className="stage">
      <section className="panel stack" aria-label="Delivery status" style={{ maxWidth: 480, margin: '0 auto' }}>
        <h1 style={{ margin: 0 }}>{t.outletName}</h1>
        <p style={{ margin: 0, fontSize: '1.3rem' }}><strong>{STATUS_LABEL[t.status] ?? t.status}</strong></p>
        {t.status === 'PICKED_UP' && <p role="status" style={{ margin: 0 }}>{t.arriving ? 'Your rider is nearby.' : t.etaMinutes != null ? `About ${t.etaMinutes} minute${t.etaMinutes === 1 ? '' : 's'} away.` : 'On the way.'}</p>}
        {t.riderFirstName && <p style={{ margin: 0 }}>Your rider: {t.riderFirstName}</p>}
        {['PICKED_UP', 'DELIVERED'].includes(t.status) && <RideProgress lat={t.riderLocation ? Number(t.riderLocation.latitude) : null} lng={t.riderLocation ? Number(t.riderLocation.longitude) : null} destLat={t.destLat != null ? Number(t.destLat) : null} destLng={t.destLng != null ? Number(t.destLng) : null} arriving={t.arriving} delivered={t.status === 'DELIVERED'} />}
        {where && <p style={{ margin: 0 }}><a href={where} target="_blank" rel="noreferrer">See the rider's last position on a map</a> (updated {time(t.riderLocation!.at)})</p>}
        {t.riderLocation && t.status === 'PICKED_UP' && <RiderMap lat={t.riderLocation.latitude} lng={t.riderLocation.longitude} title="Where your rider is" />}
        <ol aria-label="Progress">{t.timeline.map((e, i) => <li key={i}>{STATUS_LABEL[e.status] ?? e.status} · {time(e.at)}</li>)}</ol>
        {t.outletPhone && <p style={{ margin: 0 }}>Questions? <a href={`tel:${t.outletPhone}`}>Call {t.outletPhone}</a></p>}
      </section>
    </main>
  )
}

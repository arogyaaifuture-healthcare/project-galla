import { useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../../lib/api'
import PlaceSearch from '../../components/PlaceSearch'
import { parseMapPoint, type DeliverySettings, type Quote, type Slab } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
type TaxProfile = { id: string; name: string }

export default function ChargesTab({ outletId, canEdit }: { outletId: string; canEdit: boolean }) {
  const [s, setS] = useState<DeliverySettings | null>(null); const [slabs, setSlabs] = useState<Slab[]>([]); const [taxes, setTaxes] = useState<TaxProfile[]>([]); const [pin, setPin] = useState(''); const [picked, setPicked] = useState(''); const [testName, setTestName] = useState('')
  const [test, setTest] = useState(''); const [q, setQ] = useState<Quote | null>(null); const [error, setError] = useState<string | null>(null); const [saved, setSaved] = useState(false); const [busy, setBusy] = useState(false)
  useEffect(() => {
    let live = true
    Promise.all([api<DeliverySettings>(`/outlets/${outletId}/delivery-settings`), api<Slab[]>(`/outlets/${outletId}/delivery-slabs`)]).then(([a, b]) => { if (live) { setS(a); setSlabs(b); setPin(a.latitude != null ? `${a.latitude},${a.longitude}` : '') } }).catch((e) => { if (live) setError(msg(e)) })
    api<TaxProfile[]>('/tax-profiles').then((t) => { if (live) setTaxes(t) }).catch(() => undefined)
    return () => { live = false }
  }, [outletId])
  async function save(e: FormEvent) {
    e.preventDefault(); if (!s) return
    const p = pin.trim() ? parseMapPoint(pin) : null
    if (pin.trim() && !p) { setError('The outlet location could not be read. Paste "latitude, longitude" or a Google Maps link.'); return }
    setBusy(true); setError(null); setSaved(false)
    try {
      const body = { mode: s.mode, flatCharge: s.flatCharge || undefined, freeAbove: s.freeAbove || undefined, maxRadiusKm: s.maxRadiusKm || undefined, distanceFactor: s.distanceFactor, taxProfileId: s.taxProfileId || undefined, latitude: p?.lat, longitude: p?.lng }
      setS(await api<DeliverySettings>(`/outlets/${outletId}/delivery-settings`, { method: 'PUT', body: JSON.stringify(body) }))
      setSlabs(await api<Slab[]>(`/outlets/${outletId}/delivery-slabs`, { method: 'PUT', body: JSON.stringify({ slabs }) })); setSaved(true)
    } catch (er) { setError(msg(er)) } finally { setBusy(false) }
  }
  async function tryIt() {
    const p = parseMapPoint(test); if (!p) { setError('Paste "latitude, longitude" or a Google Maps link to try.'); return }
    setError(null); try { setQ(await api<Quote>('/delivery-charge/quote', { method: 'POST', body: JSON.stringify({ outletId, destLat: p.lat, destLng: p.lng, subtotalAfterDiscount: '0' }) })) } catch (e) { setQ(null); setError(msg(e)) }
  }
  if (!s) return error ? <div role="alert" className="alert">{error}</div> : <p>Loading…</p>
  const set = (patch: Partial<DeliverySettings>) => setS({ ...s, ...patch })
  const off = !canEdit
  return (
    <form className="stack" onSubmit={save} aria-label="Delivery charges">
      {error && <div role="alert" className="alert">{error}</div>}{saved && <p role="status" className="ok">Saved.</p>}
      <div className="row wrap"><label>Charge delivery by<select value={s.mode} disabled={off} onChange={(e) => set({ mode: e.target.value as DeliverySettings['mode'] })}><option value="NONE">No delivery charge</option><option value="FLAT">One flat charge</option><option value="DISTANCE_SLABS">Distance bands</option></select></label>
        {s.mode === 'FLAT' && <label>Flat charge (₹)<input value={s.flatCharge ?? ''} disabled={off} onChange={(e) => set({ flatCharge: e.target.value })} inputMode="decimal" /></label>}</div>
      <PlaceSearch label="Find your restaurant" disabled={off} onPick={(p, n) => { setPin(p); setPicked(n) }} />
      {picked && <p role="status" className="ok">Using: {picked}. If this is not your restaurant, search again.</p>}
      <label>Restaurant location (needed for distance)<input value={pin} disabled={off} onChange={(e) => setPin(e.target.value)} placeholder="Paste a Google Maps link or latitude, longitude" /></label>
      <div className="row wrap">
        <label>Free delivery on bills of (₹, empty = never)<input value={s.freeAbove ?? ''} disabled={off} onChange={(e) => set({ freeAbove: e.target.value })} inputMode="decimal" /></label>
        <label>Deliver within (km, empty = no limit)<input value={s.maxRadiusKm ?? ''} disabled={off} onChange={(e) => set({ maxRadiusKm: e.target.value })} inputMode="decimal" /></label>
        <label>Road factor (1.00 to 3.00)<input value={s.distanceFactor} disabled={off} onChange={(e) => set({ distanceFactor: e.target.value })} inputMode="decimal" /></label>
        <label>Tax on the charge<select value={s.taxProfileId ?? ''} disabled={off} onChange={(e) => set({ taxProfileId: e.target.value || null })}><option value="">No tax</option>{taxes.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</select></label>
      </div>
      <p className="muted">Distance is the straight line between the restaurant and the address, multiplied by the road factor (roads are usually longer than straight lines). It is not a road-routing service.</p>
      {s.mode === 'DISTANCE_SLABS' && (
        <div className="stack" aria-label="Distance bands">
          <strong>Distance bands</strong>
          {slabs.map((b, i) => (
            <div key={i} className="row wrap">
              <label>From (km)<input value={b.fromKm} disabled={off} onChange={(e) => setSlabs(slabs.map((x, j) => j === i ? { ...x, fromKm: e.target.value } : x))} inputMode="decimal" /></label>
              <label>Up to (km)<input value={b.toKm} disabled={off} onChange={(e) => setSlabs(slabs.map((x, j) => j === i ? { ...x, toKm: e.target.value } : x))} inputMode="decimal" /></label>
              <label>Charge (₹)<input value={b.charge} disabled={off} onChange={(e) => setSlabs(slabs.map((x, j) => j === i ? { ...x, charge: e.target.value } : x))} inputMode="decimal" /></label>
              {!off && <button type="button" className="btn" onClick={() => setSlabs(slabs.filter((_, j) => j !== i))}>Remove</button>}
            </div>))}
          {!off && <div><button type="button" className="btn" onClick={() => setSlabs([...slabs, { fromKm: slabs.length ? slabs[slabs.length - 1].toKm : '0', toKm: '', charge: '' }])}>Add band</button></div>}
          <p className="muted">A band covers distances above its start and up to its end: 3 km falls in the band that ends at 3.</p>
        </div>)}
      {canEdit && <div><button className="btn primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button></div>}
      <div className="panel stack" aria-label="Try a charge">
        <strong>Try it</strong>
        <PlaceSearch label="Find the customer's area or address" onPick={(p, n) => { setTest(p); setTestName(n) }} />
        {testName && <p role="status" className="ok">Using: {testName}</p>}
        <div className="row wrap"><label>Customer location<input value={test} onChange={(e) => setTest(e.target.value)} placeholder="Paste a Google Maps link or latitude, longitude" /></label><button type="button" className="btn" onClick={() => void tryIt()}>Check</button></div>
        {q && <p role="status">{q.distanceKm ? `${q.distanceKm} km · ` : ''}charge ₹{q.charge} ({q.reason}). Saved settings are used.</p>}
      </div>
    </form>
  )
}

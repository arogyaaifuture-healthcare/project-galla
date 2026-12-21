import { useCallback, useEffect, useState, type FormEvent } from 'react'
import PlaceSearch from '../../components/PlaceSearch'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { parseMapPoint, type Delivery, type Quote } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')

/** On a delivery order: where it goes. The address and map pin decide the delivery charge on the bill. */
export default function DeliveryBar({ orderId, outletId }: { orderId: string; outletId: string }) {
  const [d, setD] = useState<Delivery | null>(null); const [loaded, setLoaded] = useState(false); const [editing, setEditing] = useState(false)
  const [name, setName] = useState(''); const [phone, setPhone] = useState(''); const [address, setAddress] = useState(''); const [pin, setPin] = useState('')
  const [quote, setQuote] = useState<Quote | null>(null); const [note, setNote] = useState<string | null>(null); const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  const quoteFor = useCallback(async (lat: number | null, lng: number | null) => {
    if (lat == null || lng == null) { setQuote(null); setNote('No map pin, so the distance is unknown. Flat charges still apply; distance charges need a pin or a manager.'); return }
    try { setQuote(await api<Quote>('/delivery-charge/quote', { method: 'POST', body: JSON.stringify({ outletId, destLat: lat, destLng: lng, subtotalAfterDiscount: '0' }) })); setNote(null) } catch (e) { setQuote(null); setNote(msg(e)) }
  }, [outletId])
  useEffect(() => {
    let live = true
    api<Delivery | null>(`/orders/${orderId}/delivery`).then((x) => { if (live) { setD(x); setLoaded(true); if (x) void quoteFor(x.destLat, x.destLng) } }).catch((e) => { if (live) { setError(msg(e)); setLoaded(true) } })
    return () => { live = false }
  }, [orderId, quoteFor])

  function edit() { setName(d?.customerName ?? ''); setPhone(d?.customerPhone ?? ''); setAddress(d?.addressText ?? ''); setPin(d && d.destLat != null ? `${d.destLat},${d.destLng}` : ''); setEditing(true); setError(null) }
  async function save(e: FormEvent) {
    e.preventDefault(); setError(null)
    const p = pin.trim() ? parseMapPoint(pin) : null
    if (pin.trim() && !p) { setError('The map pin could not be read. Paste "latitude, longitude" or a Google Maps link, or leave it empty.'); return }
    setBusy(true)
    try {
      const saved = await api<Delivery>(`/orders/${orderId}/delivery`, { method: 'PUT', body: JSON.stringify({ customerName: name.trim(), customerPhone: phone.trim(), addressText: address.trim(), destLat: p?.lat ?? null, destLng: p?.lng ?? null }) })
      setD(saved); setEditing(false); await quoteFor(saved.destLat, saved.destLng)
    } catch (er) { setError(msg(er)) } finally { setBusy(false) }
  }
  if (!loaded) return null
  return (
    <section className="panel stack" aria-label="Delivery address" style={{ marginBottom: 8 }}>
      {error && <div role="alert" className="alert">{error}</div>}
      {!editing && (d ? (
        <div className="row wrap between">
          <span><strong>Deliver to {d.customerName}</strong> · {d.customerPhone}<br />{d.addressText}{d.distanceKm ? ` · ${d.distanceKm} km` : ''}{quote ? ` · charge about ${rupees(quote.charge)} (${quote.reason})` : ''}{d.chargeOverride ? ` · set by a manager: ${rupees(d.chargeOverride)}` : ''}</span>
          <button type="button" className="btn" onClick={edit}>Change</button>
        </div>) : <div className="row between"><span>Where should this order be delivered?</span><button type="button" className="btn primary" onClick={edit}>Add delivery address</button></div>)}
      {!editing && note && <p className="muted" role="status">{note}</p>}
      {editing && (
        <form className="stack" onSubmit={save}>
          <div className="row wrap"><label>Customer name<input value={name} onChange={(e) => setName(e.target.value)} required maxLength={120} /></label><label>Phone<input value={phone} onChange={(e) => setPhone(e.target.value)} required inputMode="tel" /></label></div>
          <label>Address<input value={address} onChange={(e) => setAddress(e.target.value)} required maxLength={300} placeholder="House, street, landmark" /></label>
          <PlaceSearch label="Find the address on the map" onPick={(p, n) => { setPin(p); if (!address.trim()) setAddress(n) }} />
          <label>Map pin (optional)<input value={pin} onChange={(e) => setPin(e.target.value)} placeholder="Paste a Google Maps link or latitude, longitude" /></label>
          <div className="row"><button className="btn primary" disabled={busy || !name.trim() || !phone.trim() || !address.trim()}>{busy ? 'Saving…' : 'Save address'}</button><button type="button" className="btn" onClick={() => setEditing(false)}>Cancel</button></div>
        </form>)}
    </section>
  )
}

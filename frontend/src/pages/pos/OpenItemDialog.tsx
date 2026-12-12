import { useEffect, useState } from 'react'
import { api } from '../../lib/api'

type Named = { id: string; name: string; active?: boolean }

/** A one-off line typed at the counter: no menu item. The outlet limits the price and decides which roles may do this. */
export default function OpenItemDialog({ outletId, busy, error, onAdd, onCancel }: { outletId: string; busy: boolean; error?: string | null; onAdd: (b: { name: string; price: string; quantity: string; taxProfileId?: string; stationId?: string; notes?: string }) => void; onCancel: () => void }) {
  const [name, setName] = useState(''); const [price, setPrice] = useState(''); const [qty, setQty] = useState('1'); const [tax, setTax] = useState(''); const [station, setStation] = useState(''); const [notes, setNotes] = useState('')
  const [taxes, setTaxes] = useState<Named[]>([]); const [stations, setStations] = useState<Named[]>([])
  useEffect(() => {   // staff who cannot read these lists simply get "No tax" and "No station"
    api<Named[]>('/tax-profiles').then((r) => setTaxes(r.filter((x) => x.active !== false))).catch(() => undefined)
    api<Named[]>('/stations?outletId=' + outletId).then((r) => setStations(r.filter((x) => x.active !== false))).catch(() => undefined)
  }, [outletId])
  const ok = name.trim().length > 0 && /^\d{1,10}(\.\d{1,2})?$/.test(price) && Number(price) > 0 && /^\d{1,7}(\.\d{1,3})?$/.test(qty) && Number(qty) > 0
  return (
    <div className="modal" role="dialog" aria-modal="true" aria-labelledby="oi-title">
      <div className="panel stack">
        <h3 id="oi-title">Open item</h3>
        <p className="muted">For something that is not on the menu. It is marked OPEN on the order and in reports.</p>
        {error && <div role="alert" className="alert">{error}</div>}
        <label>Name<input value={name} maxLength={80} onChange={(e) => setName(e.target.value)} /></label>
        <label>Price (₹)<input inputMode="decimal" value={price} onChange={(e) => setPrice(e.target.value.replace(/[^\d.]/g, ''))} /></label>
        <label>Quantity<input inputMode="decimal" value={qty} onChange={(e) => setQty(e.target.value.replace(/[^\d.]/g, ''))} /></label>
        <label>Tax<select value={tax} onChange={(e) => setTax(e.target.value)}><option value="">No tax</option>{taxes.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</select></label>
        <label>Kitchen station<select value={station} onChange={(e) => setStation(e.target.value)}><option value="">No station</option>{stations.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}</select></label>
        <label>Note<input value={notes} maxLength={200} onChange={(e) => setNotes(e.target.value)} /></label>
        <div className="row"><button className="btn primary" disabled={busy || !ok} onClick={() => onAdd({ name: name.trim(), price, quantity: qty, ...(tax ? { taxProfileId: tax } : {}), ...(station ? { stationId: station } : {}), ...(notes.trim() ? { notes: notes.trim() } : {}) })}>Add to order</button><button className="btn" onClick={onCancel}>Cancel</button></div>
      </div>
    </div>
  )
}

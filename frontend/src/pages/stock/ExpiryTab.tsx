import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'

type Lot = { id: string; stockItemId: string; itemName: string; unit: string; quantity: string; expiresOn: string; daysLeft: number; status: 'EXPIRED' | 'TODAY' | 'SOON' | 'OK'; note?: string | null }
type View = { lots: Lot[]; expired: number; soon: number }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const WORDS: Record<Lot['status'], string> = { EXPIRED: 'Expired', TODAY: 'Expires today', SOON: 'Expires soon', OK: 'Fine' }

/** Batches with an expiry date: use or throw the oldest first. */
export default function ExpiryTab({ outlet, items }: { outlet: string; items: { id: string; name: string; unit?: string }[] }) {
  const [view, setView] = useState<View | null>(null); const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [item, setItem] = useState(''); const [qty, setQty] = useState(''); const [on, setOn] = useState(''); const [note, setNote] = useState('')
  const load = useCallback(() => { api<View>(`/inventory/expiry?outletId=${outlet}`).then(setView).catch((x) => setErr(msg(x))) }, [outlet])
  useEffect(() => { load() }, [load])
  async function add(e: FormEvent) {
    e.preventDefault(); setBusy(true); setErr(null)
    try {
      await api('/inventory/expiry', { method: 'POST', body: JSON.stringify({ outletId: outlet, stockItemId: item, quantity: qty, expiresOn: on, note: note.trim() || null }) })
      setQty(''); setOn(''); setNote(''); load()
    } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }
  async function close(id: string, outcome: 'USED' | 'THROWN') {
    setBusy(true); setErr(null)
    try { await api(`/inventory/expiry/${id}/close`, { method: 'POST', body: JSON.stringify({ outcome }) }); load() } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }
  return (
    <div className="stack">
      <h3>Expiry dates</h3>
      <p className="muted">Write down a batch and the date it goes bad. The list shows what to use or throw first. This does not change your stock count: record thrown food under Wastage as usual.</p>
      {err && <div role="alert" className="alert">{err}</div>}
      {view && (view.expired > 0 || view.soon > 0) && <p role="status" className="alert">{view.expired} expired, {view.soon} expiring within 3 days.</p>}
      <form className="row wrap" onSubmit={(e) => void add(e)} aria-label="Add a batch">
        <label>Item<select value={item} onChange={(e) => setItem(e.target.value)} required><option value="">Choose</option>{items.map((i) => <option key={i.id} value={i.id}>{i.name}</option>)}</select></label>
        <label>Quantity<input inputMode="decimal" value={qty} onChange={(e) => setQty(e.target.value)} required /></label>
        <label>Expires on<input type="date" value={on} onChange={(e) => setOn(e.target.value)} required /></label>
        <label>Note<input value={note} maxLength={200} onChange={(e) => setNote(e.target.value)} /></label>
        <button className="btn primary" type="submit" disabled={busy || !item}>Add batch</button>
      </form>
      {view && view.lots.length === 0 ? <p className="muted">No batches written down yet.</p> : view && (
        <table className="table"><thead><tr><th>Item</th><th>Quantity</th><th>Expires</th><th>Status</th><th></th></tr></thead><tbody>{view.lots.map((l) => (
          <tr key={l.id}><td>{l.itemName}{l.note ? <span className="muted"> · {l.note}</span> : null}</td><td>{l.quantity} {l.unit}</td><td>{l.expiresOn}</td>
            <td><strong className={l.status === 'OK' ? 'ok' : 'alert'}>{WORDS[l.status]}</strong>{l.daysLeft >= 0 ? ` (${l.daysLeft} d)` : ` (${-l.daysLeft} d ago)`}</td>
            <td className="row"><button className="btn" disabled={busy} onClick={() => void close(l.id, 'USED')}>Used up</button><button className="btn" disabled={busy} onClick={() => void close(l.id, 'THROWN')}>Thrown</button></td></tr>))}</tbody></table>)}
    </div>)
}

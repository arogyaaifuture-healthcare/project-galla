import { useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { rupees } from '../lib/format'
type Opt = { id: string; name: string; itemKind?: string; variants: { id: string; name: string }[] }

type Part = { itemId: string; variantId: string | null; quantity: string }
type ComboView = { combo: boolean; price: string; partsListTotal: string; parts: { itemId: string; variantId?: string | null; quantity: string }[] }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** Choose what a combo is made of. The combo's own price is the item price; at order time it is split over the parts so taxes follow each part. */
export default function ComboEditor({ item, all, onClose, onSaved }: { item: { id: string; name: string; basePrice: string }; all: Opt[]; onClose: () => void; onSaved: () => void }) {
  const [parts, setParts] = useState<Part[]>([]); const [isCombo, setIsCombo] = useState(false); const [listTotal, setListTotal] = useState('0.00')
  const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false); const [loaded, setLoaded] = useState(false)
  const choices = all.filter((x) => x.id !== item.id && x.itemKind !== 'COMBO')
  useEffect(() => {
    let live = true
    api<ComboView>(`/menu/items/${item.id}/combo`).then((c) => { if (!live) return; setIsCombo(c.combo); setListTotal(c.partsListTotal); setParts(c.parts.map((p) => ({ itemId: p.itemId, variantId: p.variantId ?? null, quantity: p.quantity }))); setLoaded(true) }).catch((e) => { if (live) setErr(msg(e)) })
    return () => { live = false }
  }, [item.id])
  const set = (i: number, patch: Partial<Part>) => setParts(parts.map((p, k) => (k === i ? { ...p, ...patch } : p)))
  const valid = parts.length > 0 && parts.every((p) => p.itemId && Number(p.quantity) > 0)
  async function run(fn: () => Promise<unknown>) { setBusy(true); setErr(null); try { await fn(); onSaved(); onClose() } catch (e) { setErr(msg(e)) } finally { setBusy(false) } }
  return (
    <div className="modal" role="dialog" aria-modal="true" aria-labelledby="combo-title">
      <div className="panel stack">
        <h3 id="combo-title">Combo: {item.name}</h3>
        <p className="muted">Combo price {rupees(item.basePrice)}{isCombo ? ` · parts at menu prices ${rupees(listTotal)}` : ''}. Pick what the guest gets. The price is shared over the parts when ordered.</p>
        {err && <div role="alert" className="alert">{err}</div>}
        {loaded && <ul className="plain">{parts.map((p, i) => {
          const chosen = all.find((x) => x.id === p.itemId)
          return (
            <li key={i} className="row wrap">
              <select aria-label={`Part ${i + 1}`} value={p.itemId} onChange={(e) => set(i, { itemId: e.target.value, variantId: null })}><option value="">Choose an item</option>{choices.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select>
              {chosen && chosen.variants.length > 0 && <select aria-label={`Size of part ${i + 1}`} value={p.variantId ?? ''} onChange={(e) => set(i, { variantId: e.target.value || null })}><option value="">Choose a size</option>{chosen.variants.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select>}
              <input aria-label={`Quantity of part ${i + 1}`} size={4} inputMode="decimal" value={p.quantity} onChange={(e) => set(i, { quantity: e.target.value.replace(/[^\d.]/g, '') })} />
              <button type="button" className="btn" aria-label={`Remove part ${i + 1}`} onClick={() => setParts(parts.filter((_, k) => k !== i))}>×</button>
            </li>)
        })}</ul>}
        <div className="row wrap">
          <button type="button" className="btn" disabled={!loaded} onClick={() => setParts([...parts, { itemId: '', variantId: null, quantity: '1' }])}>Add part</button>
          <button type="button" className="btn primary" disabled={busy || !valid} onClick={() => void run(() => api(`/menu/items/${item.id}/combo`, { method: 'PUT', body: JSON.stringify({ parts: parts.map((p) => ({ itemId: p.itemId, variantId: p.variantId, quantity: p.quantity })) }) }))}>Save combo</button>
          {isCombo && <button type="button" className="btn" disabled={busy} onClick={() => void run(() => api(`/menu/items/${item.id}/combo`, { method: 'DELETE' }))}>Make it a normal item</button>}
          <button type="button" className="btn" onClick={onClose}>Close</button>
        </div>
      </div>
    </div>
  )
}

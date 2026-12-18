import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'

type Stock = { id: string; name: string; baseUnit: string; itemKind: string }
type Prep = { id: string; name: string; baseUnit: string; yieldBase?: string | null; lines: { stockItemId: string; itemName: string; baseUnit: string; quantityBase: string }[] }
type Run = { id: string; number: string; itemName: string; baseUnit: string; batches: string; outputBase: string; cost: string; producedAt: string }
type Line = { stockItemId: string; quantity: string }

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const n = (v: string | number) => +Number(v).toFixed(4)

/** Prep items (gravy base, dough...): say what one batch needs and makes, then record each batch you cook. */
export default function ProductionTab({ outlet, stock }: { outlet: string; stock: Stock[] }) {
  const [preps, setPreps] = useState<Prep[]>([]); const [runs, setRuns] = useState<Run[]>([])
  const [edit, setEdit] = useState<Prep | null>(null); const [yieldQ, setYieldQ] = useState(''); const [lines, setLines] = useState<Line[]>([])
  const [make, setMake] = useState<Prep | null>(null); const [batches, setBatches] = useState('1'); const [actual, setActual] = useState('')
  const [err, setErr] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const raw = stock.filter((s) => s.itemKind !== 'PREP')

  const load = useCallback(async () => {
    try { const [p, r] = await Promise.all([api<Prep[]>('/inventory/prep-items'), api<Run[]>(`/inventory/production?outletId=${outlet}`)]); setPreps(Array.isArray(p) ? p : []); setRuns(Array.isArray(r) ? r : []) } catch (e) { setErr(msg(e)) }
  }, [outlet])
  useEffect(() => { void load() }, [load])

  function openEdit(p: Prep) { setEdit(p); setYieldQ(p.yieldBase ? String(n(p.yieldBase)) : ''); setLines(p.lines.length ? p.lines.map((l) => ({ stockItemId: l.stockItemId, quantity: String(n(l.quantityBase)) })) : [{ stockItemId: '', quantity: '' }]) }
  const good = lines.filter((l) => l.stockItemId && Number(l.quantity) > 0)
  async function saveRecipe() {
    if (!edit) return
    setBusy(true); setErr(null); setOk(null)
    try {
      await api(`/inventory/prep-items/${edit.id}/recipe`, { method: 'PUT', body: JSON.stringify({ yieldQuantity: Number(yieldQ), yieldUnit: edit.baseUnit, lines: good.map((l) => ({ stockItemId: l.stockItemId, quantity: Number(l.quantity), unit: raw.find((r) => r.id === l.stockItemId)?.baseUnit ?? 'g' })) }) })
      setEdit(null); setOk('Recipe saved.'); await load()
    } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  async function produce() {
    if (!make) return
    setBusy(true); setErr(null); setOk(null)
    try {
      await api('/inventory/production', { method: 'POST', body: JSON.stringify({ outletId: outlet, prepItemId: make.id, batches: Number(batches), actualOutput: actual ? Number(actual) : undefined, actualUnit: actual ? make.baseUnit : undefined }) })
      setMake(null); setBatches('1'); setActual(''); setOk('Batch recorded. Ingredients were taken off and the prepared item was added to stock.'); await load()
    } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }

  return (
    <div className="stack" aria-label="Prep and production">
      {err && <div role="alert" className="alert">{err}</div>}{ok && <p role="status" className="ok">{ok}</p>}
      {preps.length === 0 ? <p className="muted">No prep items yet. Add a stock item of kind “Made in the kitchen” and it will show here.</p> : (
        <table className="table"><thead><tr><th>Prepared item</th><th>One batch needs</th><th>One batch makes</th><th></th></tr></thead><tbody>{preps.map((p) => (
          <tr key={p.id}><td>{p.name}</td><td>{p.lines.length ? p.lines.map((l) => `${l.itemName} ${n(l.quantityBase)} ${l.baseUnit}`).join(', ') : '–'}</td><td>{p.yieldBase ? `${n(p.yieldBase)} ${p.baseUnit}` : '–'}</td>
            <td className="row wrap"><button className="btn" onClick={() => openEdit(p)}>Recipe for {p.name}</button><button className="btn primary" disabled={!p.yieldBase} onClick={() => setMake(p)}>Make {p.name}</button></td></tr>))}</tbody></table>)}
      <h3>Batches made here</h3>
      {runs.length === 0 ? <p className="muted">No batches yet.</p> : (
        <table className="table"><thead><tr><th>No.</th><th>When</th><th>Item</th><th>Batches</th><th>Made</th><th>Cost</th></tr></thead><tbody>{runs.map((r) => <tr key={r.id}><td>{r.number}</td><td>{new Date(r.producedAt).toLocaleString()}</td><td>{r.itemName}</td><td>{n(r.batches)}</td><td>{n(r.outputBase)} {r.baseUnit}</td><td>{rupees(r.cost)}</td></tr>)}</tbody></table>)}
      {edit && (
        <div className="modal" role="dialog" aria-modal="true" aria-label="Prep recipe"><div className="panel stack">
          <h3>Recipe for {edit.name}</h3>
          <label>One batch makes ({edit.baseUnit})<input type="number" min="0" step="any" value={yieldQ} onChange={(e) => setYieldQ(e.target.value)} /></label>
          {lines.map((l, i) => (
            <div className="row wrap" key={i}>
              <select aria-label={`Ingredient ${i + 1}`} value={l.stockItemId} onChange={(e) => setLines(lines.map((x, j) => (j === i ? { ...x, stockItemId: e.target.value } : x)))}><option value="">Choose an ingredient</option>{raw.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}</select>
              <input aria-label={`Amount ${i + 1}`} type="number" min="0" step="any" placeholder="Amount" value={l.quantity} onChange={(e) => setLines(lines.map((x, j) => (j === i ? { ...x, quantity: e.target.value } : x)))} />
              <span className="muted">{raw.find((s) => s.id === l.stockItemId)?.baseUnit ?? ''}</span>
              {lines.length > 1 && <button type="button" className="btn" onClick={() => setLines(lines.filter((_, j) => j !== i))}>Remove</button>}
            </div>))}
          <div><button type="button" className="btn" onClick={() => setLines([...lines, { stockItemId: '', quantity: '' }])}>Add ingredient</button></div>
          <div className="row"><button className="btn primary" disabled={busy || !Number(yieldQ) || good.length === 0} onClick={() => void saveRecipe()}>Save recipe</button><button className="btn" onClick={() => setEdit(null)}>Close</button></div>
        </div></div>)}
      {make && (
        <div className="modal" role="dialog" aria-modal="true" aria-label="Make a batch"><div className="panel stack">
          <h3>Make {make.name}</h3>
          <label>How many batches<input type="number" min="0" step="any" value={batches} onChange={(e) => setBatches(e.target.value)} /></label>
          <label>What you really got, if different ({make.baseUnit}, optional)<input type="number" min="0" step="any" value={actual} onChange={(e) => setActual(e.target.value)} /></label>
          <div className="row"><button className="btn primary" disabled={busy || !Number(batches)} onClick={() => void produce()}>Record batch</button><button className="btn" onClick={() => setMake(null)}>Close</button></div>
        </div></div>)}
    </div>)
}

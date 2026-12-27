import { useState } from 'react'
import { api, ApiError } from '../../lib/api'
import PhotoToStock from './PhotoToStock'

type Result = { dryRun: boolean; rows: number; created: number; errors: { row: number; message: string }[] }
type What = 'items' | 'opening' | 'recipes'

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
export const SAMPLE: Record<What, string> = {
  items: 'name,base_unit,purchase_unit,purchase_to_base,category,reorder_level\nPaneer,g,kg,,Dairy,2000\nEggs,pcs,crate,30,Dairy,60\n',
  opening: 'item,quantity,unit,unit_price\nPaneer,5,kg,320\nEggs,2,crate,180\n',
  recipes: 'menu_item,ingredient,quantity,unit,wastage_percent\nPaneer Tikka,Paneer,100,g,5\n',
}
const TITLE: Record<What, string> = { items: 'Stock items', opening: 'Opening stock', recipes: 'Recipes' }
const HELP: Record<What, string> = {
  items: 'Columns: name and base_unit (g, ml or pcs) are needed. Optional: purchase_unit, purchase_to_base, category, kind (RAW, PREP, RETAIL), sku, barcode, reorder_level, par_level.',
  opening: 'Columns: item (must already exist), quantity, unit, unit_price. Opening stock can be set once per item.',
  recipes: 'Columns: menu_item, ingredient, quantity, unit, and optional wastage_percent. This replaces the dish’s recipe.',
}

/** Bring stock items, opening stock or recipes in from a spreadsheet (CSV). "Check only" shows every problem without saving anything. */
export default function ImportTab({ outlet, onChanged }: { outlet: string; onChanged?: () => void }) {
  const [what, setWhat] = useState<What>('items'); const [csv, setCsv] = useState(''); const [res, setRes] = useState<Result | null>(null)
  const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const path = `/inventory/import/${what}${what === 'items' ? '' : `?outletId=${outlet}`}`
  async function run(dryRun: boolean) {
    setBusy(true); setErr(null); setRes(null)
    try { setRes(await api<Result>(path, { method: 'POST', body: JSON.stringify({ csv, dryRun }) })) } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  async function pick(f: File | undefined) { if (f) { setCsv(await f.text()); setRes(null) } }
  return (
    <div className="stack" aria-label="Import from a spreadsheet">
      <PhotoToStock outletId={outlet} onDone={() => onChanged?.()} />
      <nav className="row wrap" aria-label="What to import">{(Object.keys(TITLE) as What[]).map((k) => <button key={k} className={`btn${what === k ? ' primary' : ''}`} aria-pressed={what === k} onClick={() => { setWhat(k); setRes(null); setErr(null) }}>{TITLE[k]}</button>)}</nav>
      <p className="muted">{HELP[what]} Save your spreadsheet as CSV. Nothing is saved if any row has a problem.</p>
      <div className="row wrap"><label>Choose a CSV file<input type="file" accept=".csv,text/csv" onChange={(e) => void pick(e.target.files?.[0])} /></label><button className="btn" type="button" onClick={() => { setCsv(SAMPLE[what]); setRes(null) }}>Use an example</button></div>
      <label>Or paste the rows here<textarea rows={8} value={csv} onChange={(e) => { setCsv(e.target.value); setRes(null) }} spellCheck={false} /></label>
      {err && <div role="alert" className="alert">{err}</div>}
      <div className="row"><button className="btn" disabled={busy || !csv.trim()} onClick={() => void run(true)}>Check only</button><button className="btn primary" disabled={busy || !csv.trim()} onClick={() => void run(false)}>Import</button></div>
      {res && (res.errors.length > 0
        ? <div role="alert" className="alert"><p>Nothing was saved. Fix these rows and try again:</p><ul className="plain">{res.errors.map((e, i) => <li key={i}>Row {e.row}: {e.message}</li>)}</ul></div>
        : <p role="status" className="ok">{res.dryRun ? `Looks good: ${res.created} row(s) can be imported. Nothing was saved yet.` : `Done: ${res.created} row(s) imported.`}</p>)}
    </div>)
}

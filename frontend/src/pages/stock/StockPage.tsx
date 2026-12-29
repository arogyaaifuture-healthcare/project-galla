import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import RecipesTab from './RecipesTab'
import PurchasesTab from './PurchasesTab'
import CountsTab from './CountsTab'
import ReportsTab from './ReportsTab'
import TransfersTab from './TransfersTab'
import ProductionTab from './ProductionTab'
import ImportTab from './ImportTab'
import ExpiryTab from './ExpiryTab'
import LowStockAlert from './LowStockAlert'
import { Pager, usePaged } from '../../components/ui/Pager'

type Unit = { code: string; name: string; family: string; factorToBase: string | null }
type Cat = { id: string; name: string; active: boolean }
type Vendor = { id: string; name: string; phone?: string | null; gstin?: string | null; paymentTermsDays: number; active: boolean }
type Row = { id: string; name: string; sku?: string | null; categoryName?: string | null; itemKind: string; baseUnit: string; purchaseUnit: string; purchaseToBase: string; onHand: string; avgCost: string; avgCostKnown: boolean; value: string; reorderLevel: string; parLevel?: string | null; low: boolean; negative: boolean; trackStock: boolean; active: boolean }
type Summary = { items: number; lowStock: number; negative: number; value: string }
type Adj = { id: string; number: string; kind: string; itemName: string; baseUnit: string; quantity: string; reasonCode: string; note?: string | null; value: string; createdAt: string }
type Mv = { id: string; kind: string; quantity: string; lineValue: string; occurredAt: string; reasonCode?: string | null; note?: string | null }
type Mode = 'opening' | 'wastage' | 'adjust'

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const WASTE = [['SPOILAGE', 'Spoiled'], ['EXPIRED', 'Expired'], ['SPILL', 'Spilled'], ['DAMAGED', 'Damaged'], ['STAFF_MEAL', 'Staff meal'], ['TRANSIT_LOSS', 'Lost on the way'], ['RETURNED_BY_CUSTOMER', 'Returned by guest'], ['THEFT_SUSPECTED', 'Suspected theft'], ['OTHER', 'Other (write a note)']]
const ADJ = [['FOUND_STOCK', 'Found more stock'], ['DATA_ENTRY_CORRECTION', 'Correcting a mistake'], ['DAMAGED', 'Damaged'], ['OTHER', 'Other (write a note)']]
const KIND: Record<string, string> = { OPENING: 'Opening stock', PURCHASE: 'Bought', SALE: 'Used in sale', SALE_REVERSAL: 'Sale undone', WASTAGE: 'Wastage', ADJUSTMENT: 'Adjusted', COUNT_VARIANCE: 'Count difference', TRANSFER_OUT: 'Sent out', TRANSFER_IN: 'Received', VENDOR_RETURN: 'Returned to vendor', PRODUCTION_CONSUME: 'Used in cooking', PRODUCTION_OUTPUT: 'Made' }

/** Shows grams as kg and millilitres as litres once they are large. */
export function qty(n: string | number, unit: string): string {
  const v = Number(n)
  if (unit === 'g' && Math.abs(v) >= 1000) return `${+(v / 1000).toFixed(3)} kg`
  if (unit === 'ml' && Math.abs(v) >= 1000) return `${+(v / 1000).toFixed(3)} l`
  return `${+v.toFixed(4)} ${unit}`
}

export default function StockPage() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [tab, setTab] = useState<'stock' | 'low' | 'recipes' | 'buying' | 'counts' | 'reports' | 'vendors' | 'records' | 'transfers' | 'prep' | 'import' | 'expiry'>('stock')
  const [rows, setRows] = useState<Row[]>([]); const [sum, setSum] = useState<Summary | null>(null); const [cats, setCats] = useState<Cat[]>([]); const [vendors, setVendors] = useState<Vendor[]>([]); const [units, setUnits] = useState<Unit[]>([]); const [adjs, setAdjs] = useState<Adj[]>([])
  const [q, setQ] = useState(''); const [error, setError] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [adding, setAdding] = useState(false); const [act, setAct] = useState<{ mode: Mode; row: Row } | null>(null); const [hist, setHist] = useState<{ row: Row; list: Mv[] } | null>(null)

  const load = useCallback(async (o: string) => {
    try {
      const [r, s, c, v, a] = await Promise.all([api<Row[]>(`/inventory/items?outletId=${o}`), api<Summary>(`/inventory/summary?outletId=${o}`), api<Cat[]>('/inventory/categories'), api<Vendor[]>('/inventory/vendors'), api<Adj[]>(`/inventory/adjustments?outletId=${o}`)])
      setRows(r); setSum(s); setCats(c); setVendors(v); setAdjs(a); setError(null)
    } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => {
    api<Unit[]>('/inventory/units').then(setUnits).catch(() => undefined)
    api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutlet(l[0].id); void load(l[0].id) } }).catch((e) => setError(msg(e)))
  }, [load])
  const reload = () => { if (outlet) void load(outlet) }
  const shown = rows.filter((r) => (tab === 'low' ? r.low : true) && (!q.trim() || r.name.toLowerCase().includes(q.trim().toLowerCase()) || (r.sku ?? '').toLowerCase().includes(q.trim().toLowerCase())))
  const paged = usePaged(shown, 25); const adjPaged = usePaged(adjs, 25)

  async function history(row: Row) { try { setHist({ row, list: await api<Mv[]>(`/inventory/items/${row.id}/movements?outletId=${outlet}`) }) } catch (e) { setError(msg(e)) } }

  return (
    <section className="panel stack" aria-label="Stock">
      <div className="row between"><h2>Stock</h2><button className="btn primary" onClick={() => { setAdding(true); setNote(null) }}>Add stock item</button></div>
      {sum && <p className="muted">{sum.items} items · stock worth {rupees(sum.value)} · {sum.lowStock} running low{sum.negative > 0 ? ` · ${sum.negative} below zero` : ''}</p>}
      {error && <div role="alert" className="alert">{error}</div>}{note && <p role="status" className="ok">{note}</p>}
      <nav className="row wrap" aria-label="Stock sections">{([['stock', 'All stock'], ['low', `Running low${sum ? ` (${sum.lowStock})` : ''}`], ['recipes', 'Recipes'], ['buying', 'Buying'], ['counts', 'Counts'], ['reports', 'Reports'], ['transfers', 'Transfers'], ['prep', 'Prep and production'], ['expiry', 'Expiry dates'], ['import', 'Import'], ['vendors', 'Vendors'], ['records', 'Wastage and adjustments']] as const).map(([id, l]) =>
        <button key={id} className={'btn' + (tab === id ? ' primary' : '')} aria-pressed={tab === id} onClick={() => setTab(id)}>{l}</button>)}</nav>

      {(tab === 'stock' || tab === 'low') && (<>
        <input aria-label="Search stock" placeholder="Search by name or code" value={q} onChange={(e) => setQ(e.target.value)} />
        {shown.length === 0 ? <p className="muted">{tab === 'low' ? 'Nothing is running low.' : rows.length === 0 ? 'No stock items yet. Add your first item, then enter the stock you have now.' : 'No match.'}</p> : (
          <table className="table"><thead><tr><th>Item</th><th>In stock</th><th>Worth</th><th>Reorder at</th><th></th></tr></thead><tbody>{paged.slice.map((r) => (
            <tr key={r.id}><td>{r.name}{r.categoryName ? <span className="muted"> · {r.categoryName}</span> : null}{!r.active && <span className="chip"> Off</span>}{r.low && <span className="chip warn"> Low</span>}{r.negative && <span className="chip bad"> Below zero</span>}{!r.trackStock && <span className="chip"> Not tracked</span>}</td>
              <td>{qty(r.onHand, r.baseUnit)}</td><td>{r.avgCostKnown || Number(r.onHand) === 0 ? rupees(r.value) : 'cost unknown'}</td><td>{Number(r.reorderLevel) > 0 ? qty(r.reorderLevel, r.baseUnit) : '–'}</td>
              <td className="row wrap"><button className="btn" onClick={() => setAct({ mode: 'opening', row: r })}>Opening stock</button><button className="btn" onClick={() => setAct({ mode: 'wastage', row: r })}>Wastage</button><button className="btn" onClick={() => setAct({ mode: 'adjust', row: r })}>Adjust</button><button className="btn" onClick={() => void history(r)}>History</button></td></tr>))}</tbody></table>)}
        <Pager p={paged} />
      </>)}

      {tab === 'low' && outlet && <LowStockAlert outlet={outlet} />}
      {tab === 'transfers' && outlet && <TransfersTab outlet={outlet} stock={rows} />}
      {tab === 'prep' && outlet && <ProductionTab outlet={outlet} stock={rows} />}
      {tab === 'expiry' && outlet && <ExpiryTab outlet={outlet} items={rows.map((r) => ({ id: r.id, name: r.name }))} />}
      {tab === 'import' && outlet && <ImportTab outlet={outlet} onChanged={() => void reload()} />}
      {tab === 'recipes' && outlet && <RecipesTab outlet={outlet} stock={rows} units={units} />}
      {tab === 'buying' && outlet && <PurchasesTab outlet={outlet} stock={rows} vendors={vendors.filter((v) => v.active)} />}
      {tab === 'counts' && outlet && <CountsTab outlet={outlet} cats={cats} />}
      {tab === 'reports' && outlet && <ReportsTab outlet={outlet} stock={rows} />}
      {tab === 'vendors' && <Vendors list={vendors} onChanged={reload} onError={setError} />}
      {tab === 'records' && (adjs.length === 0 ? <p className="muted">No wastage or adjustments yet.</p> : (
        <table className="table"><thead><tr><th>No.</th><th>When</th><th>Item</th><th>Quantity</th><th>Reason</th><th>Worth</th></tr></thead><tbody>{adjPaged.slice.map((a) => (
          <tr key={a.id}><td>{a.number}</td><td>{new Date(a.createdAt).toLocaleString()}</td><td>{a.itemName}</td><td>{qty(a.quantity, a.baseUnit)}</td><td>{a.reasonCode.replace(/_/g, ' ').toLowerCase()}{a.note ? ` – ${a.note}` : ''}</td><td>{rupees(a.value)}</td></tr>))}</tbody></table>))}
      {tab === 'records' && <Pager p={adjPaged} />}

      {adding && <AddItem units={units} cats={cats} vendors={vendors} busy={busy} onCancel={() => setAdding(false)}
        onSave={async (body) => { setBusy(true); setError(null); try { await api('/inventory/items', { method: 'POST', body: JSON.stringify(body) }); setAdding(false); setNote('Item added. Enter the stock you have now with Opening stock.'); reload() } catch (e) { setError(msg(e)) } finally { setBusy(false) } }}
        onCategory={async (name) => { try { await api('/inventory/categories', { method: 'POST', body: JSON.stringify({ name }) }); reload() } catch (e) { setError(msg(e)) } }} />}
      {act && outlet && <Act mode={act.mode} row={act.row} units={units} busy={busy} onCancel={() => setAct(null)}
        onSave={async (path, body) => { setBusy(true); setError(null); try { await api(path, { method: 'POST', body: JSON.stringify({ ...body, outletId: outlet, stockItemId: act.row.id }) }); setAct(null); setNote('Saved.'); reload() } catch (e) { setError(msg(e)) } finally { setBusy(false) } }} />}
      {hist && (
        <div className="modal" role="dialog" aria-modal="true" aria-label={`History of ${hist.row.name}`}><div className="panel stack">
          <h3>{hist.row.name}: history</h3>
          {hist.list.length === 0 ? <p className="muted">Nothing recorded yet.</p> : <table className="table"><tbody>{hist.list.map((m) => <tr key={m.id}><td>{new Date(m.occurredAt).toLocaleString()}</td><td>{KIND[m.kind] ?? m.kind}</td><td>{qty(m.quantity, hist.row.baseUnit)}</td><td>{rupees(m.lineValue)}</td><td>{m.note ?? ''}</td></tr>)}</tbody></table>}
          <button className="btn" onClick={() => setHist(null)}>Close</button>
        </div></div>)}
    </section>
  )
}

function Vendors({ list, onChanged, onError }: { list: Vendor[]; onChanged: () => void; onError: (m: string | null) => void }) {
  const [f, setF] = useState({ name: '', phone: '', gstin: '', days: '0' })
  async function add(e: FormEvent) {
    e.preventDefault(); onError(null)
    try { await api('/inventory/vendors', { method: 'POST', body: JSON.stringify({ name: f.name, phone: f.phone || undefined, gstin: f.gstin || undefined, paymentTermsDays: Number(f.days) || 0 }) }); setF({ name: '', phone: '', gstin: '', days: '0' }); onChanged() } catch (x) { onError(msg(x)) }
  }
  return (<>
    <form className="row wrap" onSubmit={(e) => void add(e)} aria-label="Add vendor">
      <input aria-label="Vendor name" placeholder="Vendor name" required value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} />
      <input aria-label="Phone" placeholder="Phone" value={f.phone} onChange={(e) => setF({ ...f, phone: e.target.value })} />
      <input aria-label="GSTIN" placeholder="GSTIN (optional)" value={f.gstin} onChange={(e) => setF({ ...f, gstin: e.target.value })} />
      <input aria-label="Days to pay" type="number" min={0} max={365} style={{ width: 90 }} value={f.days} onChange={(e) => setF({ ...f, days: e.target.value })} />
      <button className="btn primary" type="submit">Add vendor</button>
    </form>
    {list.length === 0 ? <p className="muted">No vendors yet.</p> : <ul className="plain">{list.map((v) => <li key={v.id}>{v.name}{v.phone ? ` · ${v.phone}` : ''}{v.gstin ? ` · ${v.gstin}` : ''}{v.paymentTermsDays > 0 ? ` · pays in ${v.paymentTermsDays} days` : ''}{!v.active && ' · off'}</li>)}</ul>}
  </>)
}

function AddItem({ units, cats, vendors, busy, onSave, onCancel, onCategory }: { units: Unit[]; cats: Cat[]; vendors: Vendor[]; busy: boolean; onSave: (b: object) => void; onCancel: () => void; onCategory: (n: string) => void }) {
  const [f, setF] = useState({ name: '', categoryId: '', kind: 'RAW', baseUnit: 'g', purchaseUnit: 'kg', pack: '', reorder: '', vendorId: '', newCat: '' })
  const pu = units.find((u) => u.code === f.purchaseUnit); const pack = pu?.family === 'PACK'
  const baseFamily = f.baseUnit === 'g' ? 'MASS' : f.baseUnit === 'ml' ? 'VOLUME' : 'COUNT'
  const purchaseChoices = units.filter((u) => u.family === 'PACK' || u.family === baseFamily)
  const set = (k: string, v: string) => setF((p) => ({ ...p, [k]: v }))
  function base(v: string) { const fam = v === 'g' ? 'MASS' : v === 'ml' ? 'VOLUME' : 'COUNT'; setF((p) => ({ ...p, baseUnit: v, purchaseUnit: units.find((u) => u.family === fam && u.code !== v)?.code ?? v })) }
  return (
    <div className="modal" role="dialog" aria-modal="true" aria-label="Add stock item"><form className="panel stack" onSubmit={(e) => { e.preventDefault(); onSave({ name: f.name, categoryId: f.categoryId || undefined, itemKind: f.kind, baseUnit: f.baseUnit, purchaseUnit: f.purchaseUnit, purchaseToBase: pack ? Number(f.pack) : undefined, vendorId: f.vendorId || undefined, reorderLevel: f.reorder ? Number(f.reorder) : undefined }) }}>
      <h3>Add stock item</h3>
      <label>Name<input required value={f.name} maxLength={80} onChange={(e) => set('name', e.target.value)} /></label>
      <label>Kind<select value={f.kind} onChange={(e) => set('kind', e.target.value)}><option value="RAW">Ingredient</option><option value="RETAIL">Sold as it is (drinks, packaged items)</option><option value="PREP">Made in the kitchen (gravy, dough)</option></select></label>
      <label>Counted in<select value={f.baseUnit} onChange={(e) => base(e.target.value)}><option value="g">grams</option><option value="ml">millilitres</option><option value="pcs">pieces</option></select></label>
      <label>Bought in<select value={f.purchaseUnit} onChange={(e) => set('purchaseUnit', e.target.value)}>{purchaseChoices.map((u) => <option key={u.code} value={u.code}>{u.name}</option>)}</select></label>
      {pack && <label>How many {f.baseUnit} in one {f.purchaseUnit}?<input required type="number" min="0.000001" step="any" value={f.pack} onChange={(e) => set('pack', e.target.value)} /></label>}
      <label>Reorder when it falls to ({f.baseUnit})<input type="number" min="0" step="any" value={f.reorder} onChange={(e) => set('reorder', e.target.value)} /></label>
      <label>Category<select value={f.categoryId} onChange={(e) => set('categoryId', e.target.value)}><option value="">None</option>{cats.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select></label>
      <div className="row"><input aria-label="New category" placeholder="New category" value={f.newCat} onChange={(e) => set('newCat', e.target.value)} /><button className="btn" type="button" disabled={!f.newCat.trim()} onClick={() => { onCategory(f.newCat.trim()); set('newCat', '') }}>Add category</button></div>
      <label>Usual vendor<select value={f.vendorId} onChange={(e) => set('vendorId', e.target.value)}><option value="">None</option>{vendors.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select></label>
      <div className="row"><button className="btn primary" type="submit" disabled={busy}>Save item</button><button className="btn" type="button" onClick={onCancel}>Cancel</button></div>
    </form></div>
  )
}

function Act({ mode, row, units, busy, onSave, onCancel }: { mode: Mode; row: Row; units: Unit[]; busy: boolean; onSave: (path: string, body: object) => void; onCancel: () => void }) {
  const base = units.find((u) => u.code === row.baseUnit); const pu = units.find((u) => u.code === row.purchaseUnit)
  const choices = units.filter((u) => u.family === base?.family || u.code === row.purchaseUnit)
  const [f, setF] = useState({ quantity: '', unit: row.purchaseUnit && pu ? row.purchaseUnit : row.baseUnit, price: '', reason: mode === 'wastage' ? 'SPOILAGE' : 'FOUND_STOCK', note: '', sign: '1' })
  const set = (k: string, v: string) => setF((p) => ({ ...p, [k]: v }))
  const title = mode === 'opening' ? 'Opening stock' : mode === 'wastage' ? 'Record wastage' : 'Adjust stock'
  function submit(e: FormEvent) {
    e.preventDefault()
    if (mode === 'opening') onSave('/inventory/opening', { quantity: Number(f.quantity), unit: f.unit, unitPrice: Number(f.price) })
    else if (mode === 'wastage') onSave('/inventory/wastage', { quantity: Number(f.quantity), unit: f.unit, reasonCode: f.reason, note: f.note || undefined })
    else onSave('/inventory/adjustments', { quantity: Number(f.quantity) * Number(f.sign), unit: f.unit, reasonCode: f.reason, note: f.note || undefined })
  }
  return (
    <div className="modal" role="dialog" aria-modal="true" aria-label={title}><form className="panel stack" onSubmit={submit}>
      <h3>{title}: {row.name}</h3>
      <p className="muted">Now in stock: {qty(row.onHand, row.baseUnit)}</p>
      {mode === 'adjust' && <label>What happened<select value={f.sign} onChange={(e) => set('sign', e.target.value)}><option value="1">Add stock</option><option value="-1">Remove stock</option></select></label>}
      <label>Quantity<input required type="number" min="0" step="any" value={f.quantity} onChange={(e) => set('quantity', e.target.value)} /></label>
      <label>Unit<select value={f.unit} onChange={(e) => set('unit', e.target.value)}>{choices.map((u) => <option key={u.code} value={u.code}>{u.name}</option>)}</select></label>
      {mode === 'opening' && <label>Price you paid per {f.unit} (₹)<input required type="number" min="0" step="any" value={f.price} onChange={(e) => set('price', e.target.value)} /></label>}
      {mode !== 'opening' && <label>Reason<select value={f.reason} onChange={(e) => set('reason', e.target.value)}>{(mode === 'wastage' ? WASTE : ADJ).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></label>}
      {mode !== 'opening' && <label>Note{f.reason === 'OTHER' ? ' (required)' : ' (optional)'}<input value={f.note} maxLength={300} onChange={(e) => set('note', e.target.value)} /></label>}
      <div className="row"><button className="btn primary" type="submit" disabled={busy || !Number(f.quantity) || (mode === 'opening' && f.price === '') || (f.reason === 'OTHER' && mode !== 'opening' && !f.note.trim())}>Save</button><button className="btn" type="button" onClick={onCancel}>Cancel</button></div>
    </form></div>
  )
}

import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'

type Cat = { id: string; name: string }
type Line = { stockItemId: string; itemName: string; baseUnit: string; categoryName?: string | null; systemQty?: string | null; countedQty?: string | null; varianceQty?: string | null; varianceValue?: string | null; movedSinceFreeze?: string | null; note?: string | null }
type CountRow = { id: string; number: string; status: string; scope: string; blind: boolean; startedAt: string; items: number; counted: number; varianceValue: string }
type Count = { id: string; number: string; status: string; scope: string; blind: boolean; items: number; counted: number; varianceValue?: string | null; lines: Line[] }

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const STATUS: Record<string, string> = { IN_PROGRESS: 'Counting', SUBMITTED: 'Waiting for approval', APPROVED: 'Approved', CANCELLED: 'Cancelled' }
const send = (method: string, body: unknown = {}) => ({ method, body: JSON.stringify(body) })

/** Stock counts: count what is on the shelf, a second person approves, stock is corrected. */
export default function CountsTab({ outlet, cats }: { outlet: string; cats: Cat[] }) {
  const [list, setList] = useState<CountRow[]>([]); const [open, setOpen] = useState<Count | null>(null); const [vals, setVals] = useState<Record<string, string>>({})
  const [scope, setScope] = useState('FULL'); const [cat, setCat] = useState(''); const [blind, setBlind] = useState(false)
  const [err, setErr] = useState<string | null>(null); const [note, setNote] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const load = useCallback(() => api<CountRow[]>(`/inventory/counts?outletId=${outlet}`).then((l) => setList(Array.isArray(l) ? l : [])).catch((e) => setErr(msg(e))), [outlet])
  useEffect(() => { void load() }, [load])
  const show = (c: Count) => { setOpen(c); setVals(Object.fromEntries(c.lines.map((l) => [l.stockItemId, l.countedQty != null ? String(+l.countedQty) : '']))) }
  async function run(fn: () => Promise<Count | void>, done?: string) {
    setBusy(true); setErr(null)
    try { const c = await fn(); if (c) show(c); if (done) setNote(done); void load() } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  const saveBody = () => ({ lines: Object.entries(vals).map(([stockItemId, q]) => ({ stockItemId, quantity: q === '' ? null : q })) })
  const editable = open?.status === 'IN_PROGRESS'
  if (open) return (
    <div className="stack" aria-label="Stock count">
      <div className="row between"><h3>{open.number} · {STATUS[open.status] ?? open.status}</h3><button className="btn" onClick={() => { setOpen(null); setNote(null) }}>Back</button></div>
      {err && <div role="alert" className="alert">{err}</div>}{note && <p role="status" className="ok">{note}</p>}
      {editable && <p className="muted">Count each item in its own unit (shown next to the box). Leave a box empty if you did not count it: nothing changes for that item. {open.blind ? 'System quantities are hidden until you submit.' : ''}</p>}
      <table className="table"><thead><tr><th>Item</th>{!(open.blind && editable) && <th>In system</th>}<th>Counted</th>{!editable && <><th>Difference</th><th>Value</th><th>Moved since start</th></>}</tr></thead><tbody>{open.lines.map((l) => (
        <tr key={l.stockItemId}><td>{l.itemName}</td>{!(open.blind && editable) && <td>{+(l.systemQty ?? 0)} {l.baseUnit}</td>}
          <td>{editable ? <><input aria-label={`Counted ${l.itemName}`} inputMode="decimal" style={{ width: 90 }} value={vals[l.stockItemId] ?? ''} onChange={(e) => setVals({ ...vals, [l.stockItemId]: e.target.value })} /> {l.baseUnit}</> : l.countedQty != null ? `${+l.countedQty} ${l.baseUnit}` : 'Not counted'}</td>
          {!editable && <><td>{l.varianceQty != null ? +l.varianceQty : '—'}</td><td>{l.varianceValue != null ? rupees(l.varianceValue) : '—'}</td><td>{l.movedSinceFreeze != null && +l.movedSinceFreeze !== 0 ? +l.movedSinceFreeze : ''}</td></>}</tr>))}</tbody></table>
      {!editable && open.varianceValue != null && <p>Total difference in value: <strong>{rupees(open.varianceValue)}</strong></p>}
      <div className="row wrap">
        {editable && <><button className="btn" disabled={busy} onClick={() => run(() => api<Count>(`/inventory/counts/${open.id}/lines`, send('PUT', saveBody())), 'Saved.')}>Save</button>
          <button className="btn primary" disabled={busy} onClick={() => run(async () => { await api(`/inventory/counts/${open.id}/lines`, send('PUT', saveBody())); return api<Count>(`/inventory/counts/${open.id}/submit`, send('POST')) }, 'Submitted. A manager other than you needs to approve it.')}>Submit for approval</button></>}
        {open.status === 'SUBMITTED' && <button className="btn primary" disabled={busy} onClick={() => run(() => api<Count>(`/inventory/counts/${open.id}/approve`, send('POST')), 'Approved. Stock has been corrected.')}>Approve and correct stock</button>}
        {(editable || open.status === 'SUBMITTED') && <button className="btn" disabled={busy} onClick={() => run(() => api<Count>(`/inventory/counts/${open.id}/cancel`, send('POST')), 'Count cancelled. Nothing was changed.')}>Cancel count</button>}
      </div>
      {open.status === 'SUBMITTED' && <p className="muted">Sales or deliveries since the count started show under "Moved since start". The best time to count is before opening or after closing.</p>}
    </div>)
  return (
    <div className="stack" aria-label="Stock counts">
      {err && <div role="alert" className="alert">{err}</div>}{note && <p role="status" className="ok">{note}</p>}
      <div className="row wrap"><select aria-label="What to count" value={scope} onChange={(e) => setScope(e.target.value)}><option value="FULL">All items</option><option value="CATEGORY">One category</option></select>
        {scope === 'CATEGORY' && <select aria-label="Category" value={cat} onChange={(e) => setCat(e.target.value)}><option value="">Choose category</option>{cats.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select>}
        <label className="row"><input type="checkbox" checked={blind} onChange={(e) => setBlind(e.target.checked)} /> Hide system quantities from the counter</label>
        <button className="btn primary" disabled={busy || (scope === 'CATEGORY' && !cat)} onClick={() => run(() => api<Count>('/inventory/counts', send('POST', { outletId: outlet, scope, categoryId: scope === 'CATEGORY' ? cat : null, blind })))}>Start a count</button></div>
      {list.length === 0 ? <p className="muted">No counts yet.</p> : <table className="table"><thead><tr><th>No.</th><th>Status</th><th>Items</th><th>Counted</th><th>Difference</th><th></th></tr></thead><tbody>{list.map((c) => <tr key={c.id}><td>{c.number}</td><td>{STATUS[c.status] ?? c.status}</td><td>{c.items}</td><td>{c.counted}</td><td>{c.status === 'IN_PROGRESS' && c.blind ? '' : rupees(c.varianceValue)}</td><td><button className="btn" onClick={() => run(() => api<Count>(`/inventory/counts/${c.id}`))}>Open</button></td></tr>)}</tbody></table>}
    </div>)
}

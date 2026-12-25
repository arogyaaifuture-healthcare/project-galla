import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { Table } from '../../components/ui/Table'

type Row = { stockItemId: string; name: string; unit: string; opening: string; bought: string; transfersIn: string; transfersOut: string; used: string; wasted: string; found: string; other: string; closing: string; foundValue: string; foundPercent: string | null; needsCheck: boolean }
type Report = { from: string; to: string; missingValue: string; extraValue: string; rows: Row[] }
const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
const n = (v: string) => String(+Number(v).toFixed(2))

/** For each ingredient: what came in, what went out by recipes, waste and transfers, and what a count found that nothing else explains. */
export default function VarianceReport({ outlet }: { outlet: string }) {
  const [from, setFrom] = useState(() => { const d = new Date(); d.setDate(d.getDate() - 30); return iso(d) }); const [to, setTo] = useState(() => iso(new Date()))
  const [rep, setRep] = useState<Report | null>(null); const [err, setErr] = useState<string | null>(null); const [only, setOnly] = useState(false)
  useEffect(() => {
    setErr(null)
    api<Report>(`/inventory/reports/variance?outletId=${outlet}&from=${from}&to=${to}`).then(setRep).catch((e) => setErr(e instanceof ApiError ? e.message : 'Could not load the report.'))
  }, [outlet, from, to])
  const rows = (rep?.rows ?? []).filter((r) => !only || r.needsCheck)
  return (
    <section className="stack" aria-label="Stock variance">
      <div className="row wrap">
        <label>From <input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>To <input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
        <label className="row"><input type="checkbox" checked={only} onChange={(e) => setOnly(e.target.checked)} />Only items that need a check</label>
      </div>
      {err && <div role="alert" className="alert">{err}</div>}
      {rep && <p>Counts found <strong>{rupees(rep.missingValue)}</strong> of stock missing and <strong>{rupees(rep.extraValue)}</strong> more than expected in these dates.</p>}
      {rep && <Table<Row> rows={rows} rowKey={(r) => r.stockItemId} pageSize={15} emptyMessage="No stock movement in these dates."
        columns={[
          { key: 'name', header: 'Ingredient', render: (r) => <span><strong>{r.name}</strong>{r.needsCheck && <span className="tag bad" style={{ marginLeft: 6 }}>Check</span>}</span>, sortValue: (r) => r.name.toLowerCase() },
          { key: 'open', header: 'Start', numeric: true, render: (r) => `${n(r.opening)} ${r.unit}` },
          { key: 'bought', header: 'Bought', numeric: true, render: (r) => n(r.bought) },
          { key: 'tin', header: 'Transfer in', numeric: true, render: (r) => n(r.transfersIn) },
          { key: 'tout', header: 'Transfer out', numeric: true, render: (r) => n(r.transfersOut) },
          { key: 'used', header: 'Used by sales', numeric: true, render: (r) => n(r.used) },
          { key: 'waste', header: 'Wasted', numeric: true, render: (r) => n(r.wasted) },
          { key: 'found', header: 'Not explained', numeric: true, render: (r) => <span className={Number(r.found) < 0 ? 'tag bad' : Number(r.found) > 0 ? 'tag info' : ''}>{n(r.found)}{r.foundPercent != null && Number(r.found) !== 0 ? ` (${r.foundPercent}%)` : ''}</span>, sortValue: (r) => Number(r.foundValue) },
          { key: 'value', header: 'Worth', numeric: true, render: (r) => rupees(r.foundValue), sortValue: (r) => Number(r.foundValue) },
          { key: 'close', header: 'End', numeric: true, render: (r) => `${n(r.closing)} ${r.unit}` },
        ]} />}
      <p className="muted">Minus means stock the system expected was not on the shelf when you counted (or an adjustment took it off); plus means more was found. “Not explained” is only what counts and adjustments changed, so it is empty until you count stock. A negative item is marked Check when it is 5% or more of what was expected. Quantities are in the stock unit shown.</p>
    </section>)
}

import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { chooseOutlet } from '../../lib/outlet'
import { Table } from '../../components/ui/Table'

type Row = { outletId: string; name: string; orders: number; cancelledOrders: number; bills: number; unpaidBills: number; voidedBills: number; sales: string; collected: string }
type Overview = { from: string; to: string; outlets: number; orders: number; bills: number; sales: string; collected: string; byOutlet: Row[] }
const iso = (d: Date) => { const p = (n: number) => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}` }
const ago = (n: number) => { const d = new Date(); d.setDate(d.getDate() - n); return iso(d) }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const csvCell = (v: string | number) => '"' + String(v).replace(/"/g, '""') + '"'

/** Insights → All outlets (owner): every outlet side by side for a day or a range, with the chain total. */
export default function ChainPage() {
  const [from, setFrom] = useState(ago(0)); const [to, setTo] = useState(ago(0)); const [d, setD] = useState<Overview | null>(null); const [err, setErr] = useState<string | null>(null)
  const [which, setWhich] = useState('ALL'); const [find, setFind] = useState('')
  useEffect(() => {
    let live = true
    api<Overview>(`/reports/outlets-overview?from=${from}&to=${to}`).then((x) => { if (live) { setD(x); setErr(null) } }).catch((e) => { if (live) setErr(msg(e)) })
    return () => { live = false }
  }, [from, to])
  const preset = (a: number, b = 0) => { setFrom(ago(a)); setTo(ago(b)) }
  const picked = d ? d.byOutlet.filter((r) => (which === 'ALL' || r.outletId === which) && r.name.toLowerCase().includes(find.trim().toLowerCase())) : []
  const sum = (f: (r: Row) => number) => picked.reduce((n, r) => n + f(r), 0)
  const total = sum((r) => Number(r.sales)); const got = sum((r) => Number(r.collected))
  const one = which !== 'ALL'
  function csv() {
    if (!d) return
    const lines = [['Outlet', 'Orders', 'Bills', 'Unpaid bills', 'Cancelled orders', 'Sales', 'Collected'], ...d.byOutlet.map((r) => [r.name, r.orders, r.bills, r.unpaidBills, r.cancelledOrders, r.sales, r.collected]), ['Total', d.orders, d.bills, '', '', d.sales, d.collected]]
    const url = URL.createObjectURL(new Blob(['\ufeff' + lines.map((l) => l.map(csvCell).join(',')).join('\n')], { type: 'text/csv' })); const a = document.createElement('a'); a.href = url; a.download = `all-outlets-${from}-to-${to}.csv`; a.click(); URL.revokeObjectURL(url)
  }
  return (
    <section className="stack" aria-label="All outlets">
      <h2 style={{ margin: 0 }}>All outlets</h2>
      <p className="muted">Every outlet side by side. Sales are the bills made (voided bills left out); collected is the money received on them.</p>
      <div className="row wrap">
        <button className="btn" onClick={() => preset(0)}>Today</button><button className="btn" onClick={() => preset(1, 1)}>Yesterday</button><button className="btn" onClick={() => preset(6)}>Last 7 days</button><button className="btn" onClick={() => preset(29)}>Last 30 days</button>
        {d && d.byOutlet.length > 1 && <label>Outlet<select value={which} onChange={(e) => setWhich(e.target.value)}><option value="ALL">All outlets</option>{d.byOutlet.map((r) => <option key={r.outletId} value={r.outletId}>{r.name}</option>)}</select></label>}
        {d && d.byOutlet.length > 5 && !one && <label>Find an outlet<input type="search" value={find} onChange={(e) => setFind(e.target.value)} placeholder="Type a name" /></label>}
        <label>From<input type="date" value={from} max={to} onChange={(e) => e.target.value && setFrom(e.target.value)} /></label>
        <label>To<input type="date" value={to} min={from} onChange={(e) => e.target.value && setTo(e.target.value)} /></label>
        <button className="btn" disabled={!d} onClick={csv}>Download CSV</button>
      </div>
      {err && <div role="alert" className="alert">{err}</div>}
      {!d && !err && <p role="status" className="muted">Loading…</p>}
      {d && <>
        <div className="cards">
          <div className="card"><span>{one ? 'Sales' : 'Total sales'}</span><strong>{rupees(total.toFixed(2))}</strong></div>
          <div className="card"><span>Collected</span><strong>{rupees(got.toFixed(2))}</strong></div>
          <div className="card"><span>Orders</span><strong>{sum((r) => r.orders)}</strong></div>
          <div className="card"><span>{one ? 'Unpaid bills' : 'Outlets'}</span><strong>{one ? sum((r) => r.unpaidBills) : picked.length}</strong></div>
        </div>
        <Table rows={picked} rowKey={(r) => r.outletId} columns={[
          { key: 'name', header: 'Outlet', render: (r) => r.name, sortValue: (r) => r.name },
          { key: 'sales', header: 'Sales', render: (r) => rupees(r.sales), sortValue: (r) => Number(r.sales), numeric: true },
          { key: 'share', header: 'Share', render: (r) => (total > 0 ? Math.round((Number(r.sales) / total) * 100) + '%' : '—'), sortValue: (r) => Number(r.sales), numeric: true },
          { key: 'collected', header: 'Collected', render: (r) => rupees(r.collected), sortValue: (r) => Number(r.collected), numeric: true },
          { key: 'orders', header: 'Orders', render: (r) => r.orders, sortValue: (r) => r.orders, numeric: true },
          { key: 'unpaid', header: 'Unpaid bills', render: (r) => r.unpaidBills, sortValue: (r) => r.unpaidBills, numeric: true },
          { key: 'cancelled', header: 'Cancelled', render: (r) => r.cancelledOrders, sortValue: (r) => r.cancelledOrders, numeric: true },
          { key: 'open', header: '', render: (r) => <button className="btn" onClick={() => { chooseOutlet(r.outletId); window.location.reload() }} aria-label={`Open ${r.name}`}>Open</button> },
        ]} />
        {picked.length === 0 && <p className="muted">No outlet matches "{find}".</p>}
        <p className="muted">"Open" switches the whole app to that outlet.</p>
      </>}
    </section>)
}

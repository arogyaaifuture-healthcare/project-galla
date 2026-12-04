import { Fragment, useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { rupees, when } from '../lib/format'

type Row = { id: string; orderNo: number; date: string; createdAt: string; orderType: string; table: string | null; status: string; openedBy: string | null; items: number; subtotal: string; bills: string; billed: string; paid: string; methods: string }
type Item = { id: string; name: string; quantity: string; unitPrice: string; status: string; notes?: string | null }
type Detail = { order: { orderNo: number; status: string }; notes?: string | null; items: Item[]; kots: { id: string; kotNo: number; stationName: string; status: string }[] }
const label = (s: string) => s.toLowerCase().replace(/[_-]/g, ' ').replace(/^./, (c) => c.toUpperCase())
const today = () => new Date().toLocaleDateString('en-CA')
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Could not load orders.')

/** Order history for the owner and the manager: every order of a day range with its bills and payments; click one for the items. */
export default function OrdersPage() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [from, setFrom] = useState(today()); const [to, setTo] = useState(today())
  const [status, setStatus] = useState(''); const [type, setType] = useState(''); const [q, setQ] = useState('')
  const [rows, setRows] = useState<Row[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [open, setOpen] = useState<string | null>(null)
  const [detail, setDetail] = useState<Detail | null>(null)

  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => (l[0] ? setOutlet(l[0].id) : setError('Add an outlet first.'))).catch((e) => setError(msg(e))) }, [])
  const load = useCallback(async () => {
    if (!outlet) return
    setError(null); setRows(null)
    try { setRows(await api<Row[]>(`/reports/orders?outletId=${outlet}&from=${from}&to=${to}${status ? '&status=' + status : ''}${type ? '&type=' + type : ''}`)) } catch (e) { setError(msg(e)) }
  }, [outlet, from, to, status, type])
  useEffect(() => { void load() }, [load])

  async function toggle(id: string) {
    if (open === id) { setOpen(null); return }
    setOpen(id); setDetail(null)
    try { setDetail(await api<Detail>('/orders/' + id)) } catch (e) { setError(msg(e)) }
  }
  const needle = q.trim().toLowerCase()
  const shown = (rows ?? []).filter((r) => !needle || String(r.orderNo) === needle.replace('#', '') || r.bills.toLowerCase().includes(needle) || (r.table ?? '').toLowerCase().includes(needle) || (r.openedBy ?? '').toLowerCase().includes(needle))
  const total = shown.filter((r) => r.status !== 'CANCELLED').reduce((a, r) => a + Number(r.billed), 0)

  return (
    <section className="panel"><h2>Orders</h2>
      <p className="muted">Every order in the chosen days, with its bills and payments. Click an order to see what was ordered.</p>
      <div className="inline">
        <label>From<input type="date" value={from} max={to} onChange={(e) => e.target.value && setFrom(e.target.value)} /></label>
        <label>To<input type="date" value={to} min={from} onChange={(e) => e.target.value && setTo(e.target.value)} /></label>
        <label>Status<select value={status} onChange={(e) => setStatus(e.target.value)}><option value="">All</option><option value="OPEN">Open</option><option value="BILLED">Billed</option><option value="PAID">Paid</option><option value="CANCELLED">Cancelled</option></select></label>
        <label>Type<select value={type} onChange={(e) => setType(e.target.value)}><option value="">All</option><option value="DINE_IN">Dine in</option><option value="TAKEAWAY">Takeaway</option><option value="DELIVERY">Delivery</option></select></label>
        <label>Find<input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="order no, bill, table, staff" /></label>
      </div>
      {error && <div role="alert" className="alert">{error}</div>}
      {!rows && !error && <p role="status">Loading…</p>}
      {rows && (shown.length === 0 ? <p className="muted">No orders for these filters.</p> : <>
        <p className="muted">{shown.length} order{shown.length === 1 ? '' : 's'} · billed {rupees(total.toFixed(2))}{rows.length >= 500 ? ' · showing the latest 500, narrow the dates to see more' : ''}</p>
        <table className="grid"><thead><tr><th>Order</th><th>Time</th><th>Type</th><th>Table</th><th>Status</th><th>Items</th><th>Bill</th><th>Billed</th><th>Paid</th><th>By</th></tr></thead>
          <tbody>{shown.map((r) => <Fragment key={r.id}>
            <tr><td><button className="link" aria-expanded={open === r.id} onClick={() => void toggle(r.id)}>#{r.orderNo}</button></td><td>{when(r.createdAt)}</td><td>{label(r.orderType)}</td><td>{r.table ?? '—'}</td><td>{label(r.status)}</td><td>{r.items}</td>
              <td>{r.bills || '—'}</td><td>{rupees(r.billed)}</td><td>{rupees(r.paid)}{r.methods ? <small className="muted"> {r.methods.toLowerCase()}</small> : null}</td><td>{r.openedBy ?? '—'}</td></tr>
            {open === r.id && <tr><td colSpan={10}>{!detail ? <span role="status">Loading…</span> : <>
              <ul>{detail.items.map((i) => <li key={i.id} style={i.status === 'ACTIVE' ? undefined : { textDecoration: 'line-through' }}>{i.quantity} × {i.name} — {rupees((Number(i.unitPrice) * Number(i.quantity)).toFixed(2))}{i.status !== 'ACTIVE' ? ' (cancelled)' : ''}</li>)}</ul>
              {detail.notes && <p className="muted">Note: {detail.notes}</p>}
              {detail.kots.length > 0 && <p className="muted">Kitchen tickets: {detail.kots.map((k) => `#${k.kotNo} ${k.stationName} (${label(k.status)})`).join(', ')}</p>}</>}</td></tr>}
          </Fragment>)}</tbody></table></>)}
    </section>)
}

import { Fragment, useCallback, useEffect, useState } from 'react'
import Pagination from '../components/Pagination'
import { api, ApiError } from '../lib/api'
import { rupees, when } from '../lib/format'

type Row = { id: string; orderNo: number; date: string; createdAt: string; orderType: string; table: string | null; status: string; openedBy: string | null; items: number; subtotal: string; bills: string; billed: string; paid: string; methods: string }
type Item = { id: string; name: string; quantity: string; unitPrice: string; status: string; notes?: string | null }
type Detail = { order: { orderNo: number; status: string }; notes?: string | null; items: Item[]; kots: { id: string; kotNo: number; stationName: string; status: string }[] }
const label = (s: string) => s.toLowerCase().replace(/[_-]/g, ' ').replace(/^./, (c) => c.toUpperCase())
const today = () => new Date().toLocaleDateString('en-CA')
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Could not load orders.')
const PAGE_SIZE = 10

/** Order history for the owner and the manager: every order of a day range with its bills and payments; click one for the items. */
export default function OrdersPage() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [from, setFrom] = useState(today()); const [to, setTo] = useState(today())
  const [status, setStatus] = useState(''); const [type, setType] = useState(''); const [q, setQ] = useState('')
  const [page, setPage] = useState(1)
  const [rows, setRows] = useState<Row[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [open, setOpen] = useState<string | null>(null)
  const [detail, setDetail] = useState<Detail | null>(null)
  const [detailFailed, setDetailFailed] = useState(false)

  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => (l[0] ? setOutlet(l[0].id) : setError('Add an outlet first.'))).catch((e) => setError(msg(e))) }, [])
  const load = useCallback(async (isCurrent: () => boolean) => {
    if (!outlet) return
    setError(null); setRows(null)
    try { const result = await api<Row[]>(`/reports/orders?outletId=${outlet}&from=${from}&to=${to}${status ? '&status=' + status : ''}${type ? '&type=' + type : ''}`); if (isCurrent()) setRows(result) } catch (e) { if (isCurrent()) setError(msg(e)) }
  }, [outlet, from, to, status, type])
  useEffect(() => {
    let current = true
    void load(() => current)
    return () => { current = false }
  }, [load])

  useEffect(() => {
    if (!open) return
    let current = true
    setDetail(null); setDetailFailed(false)
    api<Detail>('/orders/' + open).then((value) => { if (current) setDetail(value) }).catch((e) => { if (current) { setDetailFailed(true); setError(msg(e)) } })
    return () => { current = false }
  }, [open])
  function toggle(id: string) { setError(null); setDetail(null); setDetailFailed(false); setOpen((current) => current === id ? null : id) }
  const needle = q.trim().toLowerCase()
  const shown = (rows ?? []).filter((r) => !needle || String(r.orderNo) === needle.replace('#', '') || r.bills.toLowerCase().includes(needle) || (r.table ?? '').toLowerCase().includes(needle) || (r.openedBy ?? '').toLowerCase().includes(needle))
  const total = shown.filter((r) => r.status !== 'CANCELLED').reduce((a, r) => a + Number(r.billed), 0)
  const currentPage = Math.min(page, Math.max(1, Math.ceil(shown.length / PAGE_SIZE)))
  const visible = shown.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE)

  return (
    <section className="panel orders-panel workspace-orders">
      <header className="orders-header workspace-heading">
        <span className="workspace-mark" aria-hidden="true">🧾</span><div><p className="workspace-eyebrow">ORDER HISTORY</p>
        <h2>Orders</h2>
        <p>Every order in the chosen days, with its bills and payments. Click an order to see what was ordered.</p></div>
      </header>
      <div className="orders-filters">
        <label>From<input type="date" value={from} max={to} onChange={(e) => { if (e.target.value) { setFrom(e.target.value); setPage(1) } }} /></label>
        <label>To<input type="date" value={to} min={from} onChange={(e) => { if (e.target.value) { setTo(e.target.value); setPage(1) } }} /></label>
        <label>Status<select value={status} onChange={(e) => { setStatus(e.target.value); setPage(1) }}><option value="">All</option><option value="OPEN">Open</option><option value="BILLED">Billed</option><option value="PAID">Paid</option><option value="CANCELLED">Cancelled</option></select></label>
        <label>Type<select value={type} onChange={(e) => { setType(e.target.value); setPage(1) }}><option value="">All</option><option value="DINE_IN">Dine in</option><option value="TAKEAWAY">Takeaway</option><option value="DELIVERY">Delivery</option></select></label>
        <label className="orders-search">Find<input type="search" value={q} onChange={(e) => { setQ(e.target.value); setPage(1) }} placeholder="Order no, bill, table, staff" /></label>
      </div>
      {error && <div role="alert" className="alert">{error}</div>}
      {!rows && !error && <p role="status" className="orders-loading">Loading orders…</p>}
      {rows && (shown.length === 0 ? <p className="muted">No orders for these filters.</p> : <>
        <div className="orders-summary">
          <p className="muted">{shown.length} order{shown.length === 1 ? '' : 's'} · billed {rupees(total.toFixed(2))}{rows.length >= 500 ? ' · showing the latest 500, narrow the dates to see more' : ''}</p>
        </div>
        <div className="orders-table-wrap">
          <table className="grid orders-table">
            <thead><tr><th>Order</th><th>Time</th><th>Type</th><th>Table</th><th>Status</th><th>Items</th><th>Bill</th><th>Billed</th><th>Paid</th><th>By</th></tr></thead>
            <tbody>{visible.map((r) => <Fragment key={r.id}>
              <tr className={`orders-row${open === r.id ? ' is-expanded' : ''}`}>
                <td><button className="orders-toggle" aria-expanded={open === r.id} aria-label={`${open === r.id ? 'Hide' : 'Show'} items for order ${r.orderNo}`} onClick={() => void toggle(r.id)}><span className="orders-chevron" aria-hidden="true">›</span>#{r.orderNo}</button></td>
                <td className="orders-time">{when(r.createdAt)}</td><td>{label(r.orderType)}</td><td>{r.table ?? '—'}</td>
                <td><span className={`orders-status status-${r.status.toLowerCase()}`}>{label(r.status)}</span></td><td>{r.items}</td>
                <td>{r.bills || '—'}</td><td className="orders-money">{rupees(r.billed)}</td><td className="orders-money">{rupees(r.paid)}{r.methods ? <small className="orders-method">{r.methods.toLowerCase()}</small> : null}</td><td>{r.openedBy ?? '—'}</td>
              </tr>
              {open === r.id && <tr className="orders-detail-row"><td colSpan={10}>
                <div className="orders-detail">
                  {!detail ? detailFailed ? <span>Order details could not be loaded.</span> : <span role="status" className="orders-loading">Loading order details…</span> : <>
                    <div className="orders-detail-heading"><strong>Order #{detail.order.orderNo} items</strong><span className={`orders-status status-${detail.order.status.toLowerCase()}`}>{label(detail.order.status)}</span></div>
                    {detail.items.length > 0 ? <div className="orders-items-wrap"><table className="orders-items-table">
                      <thead><tr><th>Item</th><th>Qty</th><th>Unit price</th><th className="orders-align-right">Amount</th><th>Status</th></tr></thead>
                      <tbody>{detail.items.map((i) => <tr key={i.id} className={i.status === 'ACTIVE' ? '' : 'is-cancelled'}>
                        <td>{i.name}{i.notes && <small className="orders-item-note">{i.notes}</small>}</td><td>{i.quantity}</td><td>{rupees(i.unitPrice)}</td>
                        <td className="orders-align-right">{rupees((Number(i.unitPrice) * Number(i.quantity)).toFixed(2))}</td><td>{label(i.status)}</td>
                      </tr>)}</tbody>
                    </table></div> : <p className="muted">No items recorded for this order.</p>}
                    {detail.notes && <p className="orders-note"><strong>Order note:</strong> {detail.notes}</p>}
                    {detail.kots.length > 0 && <p className="orders-note"><strong>Kitchen tickets:</strong> {detail.kots.map((k) => `#${k.kotNo} ${k.stationName} (${label(k.status)})`).join(', ')}</p>}
                  </>}
                </div>
              </td></tr>}
            </Fragment>)}</tbody>
          </table>
        </div>
        <Pagination page={currentPage} pageSize={PAGE_SIZE} totalItems={shown.length} label="Order history" onPageChange={setPage} />
      </>)}
    </section>)
}

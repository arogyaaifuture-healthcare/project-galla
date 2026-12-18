import ExtrasCard, { type Extras } from './ExtrasCard'
import { useCallback, useEffect, useState } from 'react'
import { api, apiBlob, ApiError } from '../lib/api'
import { rupees } from '../lib/format'

type Daily = {
  date: string; orders: number; cancelledOrders: number
  bills: { count: number; paidCount: number; unpaidCount: number; voidedCount: number; voidedAmount: string }
  sales: { subtotal: string; discounts: string; serviceCharge: string; tax: string; roundOff: string; grandTotal: string }
  collected: string; outstanding: string
  byPaymentMethod: { method: string; amount: string }[]
  byOrderType: { type: string; bills: number; amount: string }[]
  topItems: { name: string; quantity: string; amount: string }[]
  extras?: Extras | null
}
type CashierRow = { cashier: string; method: string; payments: number; amount: string }
type Hour = { hour: number; bills: number; amount: string }

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Could not load the report.')
const label = (s: string) => s.toLowerCase().replace(/[_-]/g, ' ').replace(/^./, (c) => c.toUpperCase())
const today = () => new Date().toLocaleDateString('en-CA')

export default function ReportsPage() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [date, setDate] = useState(today())
  const [data, setData] = useState<Daily | null>(null)
  const [hours, setHours] = useState<Hour[]>([])
  const [cashiers, setCashiers] = useState<CashierRow[]>([])
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    api<{ id: string }[]>('/outlets').then((l) => (l[0] ? setOutlet(l[0].id) : setError('Add an outlet first.'))).catch((e) => setError(msg(e)))
  }, [])

  const load = useCallback(async (o: string, d: string, isCurrent: () => boolean) => {
    setError(null); setData(null)
    try {
      const q = `outletId=${encodeURIComponent(o)}&date=${encodeURIComponent(d)}`
      const rq = `outletId=${encodeURIComponent(o)}&from=${d}&to=${d}`
      const [daily, hourly, byCashier] = await Promise.all([api<Daily>('/reports/daily-sales?' + q), api<Hour[]>('/reports/hourly?' + q), api<CashierRow[]>('/reports/cashier-payments?' + rq)])
      if (isCurrent()) { setData(daily); setHours(hourly); setCashiers(Array.isArray(byCashier) ? byCashier : []) }
    } catch (e) { if (isCurrent()) setError(msg(e)) }
  }, [])
  useEffect(() => {
    let current = true
    if (outlet && date) void load(outlet, date, () => current)
    return () => { current = false }
  }, [outlet, date, load])

  const download = async (report: string) => {
    if (!outlet) return
    try {
      const blob = await apiBlob(`/reports/${report}/export?format=csv&outletId=${encodeURIComponent(outlet)}&date=${encodeURIComponent(date)}&from=${encodeURIComponent(date)}&to=${encodeURIComponent(date)}`)
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a'); a.href = url; a.download = `${report}-${date}.csv`; a.click(); URL.revokeObjectURL(url)
    } catch (e) { setError(msg(e)) }
  }

  const peak = Math.max(1, ...hours.map((h) => Number(h.amount)))
  return (
    <section className="panel stack workspace-surface reports-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">📊</span><div><p className="workspace-eyebrow">DAILY INSIGHTS</p><h2>Reports</h2><p>Review sales, payments and activity for the selected day.</p></div></header>
      <div className="workspace-card reports-date"><label>Day <input type="date" value={date} max={today()} onChange={(e) => e.target.value && setDate(e.target.value)} /></label></div>
      {error && <div role="alert" className="alert">{error}</div>}
      {!error && !data && <p role="status">Loading…</p>}
      {data && (<>
        <div className="cards">
          <div className="card"><span className="muted">Orders</span><strong>{data.orders}</strong></div>
          <div className="card"><span className="muted">Sales</span><strong>{rupees(data.sales.grandTotal)}</strong></div>
          <div className="card"><span className="muted">Collected</span><strong>{rupees(data.collected)}</strong></div>
          <div className="card"><span className="muted">Outstanding</span><strong>{rupees(data.outstanding)}</strong></div>
        </div>
        <p className="workspace-card reports-bills">Bills: {data.bills.paidCount} paid · {data.bills.unpaidCount} unpaid · {data.bills.voidedCount} voided · {data.cancelledOrders} cancelled orders · Discounts {rupees(data.sales.discounts)} · Tax {rupees(data.sales.tax)}</p>
        <div className="reports-grid">
        <section className="workspace-card">
        <h3>By payment method</h3>
        {data.byPaymentMethod.length === 0 ? <p className="muted">No payments.</p> : (
          <table className="tbl"><tbody>{data.byPaymentMethod.map((m) => <tr key={m.method}><td>{label(m.method)}</td><td>{rupees(m.amount)}</td></tr>)}</tbody></table>)}
        </section><section className="workspace-card">
        <h3>By order type</h3>
        {data.byOrderType.length === 0 ? <p className="muted">No bills.</p> : (
          <table className="tbl"><tbody>{data.byOrderType.map((t) => <tr key={t.type}><td>{label(t.type)}</td><td>{t.bills} bills</td><td>{rupees(t.amount)}</td></tr>)}</tbody></table>)}
        </section><section className="workspace-card">
        <h3>Collections by cashier</h3>
        {cashiers.length === 0 ? <p className="muted">No payments taken.</p> : (
          <table className="tbl"><thead><tr><th>Cashier</th><th>Method</th><th>Payments</th><th>Amount</th></tr></thead>
            <tbody>{[...new Set(cashiers.map((c) => c.cashier))].flatMap((name) => {
              const mine = cashiers.filter((c) => c.cashier === name)
              return [...mine.map((c) => <tr key={name + c.method}><td>{name}</td><td>{label(c.method)}</td><td>{c.payments}</td><td>{rupees(c.amount)}</td></tr>),
                <tr key={name + '-total'}><td colSpan={2}><strong>{name} total</strong></td><td>{mine.reduce((a, c) => a + c.payments, 0)}</td><td><strong>{rupees(mine.reduce((a, c) => a + Number(c.amount), 0).toFixed(2))}</strong></td></tr>]
            })}</tbody></table>)}
        </section><ExtrasCard extras={data.extras} /><section className="workspace-card">
        <h3>Top items</h3>
        {data.topItems.length === 0 ? <p className="muted">No items sold.</p> : (
          <table className="tbl"><thead><tr><th>Item</th><th>Qty</th><th>Amount</th></tr></thead>
            <tbody>{data.topItems.map((i) => <tr key={i.name}><td>{i.name}</td><td>{i.quantity}</td><td>{rupees(i.amount)}</td></tr>)}</tbody></table>)}
        </section><section className="workspace-card">
        <h3>Sales by hour</h3>
        {hours.length === 0 ? <p className="muted">No sales.</p> : (
          <div className="reports-hours">{hours.map((h) => (
            <div className="reports-hour" key={h.hour}>
              <span>{String(h.hour).padStart(2, '0')}:00</span>
              <span className="reports-hour-track"><span style={{ width: `${Math.round((Number(h.amount) / peak) * 100)}%` }} /></span>
              <span>{rupees(h.amount)}</span>
            </div>))}</div>)}
        </section>
        <section className="workspace-card"><h3>Export reports</h3><div className="row">
          {['daily-sales', 'item-sales', 'payment-modes', 'cashier-payments', 'discounts', 'voids', 'hourly'].map((r) => (
            <button key={r} className="btn" onClick={() => void download(r)}>Download {label(r)} CSV</button>))}
        </div></section>
        </div>
      </>)}
    </section>)
}

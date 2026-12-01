import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import OrderScreen from './OrderScreen'
import type { Area, Outlet, OrderSummary, Table } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const STATUS: Record<string, string> = { FREE: 'Free', OCCUPIED: 'Running', BILL_PENDING: 'Bill pending' }

/** S1 table grid: tap a free table to start an order, a busy table to continue it. Takeaway and delivery orders are listed below the grid. */
export default function PosPage({ role, restaurant }: { role: string; restaurant: string }) {
  const [outlet, setOutlet] = useState<Outlet | null>(null); const [outletInfo, setOutletInfo] = useState<import('./BillSheet').BillOutlet | undefined>()
  const [areas, setAreas] = useState<Area[]>([]); const [tables, setTables] = useState<Table[]>([]); const [orders, setOrders] = useState<OrderSummary[]>([])
  const [area, setArea] = useState<string>('all'); const [open, setOpen] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null); const [loading, setLoading] = useState(true)

  const refresh = useCallback(async (o: Outlet) => {
    try {
      const [a, t, running, billed] = await Promise.all([api<Area[]>('/floor/areas?outletId=' + o.id), api<Table[]>('/floor/tables?outletId=' + o.id), api<OrderSummary[]>(`/orders?outletId=${o.id}&status=OPEN`), api<OrderSummary[]>(`/orders?outletId=${o.id}&status=BILLED`)])
      setAreas(a.filter((x) => x.active)); setTables(t.filter((x) => x.active)); setOrders([...running, ...billed])
    } catch (e) { setError(msg(e)) } finally { setLoading(false) }
  }, [])
  useEffect(() => { api<Outlet[]>('/outlets').then((l) => { if (!l.length) { setError('No outlet found for this restaurant.'); setLoading(false); return } setOutlet(l[0]); api<import('./BillSheet').BillOutlet>('/outlets/' + l[0].id).then((d) => setOutletInfo(d && !Array.isArray(d) ? d : undefined)).catch(() => undefined); return refresh(l[0]) }).catch((e) => { setError(msg(e)); setLoading(false) }) }, [refresh])
  useEffect(() => { if (!outlet || open) return; const id = window.setInterval(() => void refresh(outlet), 15000); return () => window.clearInterval(id) }, [outlet, open, refresh])

  async function start(body: Record<string, unknown>) {
    if (!outlet) return
    setError(null)
    try { const d = await api<{ order: OrderSummary }>('/orders', { method: 'POST', body: JSON.stringify({ outletId: outlet.id, ...body }) }); setOpen(d.order.id) }
    catch (e) { setError(msg(e)); await refresh(outlet) }
  }
  if (loading) return <p role="status">Loading tables…</p>
  if (open && outlet) return <OrderScreen orderId={open} outletId={outlet.id} restaurant={restaurant || outlet.name} outletInfo={outletInfo} role={role} tables={tables} onBack={() => { setOpen(null); void refresh(outlet) }} />
  const shown = tables.filter((t) => area === 'all' || t.areaId === area)
  const loose = orders.filter((o) => o.orderType !== 'DINE_IN')

  return (
    <section className="panel stack" aria-label="Tables">
      <div className="row wrap between"><h2>Tables</h2><span className="row"><button className="btn primary" onClick={() => start({ orderType: 'TAKEAWAY' })}>New takeaway</button><button className="btn" onClick={() => start({ orderType: 'DELIVERY' })}>New delivery</button></span></div>
      {error && <div role="alert" className="alert">{error}</div>}
      {tables.length === 0 ? <p className="muted">No tables yet. Add your dining areas and tables under Setup.</p> : (<>
        <div className="chips" role="group" aria-label="Areas"><button className={area === 'all' ? 'on' : ''} onClick={() => setArea('all')}>All</button>{areas.map((a) => <button key={a.id} className={area === a.id ? 'on' : ''} onClick={() => setArea(a.id)}>{a.name}</button>)}</div>
        <div className="table-grid">{shown.map((t) => (
          <button key={t.id} aria-label={`Table ${t.name}, ${STATUS[t.status]}, ${t.capacity} seats`} className={'table-card ' + t.status.toLowerCase()} onClick={() => (t.orderId ? setOpen(t.orderId) : start({ orderType: 'DINE_IN', tableId: t.id }))}>
            <strong>{t.name}</strong><span>{STATUS[t.status]}</span><small>{t.capacity} seats</small></button>))}</div></>)}
      {loose.length > 0 && <div className="stack"><h3>Takeaway and delivery</h3>{loose.map((o) => <button key={o.id} className="btn row between" onClick={() => setOpen(o.id)}><span>#{o.orderNo} · {o.orderType === 'TAKEAWAY' ? 'Takeaway' : 'Delivery'} · {o.itemCount} items</span><span>{rupees(o.subtotal)} · {o.status === 'BILLED' ? 'Bill pending' : 'Running'}</span></button>)}</div>}
    </section>
  )
}

import { useCallback, useEffect, useMemo, useState } from 'react'
import { foodIcon } from '../../lib/foodIcon'
import { api, ApiError, newIdempotencyKey } from '../../lib/api'
import { rupees } from '../../lib/format'
import BillPanel from './BillPanel'
import ItemPicker from './ItemPicker'
import OverrideDialog from './OverrideDialog'
import type { OrderDetail, PosCatalog, PosItem, Table } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const dot = (t: string) => <span className={'dot ' + t.toLowerCase()} aria-label={t === 'VEG' ? 'Veg' : t === 'NON_VEG' ? 'Non-veg' : t === 'EGG' ? 'Egg' : ''} />

/** S2 order screen: menu on the left, the running order on the right. Draft lines are editable; sent lines are locked (cancel needs a reason, and a manager PIN for non-managers). */
export default function OrderScreen({ orderId, outletId, restaurant, outletInfo, role, tables, onBack }: { orderId: string; outletId: string; restaurant: string; outletInfo?: import('./BillSheet').BillOutlet; role: string; tables: Table[]; onBack: () => void }) {
  const [order, setOrder] = useState<OrderDetail | null>(null)
  const [cat, setCat] = useState<PosCatalog | null>(null)
  const [category, setCategory] = useState<string>('all'); const [q, setQ] = useState('')
  const [picking, setPicking] = useState<PosItem | null>(null)
  const [billing, setBilling] = useState(false)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [pin, setPin] = useState<null | { reason: string; run: (token: string) => void }>(null)
  const [moving, setMoving] = useState(false)
  const canBill = ['OWNER', 'MANAGER', 'CASHIER'].includes(role)

  const load = useCallback(() => api<OrderDetail>('/orders/' + orderId).then(setOrder).catch((e) => setError(msg(e))), [orderId])
  useEffect(() => { load() }, [load])
  useEffect(() => { api<PosCatalog>('/catalog/pos?outletId=' + outletId).then(setCat).catch((e) => setError(msg(e))) }, [outletId])

  const items = useMemo(() => {
    const s = q.trim().toLowerCase()
    return (cat?.items ?? []).filter((i) => (category === 'all' || i.categoryId === category) && (!s || i.name.toLowerCase().includes(s) || (i.shortCode ?? '').toLowerCase() === s))
  }, [cat, category, q])

  async function act<T>(fn: () => Promise<T>): Promise<T | undefined> {
    setBusy(true); setError(null)
    try { return await fn() } catch (e) { setError(msg(e)); return undefined } finally { setBusy(false) }
  }
  const post = (path: string, body: unknown, headers?: Record<string, string>) => api<OrderDetail>('/orders/' + orderId + path, { method: 'POST', body: JSON.stringify(body), headers })
  const addItem = (item: PosItem, v: { variantId?: string; modifierIds: string[]; quantity: string; notes?: string }) =>
    act(async () => { setOrder(await post('/items', { menuItemId: item.id, variantId: v.variantId, modifierIds: v.modifierIds, quantity: v.quantity, notes: v.notes })); setPicking(null) })
  const tap = (i: PosItem) => { if (!i.available) return; if (i.variants.length === 0 && i.groupIds.length === 0) void addItem(i, { modifierIds: [], quantity: '1' }); else setPicking(i) }
  const send = () => act(async () => setOrder(await post('/kots', {}, { 'Idempotency-Key': newIdempotencyKey() })))
  const setQty = (id: string, quantity: string) => act(async () => setOrder(await api<OrderDetail>(`/orders/${orderId}/items/${id}`, { method: 'PATCH', body: JSON.stringify({ quantity }) })))
  const removeDraft = (id: string) => act(async () => setOrder(await api<OrderDetail>(`/orders/${orderId}/items/${id}`, { method: 'DELETE' })))

  async function cancelWith(path: string, reason: string, label: string, token?: string) {
    setBusy(true); setError(null)
    try { setOrder(await post(path, { reason }, token ? { 'X-Override-Token': token } : undefined)); if (path === '/cancel') onBack() }
    catch (e) {
      if (e instanceof ApiError && e.code === 'OVERRIDE_REQUIRED') setPin({ reason: label + ' A manager must approve it.', run: (t) => { setPin(null); void cancelWith(path, reason, label, t) } })
      else setError(msg(e))
    } finally { setBusy(false) }
  }
  const cancelLine = (id: string, name: string) => { const r = window.prompt(`Why is "${name}" being cancelled?`); if (r && r.trim()) void cancelWith(`/items/${id}/cancel`, r.trim(), `This item was already sent to the kitchen.`) }
  const cancelOrder = () => { const r = window.prompt('Why is this order being cancelled?'); if (r && r.trim()) void cancelWith('/cancel', r.trim(), 'The kitchen already has this order.') }

  if (!order) return <section className="panel">{error ? <div role="alert" className="alert">{error}</div> : <p role="status">Loading order…</p>}<button className="btn" onClick={onBack}>Back</button></section>
  const o = order.order; const drafts = order.items.filter((i) => i.status === 'ACTIVE' && !i.kotId)
  const closed = o.status === 'PAID' || o.status === 'CANCELLED'
  const free = tables.filter((t) => t.status === 'FREE' && t.active && t.id !== o.tableId)

  if (billing) return <BillPanel order={order} outletId={outletId} restaurant={restaurant} outletInfo={outletInfo} role={role} onClose={() => { setBilling(false); void load() }} onChanged={() => void load()} />

  return (
    <div className="order-screen">
      <section className="panel stack menu-side" aria-label="Menu">
        <div className="row wrap"><button className="btn" onClick={onBack}>← Tables</button><input aria-label="Search the menu" placeholder="Search name or code" value={q} onChange={(e) => setQ(e.target.value)} /></div>
        <div className="chips" role="group" aria-label="Categories"><button className={category === 'all' ? 'on' : ''} onClick={() => setCategory('all')}>All</button>{cat?.categories.map((c) => <button key={c.id} className={category === c.id ? 'on' : ''} onClick={() => setCategory(c.id)}><span className="food-icon" aria-hidden="true">{foodIcon(c.name)}</span>{c.name}</button>)}</div>
        {!cat ? <p role="status">Loading menu…</p> : items.length === 0 ? <p className="muted">No items match.</p> : (
          <div className="item-grid">{items.map((i) => <button key={i.id} className="item-tile" disabled={closed || busy || !i.available} onClick={() => tap(i)}><span className="food-icon" aria-hidden="true">{foodIcon(i.name, i.foodType)}</span>{dot(i.foodType)}<strong>{i.name}</strong><span>{i.variants.length ? 'from ' + rupees(Math.min(...i.variants.map((v) => Number(v.price))).toFixed(2)) : rupees(i.basePrice)}</span>{!i.available && <em>Not available</em>}</button>)}</div>)}
      </section>
      <section className="panel stack cart" aria-label="Order">
        <h3>#{o.orderNo} · {o.tableName ? 'Table ' + o.tableName : o.orderType === 'TAKEAWAY' ? 'Takeaway' : 'Delivery'} <small className="muted">{o.status === 'BILLED' ? 'Bill generated' : o.status.toLowerCase()}</small></h3>
        {error && <div role="alert" className="alert">{error}</div>}
        {order.items.filter((i) => i.status === 'ACTIVE').length === 0 ? <p className="muted">Tap items on the left to add them.</p> : (
          <ul className="lines">{order.items.filter((i) => i.status === 'ACTIVE').map((i) => (
            <li key={i.id}><div className="row"><span className="grow"><strong>{i.name}</strong>{i.modifiers.length > 0 && <small className="muted"> · {i.modifiers.map((m) => m.name).join(', ')}</small>}{i.notes && <small className="muted"> · “{i.notes}”</small>}</span><span>{rupees(i.lineTotal)}</span></div>
              <div className="row">{i.kotId ? <><span className="muted">{i.quantity} × · KOT {i.kotNo}{i.kitchenStatus === 'PREPARING' ? ' · Preparing' : i.kitchenStatus === 'READY' ? ' · Ready — pick up' : i.kitchenStatus === 'SERVED' ? ' · Served' : ''}</span><span className="grow" />{!closed && <button className="btn small" disabled={busy} onClick={() => cancelLine(i.id, i.name)}>Cancel item</button>}</> :
                <><button className="btn small" aria-label={'Less ' + i.name} disabled={busy || Number(i.quantity) <= 1} onClick={() => setQty(i.id, String(Number(i.quantity) - 1))}>−</button><span aria-label={'Quantity of ' + i.name}>{i.quantity}</span><button className="btn small" aria-label={'More ' + i.name} disabled={busy} onClick={() => setQty(i.id, String(Number(i.quantity) + 1))}>+</button><span className="grow" /><button className="btn small" aria-label={'Remove ' + i.name} disabled={busy} onClick={() => removeDraft(i.id)}>Remove</button></>}</div></li>))}</ul>)}
        <div className="row between"><span>Subtotal</span><strong>{rupees(o.subtotal)}</strong></div>
        {!closed && <div className="row wrap">
          <button className="btn primary" disabled={busy || drafts.length === 0 || o.status !== 'OPEN'} onClick={send}>Send to kitchen{drafts.length ? ` (${drafts.length})` : ''}</button>
          {canBill && <button className="btn primary" disabled={busy || o.itemCount === 0} onClick={() => setBilling(true)}>Bill</button>}
          {o.orderType === 'DINE_IN' && o.status === 'OPEN' && <button className="btn" disabled={busy || free.length === 0} onClick={() => setMoving((m) => !m)}>Move table</button>}
          {o.status === 'OPEN' && <button className="btn" disabled={busy} onClick={cancelOrder}>Cancel order</button>}
        </div>}
        {moving && <div className="chips" role="group" aria-label="Move to table">{free.map((t) => <button key={t.id} onClick={() => act(async () => { setOrder(await post('/transfer', { tableId: t.id })); setMoving(false) })}>{t.name}</button>)}</div>}
        {closed && <p role="status" className="ok">This order is {o.status.toLowerCase()}.</p>}
      </section>
      {picking && cat && <ItemPicker item={picking} groups={cat.groups} onAdd={(v) => addItem(picking, v)} onCancel={() => setPicking(null)} />}
      {pin && <OverrideDialog outletId={outletId} reason={pin.reason} onToken={pin.run} onCancel={() => setPin(null)} />}
    </div>
  )
}

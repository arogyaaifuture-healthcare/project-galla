import { useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { orderLabel } from './orderLabel'
import type { OrderSummary } from './types'

/** Orders Galla marked "needs a look", most often two counters that opened an order on the same table while offline. Merging puts the later order's items on the earlier one. */
export function attentionPairs(orders: OrderSummary[]): { order: OrderSummary; other: OrderSummary | null }[] {
  return orders.filter((o) => o.needsAttention).map((order) => {
    const same = order.tableId ? orders.filter((x) => x.id !== order.id && x.tableId === order.tableId && (x.status === 'OPEN' || x.status === 'BILLED')) : []
    return { order, other: same.sort((a, b) => a.createdAt.localeCompare(b.createdAt))[0] ?? null }
  })
}

export default function AttentionOrders({ orders, onChanged }: { orders: OrderSummary[]; onChanged: () => void }) {
  const [busy, setBusy] = useState(false); const [error, setError] = useState<string | null>(null)
  const rows = attentionPairs(orders)
  if (rows.length === 0) return null
  async function merge(order: OrderSummary, other: OrderSummary) {
    // the earlier order stays; the later one is folded into it
    const [keep, fold] = order.createdAt <= other.createdAt ? [order, other] : [other, order]
    setBusy(true); setError(null)
    try { await api(`/orders/${keep.id}/merge`, { method: 'POST', body: JSON.stringify({ sourceOrderId: fold.id }) }); onChanged() }
    catch (e) { setError(e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Could not merge. Please try again.') } finally { setBusy(false) }
  }
  return (
    <section className="panel stack attention-orders" aria-label="Orders that need a look">
      <h3>{rows.length} order{rows.length === 1 ? ' needs' : 's need'} a look</h3>
      {error && <div role="alert" className="alert">{error}</div>}
      <ul>{rows.map(({ order, other }) => (
        <li key={order.id}><strong>{orderLabel(order)}{order.tableName ? ` · ${order.tableName}` : ''}</strong> — {order.attentionReason ?? 'Please check this order.'}
          {other && <> <button className="btn" disabled={busy} onClick={() => void merge(order, other)}>Merge with {orderLabel(other)}</button></>}</li>))}</ul>
    </section>)
}

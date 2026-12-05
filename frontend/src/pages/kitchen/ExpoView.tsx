import { statusText, type ExpoOrder } from './model'

/** Expo: every ticket of an order together, so the person at the pass sees when the whole order is ready (plan S24b). */
export default function ExpoView({ orders, canAct, onServeAll }: { orders: ExpoOrder[]; canAct: boolean; onServeAll: (o: ExpoOrder) => void }) {
  if (orders.length === 0) return <p className="muted">No orders at the pass right now.</p>
  return (
    <div className="expo-grid">{orders.map((o) => (
      <article key={o.key} className={'expo-card' + (o.served ? ' served' : o.ready ? ' ready' : '')} aria-label={`Order ${o.orderNo}`}>
        <header><strong>Order #{o.orderNo} · {o.where}</strong>
          <span className={'expo-flag' + (o.ready ? ' ready' : '')}>{o.served ? '✓ Served' : o.ready ? '✓ All ready — pick up' : `⏱ ${o.age} min`}</span></header>
        {o.tickets.map((t) => (
          <div key={t.kotId} className="expo-ticket"><small>{t.station} · KOT #{t.kotNo}</small>
            <ul>{t.items.map((i) => <li key={i.id} className={i.status.toLowerCase()}><span><strong>{i.quantity} ×</strong> {i.name}</span><span className={'kstatus ' + i.status.toLowerCase()}>{statusText[i.status]}</span></li>)}</ul></div>))}
        {canAct && o.ready && !o.served && <button className="btn small ready-now" onClick={() => onServeAll(o)}>Serve all</button>}
      </article>))}</div>)
}

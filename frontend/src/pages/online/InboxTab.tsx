import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees, when } from '../../lib/format'
import { playActionSound } from '../../lib/actionSounds'
import { clock, isWaiting, platformLabel, secondsLeft, statusLabel, type Detail, type Order } from './model'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')
const FILTERS = [{ id: 'WAITING', label: 'Waiting' }, { id: 'ACCEPTED', label: 'In kitchen' }, { id: 'ALL', label: 'All' }]
const POLL_MS = 15_000

export default function InboxTab({ canAct, canManage, goMapping }: { canAct: boolean; canManage: boolean; goMapping: () => void }) {
  const [orders, setOrders] = useState<Order[] | null>(null)
  const [filter, setFilter] = useState('WAITING')
  const [open, setOpen] = useState<Detail | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [reason, setReason] = useState<string | null>(null)
  const [now, setNow] = useState(() => Date.now())
  const seen = useRef<Set<string> | null>(null)

  const load = useCallback(async () => {
    try {
      const list = await api<Order[]>('/integrations/orders')
      const waiting = new Set(list.filter((o) => isWaiting(o.status)).map((o) => o.id as string))
      if (seen.current && [...waiting].some((id) => !seen.current!.has(id))) playActionSound('order')
      seen.current = waiting
      setOrders(list); setError(null)
    } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => { void load(); const t = setInterval(() => void load(), POLL_MS); return () => clearInterval(t) }, [load])
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t) }, [])

  async function show(o: Order) { setError(null); setReason(null); try { setOpen(await api<Detail>('/integrations/orders/' + o.id)) } catch (e) { setError(msg(e)) } }
  async function act(path: 'accept' | 'reject' | 'status', body: object) {
    if (!open?.order?.id) return
    setBusy(true); setError(null)
    try { await api('/integrations/orders/' + open.order.id + '/' + path, { method: 'POST', body: JSON.stringify(body) }); setReason(null); await load(); setOpen(await api<Detail>('/integrations/orders/' + open.order.id)) }
    catch (e) { setError(msg(e)); await load() } finally { setBusy(false) }
  }

  const shown = (orders ?? []).filter((o) => filter === 'ALL' || (filter === 'WAITING' ? isWaiting(o.status) : o.status === 'ACCEPTED' || o.status === 'PREPARING' || o.status === 'READY'))
  const waitingCount = (orders ?? []).filter((o) => isWaiting(o.status)).length
  const o = open?.order

  return (
    <section className="panel stack online-inbox" aria-label="Online order inbox">
      <div className="online-filters" role="group" aria-label="Show">
        {FILTERS.map((f) => <button key={f.id} className={filter === f.id ? 'on' : ''} aria-pressed={filter === f.id} onClick={() => setFilter(f.id)}>{f.label}{f.id === 'WAITING' && waitingCount > 0 && <span className="online-count">{waitingCount}</span>}</button>)}
      </div>
      {error && <div role="alert" className="alert">{error}</div>}
      {!orders && !error && <p role="status">Loading…</p>}
      {orders && shown.length === 0 && <p className="muted online-empty">{filter === 'WAITING' ? 'No online orders are waiting. New orders from Zomato, Swiggy and other platforms will appear here by themselves.' : 'Nothing to show.'}</p>}
      <div className="online-split">
        <ul className="online-list">
          {shown.map((x) => {
            const left = secondsLeft(x.acceptBy, now)
            return <li key={x.id}><button className={'online-card' + (o?.id === x.id ? ' on' : '')} onClick={() => void show(x)}>
              <span className="online-card-top"><strong>{platformLabel(x.provider)}</strong><span className="online-ref">#{x.externalOrderId}</span><span className={'online-chip s-' + x.status}>{statusLabel(x.status)}</span></span>
              <span className="muted">{x.lines?.length ?? 0} item{(x.lines?.length ?? 0) === 1 ? '' : 's'} · {x.paymentMode === 'PREPAID' ? 'Paid online' : x.paymentMode === 'COD' ? 'Cash on delivery' : 'Payment unknown'}{x.providerOrderTotal ? ' · ' + rupees(x.providerOrderTotal) : ''}</span>
              {isWaiting(x.status) && <span className={'online-timer' + (left <= 30 ? ' hot' : '')} aria-label={`Accept within ${clock(left)}`}>⏱ {clock(left)}</span>}
            </button></li>
          })}
        </ul>
        {o && <article className="online-detail" aria-label="Order details">
          <h3>{platformLabel(o.provider)} · #{o.externalOrderId} <span className={'online-chip s-' + o.status}>{statusLabel(o.status)}</span></h3>
          <p className="muted">Received {o.receivedAt ? when(o.receivedAt) : ''}{o.accountName ? ' · ' + o.accountName : ''}</p>
          <table className="grid"><thead><tr><th>Item</th><th>Qty</th><th>Platform price</th><th>Galla item</th></tr></thead>
            <tbody>{(o.lines ?? []).map((l, i) => <tr key={i}><td>{l.name}</td><td>{l.quantity}</td><td>{rupees(l.unitPrice ?? '0')}</td>
              <td>{l.mapping === 'MAPPED' ? 'Mapped' : l.mapping === 'IGNORED' ? 'Ignored' : <span className="online-warn">Not mapped</span>}</td></tr>)}</tbody></table>
          {o.note && <p><strong>Customer note:</strong> {o.note}</p>}
          <p className="muted">Billed at Galla menu prices once accepted. The platform's total{o.providerOrderTotal ? ' (' + rupees(o.providerOrderTotal) + ')' : ''} is kept for matching the payout.</p>
          {canAct && (o.status === 'ACCEPTED' || o.status === 'PREPARING' || o.status === 'READY') && <div className="online-actions" role="group" aria-label="Order progress">
            {o.status === 'ACCEPTED' && <button className="btn" disabled={busy} onClick={() => void act('status', { status: 'PREPARING' })}>Mark preparing</button>}
            {(o.status === 'ACCEPTED' || o.status === 'PREPARING') && <button className="btn" disabled={busy} onClick={() => void act('status', { status: 'READY' })}>Mark ready</button>}
            {o.status === 'READY' && <button className="btn primary" disabled={busy} onClick={() => void act('status', { status: 'HANDED_OVER' })}>Handed over to rider</button>}
          </div>}
          {o.rejectReason && <p><strong>Rejected:</strong> {o.rejectReason}</p>}
          {o.cancelReason && <p><strong>Cancelled:</strong> {o.cancelReason}</p>}
          {o.autoAccepted && <p className="muted">Accepted automatically.</p>}
          {canAct && isWaiting(o.status) && (reason === null ? <div className="online-actions">
            {o.status === 'MAPPED' && <button className="btn primary" disabled={busy} onClick={() => void act('accept', {})}>Accept and send to kitchen</button>}
            {o.status === 'NEEDS_MAPPING' && (canManage ? <button className="btn primary" onClick={goMapping}>Map the items first</button> : <p className="muted">An owner or manager needs to map the items first.</p>)}
            <button className="btn" disabled={busy} onClick={() => setReason('')}>Reject…</button>
          </div> : <form className="online-actions" onSubmit={(e) => { e.preventDefault(); void act('reject', { reason: reason.trim() }) }}>
            <label>Reason for rejecting<input value={reason} onChange={(e) => setReason(e.target.value)} maxLength={200} required autoFocus /></label>
            <button className="btn primary" disabled={busy || !reason.trim()}>Reject order</button><button type="button" className="btn" onClick={() => setReason(null)}>Back</button>
          </form>)}
          {open.events && open.events.length > 0 && <details><summary>History ({open.events.length})</summary>
            <ul className="online-events">{open.events.map((e) => <li key={e.id}>{e.occurredAt ? when(e.occurredAt) : ''} · {e.direction === 'INBOUND' ? 'Platform' : e.direction === 'OUTBOUND' ? 'Sent to platform' : 'Galla'}: {statusLabel(e.status)}</li>)}</ul></details>}
        </article>}
      </div>
    </section>
  )
}

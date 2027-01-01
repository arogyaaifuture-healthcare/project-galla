import './delivery.css'
import { pollEvery } from '../../lib/poll'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { sendToPrinter } from '../../lib/printing'
import { rupees } from '../../lib/format'
import Overlay from './Overlay'
import StatusActions from './StatusActions'
import TrackModal from './TrackModal'
import RidersTab from './RidersTab'
import ChargesTab from './ChargesTab'
import { STATUS_LABEL, trackLink, type Delivery, type Rider } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
const time = (iso: string) => new Date(iso).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' })
type Group = 'pending' | 'progress' | 'done' | 'other'
const groupOf = (s: string): Group => (['PLACED', 'PREPARING', 'READY'].includes(s) ? 'pending' : ['ASSIGNED', 'PICKED_UP'].includes(s) ? 'progress' : s === 'DELIVERED' ? 'done' : 'other')
type Extra = { items: number; total: string; billId: string | null }
type Filter = 'all' | 'pending' | 'progress' | 'done'

function badge(d: Delivery): { title: string; sub: string | null; tone: string } {
  switch (d.status) {
    case 'PLACED': return { title: 'Pending', sub: 'Waiting to start', tone: 'pending' }
    case 'PREPARING': return { title: 'Pending', sub: 'Preparing…', tone: 'pending' }
    case 'READY': return { title: 'Pending', sub: 'Ready for pickup', tone: 'pending' }
    case 'ASSIGNED': return { title: 'Rider assigned', sub: d.riderName, tone: 'progress' }
    case 'PICKED_UP': return { title: 'Out for Delivery', sub: d.etaMinutes != null ? `ETA: ${d.etaMinutes} min` : null, tone: 'progress' }
    case 'DELIVERED': { const t = d.timeline.find((x) => x.status === 'DELIVERED'); return { title: 'Delivered', sub: t ? time(t.at) : null, tone: 'done' } }
    default: return { title: STATUS_LABEL[d.status] ?? d.status, sub: null, tone: 'other' }
  }
}

export default function BoardTab({ outletId, canOverride, boss, isOwner }: { outletId: string; canOverride: boolean; boss: boolean; isOwner: boolean }) {
  const [rows, setRows] = useState<Delivery[]>([]); const [riders, setRiders] = useState<Rider[]>([]); const [extra, setExtra] = useState<Record<string, Extra>>({})
  const [filter, setFilter] = useState<Filter>('all'); const [q, setQ] = useState(''); const [error, setError] = useState<string | null>(null); const [copied, setCopied] = useState<string | null>(null)
  const [dialog, setDialog] = useState<{ kind: 'view' | 'status' | 'track'; id: string } | { kind: 'riders' | 'charges' } | null>(null)
  const [menuOpen, setMenuOpen] = useState(false); const menuRef = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!menuOpen) return
    const off = (e: MouseEvent) => { if (menuRef.current && !menuRef.current.contains(e.target as Node)) setMenuOpen(false) }
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') setMenuOpen(false) }
    document.addEventListener('mousedown', off); document.addEventListener('keydown', esc)
    return () => { document.removeEventListener('mousedown', off); document.removeEventListener('keydown', esc) }
  }, [menuOpen])
  const [note, setNote] = useState<string | null>(null); const asked = useRef(new Set<string>())
  const load = useCallback(async () => {
    try {
      const [a, r, rd] = await Promise.all([api<Delivery[]>(`/deliveries?outletId=${outletId}&scope=active`), api<Delivery[]>(`/deliveries?outletId=${outletId}&scope=recent`), api<Rider[]>('/riders?outletId=' + outletId)])
      const seen = new Set<string>(); const all = [...a, ...r].filter((x) => (seen.has(x.id) ? false : (seen.add(x.id), true)))
      setRows(all.sort((x, y) => Date.parse(y.createdAt) - Date.parse(x.createdAt))); setRiders(rd); setError(null)
    } catch (e) { setError(msg(e)) }
  }, [outletId])
  useEffect(() => { void load(); return pollEvery(() => void load(), 15000) }, [load])
  // item count and bill amount for each order, asked once per order
  useEffect(() => {
    rows.forEach((d) => {
      if (asked.current.has(d.orderId)) return
      asked.current.add(d.orderId)
      void Promise.all([api<{ items: { status: string; quantity: string }[]; order: { subtotal: string } }>('/orders/' + d.orderId), api<{ id: string; status: string; grandTotal: string }[]>(`/orders/${d.orderId}/bills`).catch(() => [])])
        .then(([o, bills]) => {
          const live = bills.filter((b) => b.status !== 'VOID')
          const total = live.length ? live.reduce((s, b) => s + Number(b.grandTotal), 0).toFixed(2) : o.order.subtotal
          setExtra((m) => ({ ...m, [d.orderId]: { items: o.items.filter((i) => i.status === 'ACTIVE').reduce((n, i) => n + (Number(i.quantity) || 0), 0), total, billId: live.length ? live[live.length - 1].id : null } }))
        }).catch(() => { asked.current.delete(d.orderId) })
    })
  }, [rows])
  const counts = useMemo(() => ({ all: rows.length, pending: rows.filter((d) => groupOf(d.status) === 'pending').length, progress: rows.filter((d) => groupOf(d.status) === 'progress').length, done: rows.filter((d) => groupOf(d.status) === 'done').length }), [rows])
  const shown = rows.filter((d) => (filter === 'all' || groupOf(d.status) === filter) && (!q.trim() || `${d.orderNo} ${d.customerName} ${d.customerPhone} ${d.addressText}`.toLowerCase().includes(q.trim().toLowerCase())))
  const cur = dialog && 'id' in dialog ? rows.find((d) => d.id === dialog.id) : undefined
  async function copy(d: Delivery) { try { await navigator.clipboard.writeText(trackLink(d.trackingToken)); setCopied(d.id) } catch { window.prompt('Copy this tracking link', trackLink(d.trackingToken)) } }
  async function override(d: Delivery) {
    const c = window.prompt('Delivery charge for this order (₹). Enter 0 to waive. Leave empty to go back to the normal rules.'); if (c === null) return
    const reason = window.prompt('Reason (at least 5 characters)'); if (!reason || reason.trim().length < 5) return
    try { await api(`/deliveries/${d.id}/charge-override`, { method: 'POST', body: JSON.stringify({ charge: c.trim() === '' ? null : c.trim(), reason: reason.trim() }) }); await load() } catch (e) { setError(msg(e)) }
  }
  async function reprint(d: Delivery) { const b = extra[d.orderId]?.billId; if (!b) return; try { setNote(await sendToPrinter('bills', b, { duplicate: true })) } catch (e) { setError(msg(e)) } }
  const detailsOf = (cur: Delivery) => (
<div className="stack">
            <p><strong>{cur.customerName}</strong> · <a href={`tel:${cur.customerPhone}`}>{cur.customerPhone}</a>{cur.partnerOrder ? ` · ${cur.partnerName ?? 'Partner'}${cur.externalRef ? ' ' + cur.externalRef : ''}` : ''}</p>
            <p>{cur.addressText}{cur.distanceKm ? ` · ${cur.distanceKm} km` : ''}{cur.chargeOverride ? ` · charge set to ${rupees(cur.chargeOverride)}` : ''}</p>
            <p>{cur.riderName ? `Rider ${cur.riderName}${cur.riderType === 'PARTNER' ? ' (partner: no live location)' : ''}` : 'No rider yet'}</p>
            <p className="muted">{cur.timeline.map((t) => `${STATUS_LABEL[t.status] ?? t.status} ${time(t.at)}${t.note ? ' (' + t.note + ')' : ''}`).join(' → ')}</p>
            <div className="row wrap">
              <button className="btn" onClick={() => void copy(cur)}>{copied === cur.id ? 'Link copied' : 'Copy tracking link'}</button>
              {canOverride && ['PLACED', 'PREPARING', 'READY', 'ASSIGNED', 'PICKED_UP'].includes(cur.status) && !cur.partnerOrder && <button className="btn" onClick={() => void override(cur)}>Set charge</button>}
            </div>
          </div>
  )
  const tabs: [Filter, string, string][] = [['all', 'All Orders', '🛵'], ['pending', 'Pending', '⏳'], ['progress', 'In Progress', '🛵'], ['done', 'Delivered', '✔']]
  return (
    <section className="dl-page" aria-label="Delivery board">
      <header className="dl-hero">
        <svg className="dl-hero-art" viewBox="0 0 160 110" aria-hidden="true"><ellipse cx="80" cy="100" rx="64" ry="6" fill="#f3c9a8" opacity=".6" /><circle cx="40" cy="84" r="15" fill="#2b2b33" /><circle cx="40" cy="84" r="7" fill="#f3c9a8" /><circle cx="126" cy="84" r="15" fill="#2b2b33" /><circle cx="126" cy="84" r="7" fill="#f3c9a8" /><path d="M40 84h22l10-30h30l10 30" fill="none" stroke="#e8590c" strokeWidth="7" strokeLinecap="round" strokeLinejoin="round" /><rect x="18" y="36" width="44" height="32" rx="6" fill="#f97316" /><rect x="24" y="42" width="32" height="6" rx="3" fill="#fff" opacity=".8" /><circle cx="92" cy="28" r="10" fill="#f2b48b" /><path d="M82 24a10 10 0 0 1 20 0z" fill="#e8590c" /><path d="M84 40l8 24h16l4-20" fill="#3b82f6" opacity=".85" /></svg>
        <div className="dl-hero-text"><h2>Delivery Orders</h2><p>Manage and process your delivery orders</p></div>
        <div className="dl-stats" aria-label="Delivery summary">
          <div><span className="dl-dot o">⏳</span><small>Pending</small><strong>{counts.pending}</strong></div>
          <div><span className="dl-dot b">🛵</span><small className="blue">In Progress</small><strong>{counts.progress}</strong></div>
          <div><span className="dl-dot g">✔</span><small>Delivered</small><strong>{counts.done}</strong></div>
        </div>
      </header>
      {error && <div role="alert" className="alert">{error}</div>}
      {note && <p role="status" className="ok">{note}</p>}
      <div className="dl-bar">
        <div className="dl-pills" role="group" aria-label="Show">
          {tabs.map(([id, label, ico]) => <button key={id} type="button" className={'dl-pill' + (filter === id ? ' on' : '')} aria-pressed={filter === id} onClick={() => setFilter(id)}><span aria-hidden="true">{ico}</span>{label} ({counts[id]})</button>)}
          {boss && (
            <div className="dl-menu" ref={menuRef}>
              <button type="button" className="dl-pill add" aria-haspopup="menu" aria-expanded={menuOpen} onClick={() => setMenuOpen(o => !o)}><span aria-hidden="true">⚙</span>Riders &amp; charges<span aria-hidden="true">▾</span></button>
              {menuOpen && (
                <ul className="dl-menu-list" role="menu">
                  <li role="none"><button type="button" role="menuitem" onClick={() => { setMenuOpen(false); setDialog({ kind: 'riders' }) }}>🛵 Riders</button></li>
                  <li role="none"><button type="button" role="menuitem" onClick={() => { setMenuOpen(false); setDialog({ kind: 'charges' }) }}>₹ Delivery charges</button></li>
                </ul>
              )}
            </div>
          )}
        </div>
        <label className="dl-search"><span aria-hidden="true">🔍</span><input aria-label="Search deliveries" placeholder="Search by order no. or customer…" value={q} onChange={(e) => setQ(e.target.value)} /></label>
        <button type="button" className="dl-refresh" aria-label="Refresh" title="Refresh" onClick={() => void load()}>↻</button>
      </div>
      {shown.length === 0 ? <p className="muted dl-empty">{rows.length === 0 ? 'No deliveries on now. Add an address to a delivery order in Billing and it appears here.' : 'No deliveries match.'}</p> : (
        <ul className="plain dl-list">{shown.map((d) => {
          const b = badge(d); const x = extra[d.orderId]; const g = groupOf(d.status)
          return (
            <li key={d.id} className="dl-row" aria-label={`Delivery order ${d.orderNo}`}>
              <div className="dl-c dl-no"><strong>#{d.orderNo}</strong><span>🕒 {time(d.createdAt)}</span></div>
              <div className="dl-c dl-who"><strong>👤 {d.customerName}</strong><span>📍 {d.addressText}</span></div>
              <div className="dl-c dl-amt"><strong>{x ? `${x.items} ${x.items === 1 ? 'Item' : 'Items'}` : '…'}</strong><span>{x ? rupees(x.total) : ''}</span></div>
              <div className={'dl-badge ' + b.tone}><strong>{b.title}</strong>{b.sub && <small>{b.sub}</small>}</div>
              <div className="dl-acts">
                {g === 'progress' ? <button className="btn primary" onClick={() => setDialog({ kind: 'track', id: d.id })}>📍 Track Order</button> : <button className={'btn' + (g === 'pending' ? ' primary' : '')} onClick={() => setDialog({ kind: 'view', id: d.id })}>👁 View Details</button>}
                {g === 'done' ? <button className="btn" disabled={!x?.billId} onClick={() => void reprint(d)}>🖨 Reprint Bill</button> : g === 'other' ? null : <button className="btn" onClick={() => setDialog({ kind: 'status', id: d.id })}>↻ Update Status</button>}
              </div>
            </li>)
        })}</ul>)}
      <p className="muted dl-foot">{shown.length > 0 ? 'No more delivery orders. New delivery orders will appear here.' : ''}</p>
      {dialog?.kind === 'view' && cur && (
        <Overlay title={`Order #${cur.orderNo}`} onClose={() => setDialog(null)}>
          {detailsOf(cur)}
        </Overlay>)}
      {dialog?.kind === 'status' && cur && <Overlay title={`Update status · #${cur.orderNo}`} onClose={() => setDialog(null)}><p className="muted">{badge(cur).title}{badge(cur).sub ? ' · ' + badge(cur).sub : ''}</p><StatusActions d={cur} riders={riders} onDone={async () => { await load() }} /><hr />{detailsOf(cur)}</Overlay>}
      {dialog?.kind === 'track' && cur && <Overlay title={`Track order #${cur.orderNo}`} wide onClose={() => setDialog(null)}><TrackModal d={cur} /></Overlay>}
      {dialog?.kind === 'riders' && boss && <Overlay title="Riders" wide onClose={() => { setDialog(null); void load() }}><RidersTab outletId={outletId} /></Overlay>}
      {dialog?.kind === 'charges' && boss && <Overlay title="Delivery charges" wide onClose={() => setDialog(null)}><ChargesTab outletId={outletId} canEdit={isOwner} /></Overlay>}
    </section>
  )
}

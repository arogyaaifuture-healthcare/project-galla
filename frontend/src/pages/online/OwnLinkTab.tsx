import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees, when } from '../../lib/format'
import { playActionSound } from '../../lib/actionSounds'
import Qr from '../../ui/Qr'
import OrderDirectCards from './OrderDirectCards'
import './orderdirect.css'

type Line = { name: string; variant?: string | null; quantity: string; notes?: string | null }
type Pending = { id: string; type: string; name: string; phone: string; address?: string | null; note?: string | null; estimate: string; createdAt: string; lines: Line[] }
type Settings = { slug: string; enabled: boolean; acceptsTakeaway: boolean; acceptsDelivery: boolean; minOrder: string; prepMinutes: number; openFrom?: string | null; openTo?: string | null; paused: boolean; message?: string | null; autoAccept?: boolean }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')
const linkOf = (slug: string) => `${window.location.origin}/order/${slug}`

/** Orders that customers send from the restaurant's own link (no commission), and, for owners and managers, the switch and settings for that link. */
export default function OwnLinkTab({ canAct, canManage }: { canAct: boolean; canManage: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [orders, setOrders] = useState<Pending[] | null>(null)
  const [set, setSet] = useState<Settings | null>(null)
  const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [rejecting, setRejecting] = useState<string | null>(null); const [reason, setReason] = useState('')
  const [shopName, setShopName] = useState('')
  const seen = useRef<Set<string> | null>(null)

  const load = useCallback(async (o: string) => {
    try {
      const list = await api<Pending[]>(`/own-orders?outletId=${o}`)
      const ids = new Set(list.map((x) => x.id)); if (seen.current && [...ids].some((i) => !seen.current!.has(i))) playActionSound('order'); seen.current = ids
      setOrders(list); setError(null)
    } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => {
    let live = true
    api<{ id: string; name?: string }[]>('/outlets').then(async (l) => {
      const o = l[0]?.id; if (!o || !live) return; setOutlet(o); setShopName(l[0]?.name ?? '')
      if (canManage) setSet(await api<Settings>(`/outlets/${o}/ordering-page`))
      await load(o)
    }).catch((e) => { if (live) setError(msg(e)) })
    return () => { live = false }
  }, [canManage, load])
  useEffect(() => { if (!outlet) return; const t = setInterval(() => void load(outlet), 15000); return () => clearInterval(t) }, [outlet, load])

  async function decide(id: string, path: 'accept' | 'reject', body?: object) {
    setBusy(true); setError(null); setOk(null)
    try { await api(`/own-orders/${id}/${path}`, { method: 'POST', body: body ? JSON.stringify(body) : undefined }); setRejecting(null); setReason(''); if (outlet) await load(outlet); setOk(path === 'accept' ? 'Accepted and sent to the kitchen.' : 'Turned down.') }
    catch (e) { setError(msg(e)); if (outlet) await load(outlet) } finally { setBusy(false) }
  }
  async function save() {
    if (!outlet || !set) return
    setBusy(true); setError(null); setOk(null)
    try { setSet(await api<Settings>(`/outlets/${outlet}/ordering-page`, { method: 'PUT', body: JSON.stringify({ ...set, openFrom: set.openFrom || undefined, openTo: set.openTo || undefined, message: set.message || undefined }) })); setOk('Saved.') }
    catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  const upd = (p: Partial<Settings>) => set && setSet({ ...set, ...p })

  return (
    <div className="stack">
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <div role="status" className="banner">{ok}</div>}
      <section className="panel stack">
        <h3>Orders from your own link</h3>
        {orders === null ? <p className="muted" role="status">Loading…</p> : orders.length === 0 ? <p className="muted">No orders waiting.</p> : (
          <ul className="plain" style={{ display: 'grid', gap: 10 }}>{orders.map((o) => (
            <li key={o.id} className="panel stack">
              <div className="row between"><strong>{o.type === 'DELIVERY' ? 'Delivery' : 'Pickup'} · {o.name}</strong><span className="muted">{when(o.createdAt)}</span></div>
              <p>Phone <a href={`tel:${o.phone}`}>{o.phone}</a>{o.address ? <><br />Address: {o.address}</> : null}{o.note ? <><br />Note: {o.note}</> : null}</p>
              <ul>{o.lines.map((l, i) => <li key={i}>{l.quantity} × {l.name}{l.variant ? ` (${l.variant})` : ''}{l.notes ? ` — ${l.notes}` : ''}</li>)}</ul>
              <p>About {rupees(o.estimate)} at menu prices. The bill adds tax and any delivery charge. The customer pays you on {o.type === 'DELIVERY' ? 'delivery' : 'pickup'}.</p>
              {canAct && (rejecting === o.id ? (
                <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
                  <label>Reason (the customer will not see it)<input value={reason} maxLength={200} onChange={(e) => setReason(e.target.value)} /></label>
                  <button className="btn" disabled={busy || reason.trim().length < 3} onClick={() => void decide(o.id, 'reject', { reason: reason.trim() })}>Turn down</button>
                  <button className="btn ghost" onClick={() => setRejecting(null)}>Cancel</button>
                </div>) : (
                <div className="row" style={{ gap: 8 }}><button className="btn primary" disabled={busy} onClick={() => void decide(o.id, 'accept')}>Accept and send to kitchen</button><button className="btn" disabled={busy} onClick={() => { setRejecting(o.id); setReason('') }}>Turn down</button></div>))}
            </li>))}</ul>)}
      </section>

      {canManage && set && (
        <section className="panel stack">
          <h3>Your ordering link</h3>
          <p className="muted">Customers open the link or scan the code, choose items, give their name and number, and the order lands here for you to accept. They pay you directly, so there is no commission. Orders are never sent to the kitchen until a person accepts them.</p>
          <label className="row" style={{ gap: 8 }}><input type="checkbox" checked={set.enabled} onChange={(e) => upd({ enabled: e.target.checked })} /> Online ordering is on</label>
          <label>Link name<input value={set.slug} maxLength={40} placeholder="chosen for you when you save" onChange={(e) => upd({ slug: e.target.value.toLowerCase() })} /></label>
          {set.slug && <div className="row" style={{ gap: 16, flexWrap: 'wrap', alignItems: 'center' }}>
            <div><p>Your link:</p><p><a href={linkOf(set.slug)} target="_blank" rel="noreferrer">{linkOf(set.slug)}</a></p>
              <button type="button" className="btn" onClick={() => void navigator.clipboard?.writeText(linkOf(set.slug))}>Copy link</button></div>
            <Qr value={linkOf(set.slug)} size={140} label="QR code for your ordering link" /></div>}
          <div className="row" style={{ gap: 16, flexWrap: 'wrap' }}>
            <label className="row" style={{ gap: 6 }}><input type="checkbox" checked={set.acceptsTakeaway} onChange={(e) => upd({ acceptsTakeaway: e.target.checked })} /> Pickup</label>
            <label className="row" style={{ gap: 6 }}><input type="checkbox" checked={set.acceptsDelivery} onChange={(e) => upd({ acceptsDelivery: e.target.checked })} /> Home delivery</label>
            <label className="row" style={{ gap: 6 }}><input type="checkbox" checked={set.paused} onChange={(e) => upd({ paused: e.target.checked })} /> Pause orders for now</label>
            <label className="row" style={{ gap: 6 }}><input type="checkbox" checked={!!set.autoAccept} onChange={(e) => upd({ autoAccept: e.target.checked })} /> Accept orders automatically</label>
          </div>
          {set.autoAccept && <p className="muted">Each order goes straight to the kitchen with no one confirming it first. Use it only while the kitchen watches its screen. If an item is off or something fails, the order simply waits for you to accept it.</p>}
          <div className="row" style={{ gap: 12, flexWrap: 'wrap' }}>
            <label>Minimum order (₹)<input inputMode="decimal" value={set.minOrder} onChange={(e) => upd({ minOrder: e.target.value })} /></label>
            <label>Ready in (minutes)<input type="number" min={5} max={240} value={set.prepMinutes} onChange={(e) => upd({ prepMinutes: Number(e.target.value) })} /></label>
            <label>Take orders from<input type="time" value={set.openFrom ?? ''} onChange={(e) => upd({ openFrom: e.target.value || null })} /></label>
            <label>until<input type="time" value={set.openTo ?? ''} onChange={(e) => upd({ openTo: e.target.value || null })} /></label>
          </div>
          <p className="muted">Leave the times empty to take orders whenever the link is on. The times use your outlet's clock.</p>
          <label>Message for customers (optional)<input value={set.message ?? ''} maxLength={200} onChange={(e) => upd({ message: e.target.value })} /></label>
          <div className="row"><button className="btn primary" disabled={busy} onClick={() => void save()}>Save</button></div>
        </section>)}
      {canManage && set?.slug && set.enabled && <OrderDirectCards link={linkOf(set.slug)} restaurant={shopName} />}
    </div>
  )
}

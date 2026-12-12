import { useEffect, useState } from 'react'
import { api, ApiError, newIdempotencyKey } from '../../lib/api'
import { rupees } from '../../lib/format'
import OverrideDialog from './OverrideDialog'
import type { CreditNote } from './CreditNoteSheet'

type Reason = { id: string; code: string; label: string; active: boolean }
type RLine = { billLineId: string; lineNo: number; type: string; name: string; quantity: string; refundedQuantity: string; remainingQuantity: string; unitPrice: string; lineTotal: string; refundedTotal: string }
type Refundable = { billNumber: string; grandTotal: string; refundedTotal: string; remainingTotal: string; paidWith: string[]; lines: RLine[] }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** Give money back for part or all of a paid bill. The result is a credit note; the bill itself is never changed. Needs the internet. */
export default function RefundDialog({ billId, outletId, role, onDone, onCancel }: { billId: string; outletId: string; role: string; onDone: (n: CreditNote) => void; onCancel: () => void }) {
  const [data, setData] = useState<Refundable | null>(null)
  const [reasons, setReasons] = useState<Reason[]>([])
  const [qty, setQty] = useState<Record<string, string>>({}); const [restock, setRestock] = useState<Record<string, boolean>>({})
  const [code, setCode] = useState(''); const [why, setWhy] = useState(''); const [method, setMethod] = useState<'CASH' | 'CARD' | 'UPI' | 'OTHER'>('CASH'); const [ref, setRef] = useState('')
  const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false); const [pin, setPin] = useState(false)
  useEffect(() => {
    let live = true
    Promise.all([api<Refundable>(`/bills/${billId}/refundable`), api<Reason[]>('/reason-codes?kind=REFUND')]).then(([d, r]) => {
      if (!live) return
      setData(d); setReasons(r.filter((x) => x.active))
      const first = d.paidWith.find((m) => m === 'CASH' || m === 'CARD' || m === 'UPI')
      if (first) setMethod(first as 'CASH' | 'CARD' | 'UPI')
    }).catch((e) => { if (live) setErr(msg(e)) })
    return () => { live = false }
  }, [billId])
  const chosen = data ? data.lines.filter((l) => Number(qty[l.billLineId] || 0) > 0) : []
  const over = data ? data.lines.find((l) => Number(qty[l.billLineId] || 0) > Number(l.remainingQuantity)) : undefined
  const needRef = method !== 'CASH'
  const ready = chosen.length > 0 && !over && !!code && why.trim().length >= 5 && (!needRef || ref.trim().length > 0)
  async function send(token?: string) {
    setBusy(true); setErr(null)
    try {
      const n = await api<CreditNote>(`/bills/${billId}/credit-notes`, { method: 'POST', headers: { 'Idempotency-Key': newIdempotencyKey(), ...(token ? { 'X-Override-Token': token } : {}) },
        body: JSON.stringify({ reasonCode: code, reason: why.trim(), refundMethod: method, ...(needRef ? { refundReference: ref.trim() } : {}), lines: chosen.map((l) => ({ billLineId: l.billLineId, quantity: qty[l.billLineId], restock: !!restock[l.billLineId] })) }) })
      onDone(n)
    } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  function submit() { if (role === 'CASHIER') setPin(true); else void send() }
  return (
    <div className="modal" role="dialog" aria-modal="true" aria-labelledby="rf-title">
      <div className="panel stack">
        <h3 id="rf-title">Refund {data ? data.billNumber : ''}</h3>
        {err && <div role="alert" className="alert">{err}</div>}
        {!data ? (!err && <p>Loading…</p>) : (<>
          <p className="muted">Bill {rupees(data.grandTotal)} · already refunded {rupees(data.refundedTotal)} · left {rupees(data.remainingTotal)}. Type how many of each item to give back.</p>
          <ul className="plain">{data.lines.map((l) => {
            const left = Number(l.remainingQuantity)
            return (
              <li key={l.billLineId} className="row between wrap">
                <span>{l.name} <span className="muted">(sold {l.quantity}, left {l.remainingQuantity})</span></span>
                <span className="row">
                  <input aria-label={`Refund quantity for ${l.name}`} value={qty[l.billLineId] ?? ''} disabled={left <= 0} inputMode="decimal" size={5} onChange={(e) => setQty({ ...qty, [l.billLineId]: e.target.value.replace(/[^\d.]/g, '') })} />
                  <button type="button" className="btn" disabled={left <= 0} onClick={() => setQty({ ...qty, [l.billLineId]: l.remainingQuantity })}>All</button>
                  <label><input type="checkbox" aria-label={`Put ${l.name} back in stock`} checked={!!restock[l.billLineId]} onChange={(e) => setRestock({ ...restock, [l.billLineId]: e.target.checked })} /> back in stock</label>
                </span>
              </li>)
          })}</ul>
          {over && <div role="alert" className="alert">Only {over.remainingQuantity} of {over.name} can be refunded.</div>}
          <label>Why<select value={code} onChange={(e) => setCode(e.target.value)}><option value="">Choose a reason</option>{reasons.map((r) => <option key={r.code} value={r.code}>{r.label}</option>)}</select></label>
          <label>Details (at least 5 characters)<input value={why} maxLength={300} onChange={(e) => setWhy(e.target.value)} /></label>
          <div className="seg" role="group" aria-label="Refund method">
            {(['CASH', 'CARD', 'UPI', 'OTHER'] as const).map((m) => <button key={m} type="button" className={method === m ? 'on' : ''} aria-pressed={method === m} onClick={() => setMethod(m)}>{m === 'CASH' ? 'Cash from drawer' : m === 'CARD' ? 'Card' : m === 'UPI' ? 'UPI' : 'Other'}</button>)}
          </div>
          {needRef && <label>Reference of the refund you made<input value={ref} maxLength={60} onChange={(e) => setRef(e.target.value)} /><span className="muted">Galla does not send card or UPI money back. Refund it in your card or UPI app, then type the reference here.</span></label>}
          <div className="row"><button className="btn primary" disabled={busy || !ready} onClick={submit}>{busy ? 'Saving…' : 'Issue credit note'}</button><button className="btn" type="button" onClick={onCancel}>Cancel</button></div>
        </>)}
        {!data && err && <button className="btn" onClick={onCancel}>Close</button>}
      </div>
      {pin && <OverrideDialog outletId={outletId} reason="A refund needs a manager. Ask a manager to enter their PIN." onToken={(t) => { setPin(false); void send(t) }} onCancel={() => setPin(false)} />}
    </div>
  )
}

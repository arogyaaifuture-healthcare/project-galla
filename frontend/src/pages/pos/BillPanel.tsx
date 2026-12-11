import { useCallback, useEffect, useMemo, useState } from 'react'
import { sendToPrinter } from '../../lib/printing'
import { api, ApiError, newIdempotencyKey } from '../../lib/api'
import { rupees } from '../../lib/format'
import { playActionSound } from '../../lib/actionSounds'
import { equalShares } from './money'
import OverrideDialog from './OverrideDialog'
import UpiPanel from './UpiPanel'
import ShareBillCard from './ShareBillCard'
import BillSheet, { type BillOutlet } from './BillSheet'
import type { Bill, BillInput, BillPreview, OrderDetail } from './types'
import { orderLabel } from './orderLabel'
import { NEEDS_INTERNET_HINT, useNoInternet } from '../../lib/offline/useNoInternet'

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** S3 bill review + S4 payment. Step 1 shows the preview (what generate will store); step 2 takes payments for the generated bill. */
export default function BillPanel({ order, outletId, restaurant, outletInfo, role, onClose, onChanged }: { order: OrderDetail; outletId: string; restaurant: string; outletInfo?: BillOutlet; role: string; onClose: () => void; onChanged: () => void }) {
  const orderId = order.order.id
  const [bills, setBills] = useState<Bill[]>([])
  const [billsLoaded, setBillsLoaded] = useState(false)
  const [active, setActive] = useState<Bill | null>(null)
  const [picked, setPicked] = useState<Set<string>>(new Set())
  const [dtype, setDtype] = useState<'' | 'PERCENT' | 'AMOUNT'>('')
  const [dvalue, setDvalue] = useState(''); const [dreason, setDreason] = useState('')
  const [guest, setGuest] = useState(''); const [phone, setPhone] = useState('')
  const [preview, setPreview] = useState<BillPreview | null>(null)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [needPin, setNeedPin] = useState<null | ((t: string) => void)>(null)

  const loadBills = useCallback(() => {
    setBillsLoaded(false); setError(null)
    return api<Bill[]>(`/orders/${orderId}/bills`).then((list) => { setBills(list); setBillsLoaded(true) }).catch((e) => setError(msg(e)))
  }, [orderId])
  useEffect(() => { loadBills() }, [loadBills])
  const billedIds = useMemo(() => new Set(bills.filter((b) => b.status !== 'VOID').flatMap((b) => b.lines.map((l) => l.orderItemId).filter(Boolean) as string[])), [bills])
  const unbilled = order.items.filter((i) => i.status === 'ACTIVE' && !billedIds.has(i.id))
  useEffect(() => { if (billsLoaded) setPicked(new Set(unbilled.map((i) => i.id))) /* eslint-disable-next-line react-hooks/exhaustive-deps */ }, [billsLoaded, bills, order.items.length])

  const input = useCallback((): BillInput => ({
    orderItemIds: picked.size === unbilled.length ? undefined : [...picked],
    ...(dtype && dvalue ? { discountType: dtype, discountValue: dvalue, discountReason: dreason } : {}),
    customerName: guest || undefined, customerPhone: phone || undefined,
  }), [picked, unbilled.length, dtype, dvalue, dreason, guest, phone])

  useEffect(() => {
    if (!billsLoaded || active || unbilled.length === 0 || picked.size === 0) { setPreview(null); return }
    if (dtype && (!dvalue || !dreason.trim())) { setPreview(null); return }    // wait until the discount is complete
    let live = true; setPreview(null); setError(null)
    api<BillPreview>(`/orders/${orderId}/bills/preview`, { method: 'POST', body: JSON.stringify(input()) }).then((p) => { if (live) setPreview(p) }).catch((e) => { if (live) { setPreview(null); setError(msg(e)) } })
    return () => { live = false }
  }, [active, billsLoaded, orderId, input, unbilled.length, picked.size, dtype, dvalue, dreason])

  async function generate(token?: string) {
    setBusy(true); setError(null)
    try {
      const b = await api<Bill>(`/orders/${orderId}/bills`, { method: 'POST', body: JSON.stringify(input()), headers: { 'Idempotency-Key': newIdempotencyKey(), ...(token ? { 'X-Override-Token': token } : {}) } })
      setActive(b); await loadBills(); onChanged()
    } catch (e) {
      if (e instanceof ApiError && e.code === 'OVERRIDE_REQUIRED') setNeedPin(() => (t: string) => { setNeedPin(null); void generate(t) })
      else setError(msg(e))
    } finally { setBusy(false) }
  }

  const refreshActive = async (id: string) => { setActive(await api<Bill>('/bills/' + id)); await loadBills(); onChanged() }

  if (active) return <PaymentStep bill={active} outletId={outletId} restaurant={restaurant} outletInfo={outletInfo} role={role} onChanged={() => refreshActive(active.id)} onBack={() => { setActive(null); loadBills() }} onClose={onClose} />
  if (!billsLoaded) return <section className="panel stack" aria-label="Bill">
    <h3>Bill for order {orderLabel(order.order)}</h3>
    {error ? <><div role="alert" className="alert">{error}</div><button className="btn" onClick={() => void loadBills()}>Retry loading bills</button></> : <p role="status">Loading bills…</p>}
    <button className="btn" onClick={onClose}>Back to order</button>
  </section>

  return (
    <section className="panel stack" aria-label="Bill">
      <h3>Bill for order {orderLabel(order.order)}</h3>
      {error && <div role="alert" className="alert">{error}</div>}
      {bills.filter((b) => b.status !== 'VOID').length > 0 && (
        <div className="stack"><h4>Bills already made</h4>
          {bills.filter((b) => b.status !== 'VOID').map((b) => (
            <div key={b.id} className="row between"><span>{b.billNumber} · {rupees(b.grandTotal)} · {b.status === 'PAID' ? 'Paid' : 'Unpaid'}</span><button className="btn" onClick={() => setActive(b)}>{b.status === 'PAID' ? 'View' : 'Take payment'}</button></div>))}
        </div>)}
      {unbilled.length === 0 ? <p>Everything on this order is already billed.</p> : (<>
        <fieldset className="stack"><legend>Lines on this bill</legend>
          {unbilled.map((i) => (
            <label key={i.id} className="row"><input type="checkbox" checked={picked.has(i.id)} onChange={(e) => setPicked((p) => { const n = new Set(p); e.target.checked ? n.add(i.id) : n.delete(i.id); return n })} />{i.quantity} × {i.name}<span className="grow" />{rupees(i.lineTotal)}</label>))}
          {unbilled.length > 1 && <p className="muted">Untick lines to split the order into separate bills.</p>}
        </fieldset>
        <div className="row wrap">
          <label>Discount<select value={dtype} onChange={(e) => setDtype(e.target.value as '' | 'PERCENT' | 'AMOUNT')}><option value="">None</option><option value="PERCENT">Percent</option><option value="AMOUNT">Amount</option></select></label>
          {dtype && <label>{dtype === 'PERCENT' ? 'Percent' : 'Amount'}<input value={dvalue} onChange={(e) => setDvalue(e.target.value)} inputMode="decimal" /></label>}
          {dtype && <label>Reason<input value={dreason} onChange={(e) => setDreason(e.target.value)} maxLength={200} /></label>}
        </div>
        <div className="row wrap"><label>Guest name (optional)<input value={guest} onChange={(e) => setGuest(e.target.value)} maxLength={80} /></label><label>Phone (optional)<input value={phone} onChange={(e) => setPhone(e.target.value)} inputMode="tel" /></label></div>
        {preview && (
          <dl className="totals" aria-label="Bill totals">
            <div><dt>Subtotal</dt><dd>{rupees(preview.subtotal)}</dd></div>
            {Number(preview.discountTotal) > 0 && <div><dt>Discount</dt><dd>−{rupees(preview.discountTotal)}</dd></div>}
            {Number(preview.serviceChargeTotal) > 0 && <div><dt>Service charge</dt><dd>{rupees(preview.serviceChargeTotal)}</dd></div>}
            {preview.taxSummary.map((t) => <div key={t.name + t.ratePercent}><dt>{t.name} {t.ratePercent}%</dt><dd>{rupees(t.amount)}</dd></div>)}
            {Number(preview.roundOff) !== 0 && <div><dt>Round off</dt><dd>{rupees(preview.roundOff)}</dd></div>}
            <div className="grand"><dt>Total</dt><dd>{rupees(preview.grandTotal)}</dd></div>
          </dl>)}
        <div className="row"><button className="btn primary" disabled={busy || !preview} onClick={() => generate()}>{busy ? 'Generating…' : 'Generate bill'}</button><button className="btn" onClick={onClose}>Back to order</button></div>
      </>)}
      {unbilled.length === 0 && <button className="btn" onClick={onClose}>Back to order</button>}
      {needPin && <OverrideDialog outletId={outletId} reason="This discount is more than a cashier may give. A manager must approve it." onToken={needPin} onCancel={() => setNeedPin(null)} />}
    </section>
  )
}

function PaymentStep({ bill, outletId, restaurant, outletInfo, role, onChanged, onBack, onClose }: { bill: Bill; outletId: string; restaurant: string; outletInfo?: BillOutlet; role: string; onChanged: () => Promise<void>; onBack: () => void; onClose: () => void }) {
  const [method, setMethod] = useState<'CASH' | 'CARD' | 'UPI'>('CASH')
  const [amount, setAmount] = useState(bill.remaining); const [tendered, setTendered] = useState('')
  const [ref, setRef] = useState(''); const [people, setPeople] = useState(2); const [showSplit, setShowSplit] = useState(false)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const noNet = useNoInternet()
  const [printMsg, setPrintMsg] = useState<string | null>(null)
  async function sendPrint(duplicate: boolean) {
    setBusy(true); setError(null); setPrintMsg(null)
    try { setPrintMsg(await sendToPrinter('bills', bill.id, { duplicate })) } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  useEffect(() => { setAmount(bill.remaining); setTendered('') }, [bill.remaining])
  const paid = bill.status === 'PAID'
  const taken = bill.payments.filter((p) => p.status === 'SUCCESS' || p.status === 'REFUNDED')   // waiting, failed and expired UPI attempts are not payments
  const canVoid = bill.status !== 'VOID' && (role === 'OWNER' || (role === 'MANAGER' && !paid && taken.length === 0))
  const change = method === 'CASH' && tendered && Number(tendered) >= Number(amount || 0) ? (Number(tendered) - Number(amount || 0)).toFixed(2) : null
  const shares = showSplit ? equalShares(bill.grandTotal, people) : []

  async function pay() {
    setBusy(true); setError(null)
    try {
      await api(`/bills/${bill.id}/payments`, { method: 'POST', headers: { 'Idempotency-Key': newIdempotencyKey() },
        body: JSON.stringify({ method, amount, ...(method === 'CASH' && tendered ? { tenderedAmount: tendered } : {}), ...(method !== 'CASH' && ref ? { reference: ref } : {}) }) })
      playActionSound('payment')
      await onChanged()
    } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }

  async function voidBill() {
    const reason = window.prompt(paid ? 'Why is this paid bill being cancelled? The payments will be marked refunded.' : 'Why is this bill being voided? (at least 5 characters)')
    if (!reason || !reason.trim()) return
    setBusy(true); setError(null)
    try { await api(`/bills/${bill.id}/void`, { method: 'POST', body: JSON.stringify({ reason: reason.trim() }) }); onBack() } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }

  return (
    <section className="panel stack" aria-label="Payment">
      <h3>{bill.billNumber} · {rupees(bill.grandTotal)}</h3>
      {error && <div role="alert" className="alert">{error}</div>}
      {taken.length > 0 && <ul className="plain">{taken.map((p) => <li key={p.id}>{p.method} {rupees(p.amount)}{p.changeAmount && Number(p.changeAmount) > 0 ? ` (change ${rupees(p.changeAmount)})` : ''}</li>)}</ul>}
      {paid ? <div role="status" className="ok">Paid in full. Thank you!</div> : (<>
        <p>Still to pay: <strong>{rupees(bill.remaining)}</strong></p>
        <div className="seg" role="group" aria-label="Payment method">
          {(['CASH', 'CARD', 'UPI'] as const).map((m) => <button key={m} type="button" className={method === m ? 'on' : ''} aria-pressed={method === m} onClick={() => setMethod(m)}>{m === 'CASH' ? 'Cash' : m === 'CARD' ? 'Card' : 'UPI'}</button>)}
        </div>
        {method === 'UPI' ? <UpiPanel billId={bill.id} outletId={outletId} remaining={bill.remaining} onDone={onChanged} /> : (<>
        <div className="row wrap">
          <label>Amount<input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" /></label>
          {method === 'CASH' ? <label>Cash given<input value={tendered} onChange={(e) => setTendered(e.target.value)} inputMode="decimal" /></label> : <label>Card slip / reference<input value={ref} onChange={(e) => setRef(e.target.value)} maxLength={60} /></label>}
        </div>
        {change && <p role="status">Change to return: <strong>{rupees(change)}</strong></p>}
        <div className="row wrap">
          <button className="btn primary" disabled={busy || !amount} onClick={pay}>{busy ? 'Saving…' : 'Record payment'}</button>
          <button className="btn" type="button" onClick={() => setShowSplit((s) => !s)}>Split equally</button>
        </div>
        {showSplit && (
          <div className="stack"><label>Number of people<input type="number" min={2} max={20} value={people} onChange={(e) => setPeople(Math.max(2, Math.min(20, Number(e.target.value) || 2)))} /></label>
            <div className="row wrap">{shares.map((s, i) => <button key={i} className="btn" type="button" onClick={() => setAmount(s)}>Person {i + 1}: {rupees(s)}</button>)}</div>
            <p className="muted">Tap a share, then record that person's payment. The last person gets the extra paise.</p></div>)}
        </>)}
      </>)}
      {printMsg && <p role="status" className="muted">{printMsg}</p>}
      <div className="row"><button className="btn" onClick={() => window.print()}>Print bill</button><button className="btn" disabled={busy} onClick={() => void sendPrint(false)}>Send to printer</button><button className="btn" disabled={busy} onClick={() => void sendPrint(true)}>Reprint (duplicate)</button>{!paid && <button className="btn" onClick={onBack}>Back</button>}<button className="btn" onClick={onClose}>{paid ? 'Done' : 'Close'}</button>{canVoid && <button className="btn" disabled={busy || noNet} title={noNet ? NEEDS_INTERNET_HINT : undefined} onClick={voidBill}>Void bill</button>}</div>
      <ShareBillCard bill={bill} restaurant={restaurant} />
      <BillSheet bill={bill} restaurant={restaurant} outlet={outletInfo} />
    </section>
  )
}

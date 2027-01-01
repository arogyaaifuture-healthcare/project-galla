import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { sendToPrinter } from '../../lib/printing'
import { api, ApiError, newIdempotencyKey } from '../../lib/api'
import { rupees } from '../../lib/format'
import { playActionSound } from '../../lib/actionSounds'
import { equalShares } from './money'
import OverrideDialog from './OverrideDialog'
import RefundDialog from './RefundDialog'
import CreditNoteSheet, { type CreditNote } from './CreditNoteSheet'
import UpiPanel from './UpiPanel'
import TipBox from './TipBox'
import { IcCash, IcCard, IcUpi, IcWallet, IcPrinter, IcCopy, IcBan, IcCheck, IcBack, IcReceipt, IcRupee, IcDoc, IcUtensils, IcInfo, IcPencil, IcWhatsApp } from './PayIcons'
import ShareBillCard from './ShareBillCard'
import BillSheet, { type BillOutlet } from './BillSheet'
import type { Bill, BillInput, BillPreview, OrderDetail } from './types'
import { orderLabel } from './orderLabel'
import CustomerPicker from '../guests/CustomerPicker'
import type { Customer, Loyalty } from '../guests/types'
import { NEEDS_INTERNET_HINT, useNoInternet } from '../../lib/offline/useNoInternet'

type Reason = { id: string; code: string; label: string; active: boolean }
export type TipStaff = { id: string; name: string; role: string }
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
  const [couponText, setCouponText] = useState(''); const [coupon, setCoupon] = useState(''); const [couponMsg, setCouponMsg] = useState<string | null>(null)
  const [free, setFree] = useState(false); const [ncReason, setNcReason] = useState(''); const [ncReasons, setNcReasons] = useState<Reason[]>([])
  useEffect(() => {
    if (!free || ncReasons.length > 0) return
    api<Reason[]>('/reason-codes?kind=NC').then((r) => setNcReasons(r.filter((x) => x.active))).catch((e) => setError(msg(e)))
  }, [free, ncReasons.length])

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
    ...(coupon && !free ? { couponCode: coupon } : {}), ...(free ? { complimentary: true, ncReasonCode: ncReason } : {}),
    customerName: guest || undefined, customerPhone: phone || undefined,
  }), [picked, unbilled.length, dtype, dvalue, dreason, guest, phone, coupon, free, ncReason])

  useEffect(() => {
    if (!billsLoaded || active || unbilled.length === 0 || picked.size === 0) { setPreview(null); return }
    if (dtype && (!dvalue || !dreason.trim())) { setPreview(null); return }    // wait until the discount is complete
    if (free && !ncReason) { setPreview(null); return }                        // wait until the reason is chosen
    let live = true; setPreview(null); setError(null)
    api<BillPreview>(`/orders/${orderId}/bills/preview`, { method: 'POST', body: JSON.stringify(input()) }).then((p) => { if (live) setPreview(p) }).catch((e) => {
      if (!live) return
      setPreview(null)
      if (coupon && e instanceof ApiError && (e.code ?? '').startsWith('COUPON_')) { setCouponMsg(msg(e)); setCoupon('') }   // the bill goes back to its normal price and says why
      else setError(msg(e))
    })
    return () => { live = false }
  }, [active, billsLoaded, orderId, input, unbilled.length, picked.size, dtype, dvalue, dreason, free, ncReason, coupon])

  async function generate(token?: string): Promise<Bill | null> {
    setBusy(true); setError(null)
    try {
      const b = await api<Bill>(`/orders/${orderId}/bills`, { method: 'POST', body: JSON.stringify(input()), headers: { 'Idempotency-Key': newIdempotencyKey(), ...(token ? { 'X-Override-Token': token } : {}) } })
      setActive(b); await loadBills(); onChanged()
      return b
    } catch (e) {
      if (e instanceof ApiError && e.code === 'OVERRIDE_REQUIRED') setNeedPin(() => (t: string) => { setNeedPin(null); void generate(t) })
      else if (coupon && e instanceof ApiError && (e.code ?? '').startsWith('COUPON_')) { setCouponMsg(msg(e)); setCoupon('') }
      else setError(msg(e))
      return null
    } finally { setBusy(false) }
  }

  const refreshActive = async (id: string) => { setActive(await api<Bill>('/bills/' + id)); await loadBills(); onChanged() }

  const pickedLines = unbilled.filter((i) => picked.has(i.id))
  // Before the bill exists, the payment screen runs on the live preview. The bill is only saved when the cashier records the payment.
  const draftBill: Bill = useMemo(() => ({
    pricesIncludeTax: preview?.pricesIncludeTax ?? true, subtotal: preview?.subtotal ?? '0.00', discountTotal: preview?.discountTotal ?? '0.00', taxTotal: preview?.taxTotal ?? '0.00',
    totalBeforeRoundOff: preview?.totalBeforeRoundOff ?? '0.00', roundOff: preview?.roundOff ?? '0.00', grandTotal: preview?.grandTotal ?? '0.00', lines: preview?.lines ?? [], taxSummary: preview?.taxSummary ?? [],
    couponCode: preview?.couponCode, complimentary: preview?.complimentary ?? false, ncTaxLiability: preview?.ncTaxLiability,
    id: '', orderId, orderNo: order.order.orderNo, billNumber: '', status: 'DRAFT', generatedAt: '', serviceChargeTotal: preview?.serviceChargeTotal ?? '0.00', discountReason: null,
    amountPaid: '0.00', remaining: preview?.complimentary ? '0.00' : (preview?.grandTotal ?? '0.00'), customerName: guest || null, customerPhone: phone || null, payments: [],
  }), [preview, orderId, order.order.orderNo, guest, phone])
  const madeBills = bills.filter((b) => b.status !== 'VOID')

  if (!billsLoaded && !active) return <section className="panel stack" aria-label="Bill">
    <h3>Bill for order {orderLabel(order.order)}</h3>
    {error ? <><div role="alert" className="alert">{error}</div><button className="btn" onClick={() => void loadBills()}>Retry loading bills</button></> : <p role="status">Loading bills…</p>}
    <button className="btn" onClick={onClose}>Back to order</button>
  </section>

  if (active || unbilled.length > 0) {
    const draft: Draft | undefined = active ? undefined : {
      ready: !!preview, free, error, busy,
      ensure: () => generate(), refresh: (id) => refreshActive(id),
      billsSlot: madeBills.length > 0 ? (
        <div className="prep-made" aria-label="Bills already made"><h4>Bills already made</h4>
          {madeBills.map((b) => (
            <div key={b.id} className="row between"><span>{b.billNumber} · {rupees(b.grandTotal)} · {b.status === 'PAID' ? 'Paid' : 'Unpaid'}</span><button className="btn" onClick={() => setActive(b)}>{b.status === 'PAID' ? 'View' : 'Take payment'}</button></div>))}
        </div>) : null,
      itemsSlot: (
        <div className="prep-lines"><ul className="plain pay-items" aria-label="Lines on this bill">
          {unbilled.map((i) => (
            <li key={i.id}><label className="row"><input type="checkbox" checked={picked.has(i.id)} onChange={(e) => setPicked((p) => { const n = new Set(p); e.target.checked ? n.add(i.id) : n.delete(i.id); return n })} />{i.quantity} × {i.name}<span className="grow" />{rupees(i.lineTotal)}</label></li>))}
        </ul>{unbilled.length > 1 && <p className="muted">Untick lines to split the order into separate bills.</p>}</div>),
      itemCount: pickedLines.reduce((n, i) => n + (Number(i.quantity) || 0), 0),
      discountSlot: (
        <details className="prep-more" open={!!(dtype || coupon || free)}>
          <summary>Discount, coupon or free bill</summary>
          <div className="prep-more-body">
            <div className="row wrap">
              <label>Discount<select value={dtype} disabled={!!coupon || free} onChange={(e) => { setDtype(e.target.value as '' | 'PERCENT' | 'AMOUNT'); setCouponMsg(null) }}><option value="">None</option><option value="PERCENT">Percent</option><option value="AMOUNT">Amount</option></select></label>
              {dtype && <label>{dtype === 'PERCENT' ? 'Percent' : 'Amount'}<input value={dvalue} onChange={(e) => setDvalue(e.target.value)} inputMode="decimal" /></label>}
              {dtype && <label>Reason<input value={dreason} onChange={(e) => setDreason(e.target.value)} maxLength={200} /></label>}
            </div>
            <div className="stack" aria-label="Coupon">
              <div className="row wrap">
                <label>Coupon code<input value={couponText} onChange={(e) => { setCouponText(e.target.value); setCouponMsg(null) }} maxLength={24} autoCapitalize="characters" disabled={!!coupon || free || !!dtype} /></label>
                {coupon ? <button className="btn" type="button" onClick={() => { setCoupon(''); setCouponText(''); setCouponMsg(null) }}>Remove coupon</button>
                  : <button className="btn" type="button" disabled={!couponText.trim() || free || !!dtype} onClick={() => { setCouponMsg(null); setCoupon(couponText.trim()) }}>Apply coupon</button>}
              </div>
              {couponMsg && <div role="alert" className="alert">{couponMsg}</div>}
              {preview?.couponCode && <p role="status" className="ok">Coupon {preview.couponCode} applied: −{rupees(preview.discountTotal)}</p>}
              {(coupon || dtype) && !free && <p className="muted">A bill can have a discount or a coupon, not both.</p>}
            </div>
            <fieldset className="stack"><legend>Complimentary</legend>
              <label className="row"><input type="checkbox" checked={free} disabled={!!coupon || !!dtype} onChange={(e) => { setFree(e.target.checked); if (!e.target.checked) setNcReason('') }} />This bill is free (staff meal, guest of the owner, …)</label>
              {role === 'CASHIER' && free && <p className="muted">A manager's PIN is needed to give a bill away.</p>}
              {free && <label>Why is it free?<select value={ncReason} onChange={(e) => setNcReason(e.target.value)}><option value="">Choose a reason</option>{ncReasons.map((r) => <option key={r.code} value={r.code}>{r.label}</option>)}</select></label>}
            </fieldset>
          </div>
        </details>),
      guestSlot: <div className="row wrap pay-guest"><label>Guest name (optional)<input value={guest} onChange={(e) => setGuest(e.target.value)} maxLength={80} /></label><label>Phone (optional)<input value={phone} onChange={(e) => setPhone(e.target.value)} inputMode="tel" /></label></div>,
    }
    return (<>
      <PaymentStep bill={active ?? draftBill} draft={draft} outletId={outletId} restaurant={restaurant} outletInfo={outletInfo} role={role} onChanged={() => (active ? refreshActive(active.id) : Promise.resolve())} onBack={() => { if (active) { setActive(null); loadBills() } else onClose() }} onClose={onClose} />
      {needPin && <OverrideDialog outletId={outletId} reason={free ? 'Giving a bill away needs a manager. Ask a manager to enter their PIN.' : 'This discount is more than a cashier may give. A manager must approve it.'} onToken={needPin} onCancel={() => setNeedPin(null)} />}
    </>)
  }

  return (
    <section className="panel stack" aria-label="Bill">
      <h3>Bill for order {orderLabel(order.order)}</h3>
      {error && <div role="alert" className="alert">{error}</div>}
      {madeBills.length > 0 && (
        <div className="stack"><h4>Bills already made</h4>
          {madeBills.map((b) => (
            <div key={b.id} className="row between"><span>{b.billNumber} · {rupees(b.grandTotal)} · {b.status === 'PAID' ? 'Paid' : 'Unpaid'}</span><button className="btn" onClick={() => setActive(b)}>{b.status === 'PAID' ? 'View' : 'Take payment'}</button></div>))}
        </div>)}
      <p>Everything on this order is already billed.</p>
      <button className="btn" onClick={onClose}>Back to order</button>
    </section>
  )
}

type Draft = { ready: boolean; free: boolean; error: string | null; busy: boolean; ensure: () => Promise<Bill | null>; refresh: (id: string) => Promise<void>; billsSlot: ReactNode; itemsSlot: ReactNode; itemCount: number; discountSlot: ReactNode; guestSlot: ReactNode }

function PaymentStep({ bill, draft, outletId, restaurant, outletInfo, role, onChanged, onBack, onClose }: { bill: Bill; draft?: Draft; outletId: string; restaurant: string; outletInfo?: BillOutlet; role: string; onChanged: () => Promise<void>; onBack: () => void; onClose: () => void }) {
  const [method, setMethod] = useState<'CASH' | 'CARD' | 'UPI' | 'OTHER' | 'ON_ACCOUNT' | 'LOYALTY'>('CASH')
  const [customer, setCustomer] = useState<Customer | null>(null); const [picking, setPicking] = useState(false); const [prog, setProg] = useState<Loyalty | null>(null)
  const onCredit = method === 'ON_ACCOUNT' || method === 'LOYALTY'
  const [amount, setAmount] = useState(bill.remaining); const [tendered, setTendered] = useState('')
  const [ref, setRef] = useState(''); const [people, setPeople] = useState(2); const [showSplit, setShowSplit] = useState(false)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const noNet = useNoInternet(); const [showItems, setShowItems] = useState(false); const [waOpen, setWaOpen] = useState(false); const [voiding, setVoiding] = useState(false); const [voidReason, setVoidReason] = useState('')
  const [tip, setTip] = useState(''); const [tipStaff, setTipStaff] = useState(''); const [tipsOn, setTipsOn] = useState(false); const [staffList, setStaffList] = useState<TipStaff[]>([])
  useEffect(() => {
    let live = true
    api<{ tipsEnabled?: boolean }>('/billing-settings?outletId=' + outletId).then((s) => { if (live) setTipsOn(s.tipsEnabled === true) }).catch(() => { /* no tip box if the setting cannot be read */ })
    return () => { live = false }
  }, [outletId])
  useEffect(() => {
    if (!tipsOn || noNet) { setStaffList([]); setTipStaff(''); return }
    let live = true
    api<TipStaff[]>('/tip-staff').then((l) => { if (live) setStaffList(l) }).catch(() => { /* the tip can still be taken without naming anyone */ })
    return () => { live = false }
  }, [tipsOn, noNet])
  useEffect(() => {
    if (bill.status === 'PAID' || noNet) return
    let live = true
    api<Customer | null>(`/orders/${bill.orderId}/customer`).then((c) => { if (live) setCustomer(c) }).catch(() => { /* the bar simply shows no customer */ })
    api<Loyalty>('/loyalty').then((l) => { if (live) setProg(l) }).catch(() => { /* points stay hidden */ })
    return () => { live = false }
  }, [bill.orderId, bill.status, noNet])
  async function setGuestOnOrder(c: Customer | null) {
    setBusy(true); setError(null)
    try { await api(`/orders/${bill.orderId}/customer`, { method: 'PUT', body: JSON.stringify({ customerId: c?.id ?? null }) }); setCustomer(c); setPicking(false); if (!c && onCredit) setMethod('CASH') } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  const [printMsg, setPrintMsg] = useState<string | null>(null)
  async function sendPrint(duplicate: boolean) {
    setBusy(true); setError(null); setPrintMsg(null)
    try { setPrintMsg(await sendToPrinter('bills', bill.id, { duplicate })) } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  useEffect(() => { setAmount(bill.remaining); setTendered(''); setTip(''); setTipStaff('') }, [bill.remaining])
  const paid = bill.status === 'PAID'
  const [refunding, setRefunding] = useState(false); const [notes, setNotes] = useState<CreditNote[]>([]); const [shown, setShown] = useState<CreditNote | null>(null); const [dup, setDup] = useState(false)
  const loadNotes = useCallback(() => { if (bill.status === 'PAID') api<CreditNote[]>(`/bills/${bill.id}/credit-notes`).then(setNotes).catch(() => { /* the list is optional; refunds still work */ }) }, [bill.id, bill.status])
  useEffect(() => { loadNotes() }, [loadNotes])
  const taken = bill.payments.filter((p) => p.status === 'SUCCESS' || p.status === 'REFUNDED')   // waiting, failed and expired UPI attempts are not payments
  const canRefund = paid && !bill.complimentary && Number(bill.grandTotal) > 0
  const canVoid = !draft && bill.status !== 'VOID' && notes.length === 0 && (role === 'OWNER' || (role === 'MANAGER' && !paid && taken.length === 0))
  const tipN = !onCredit && Number(tip) > 0 ? Number(tip) : 0
  const paise = (v: number) => Math.round(v * 100)   // whole paise, so 100.1 + 0.2 never looks bigger than 100.3
  const change = method === 'CASH' && tendered && paise(Number(tendered)) >= paise(Number(amount || 0)) + paise(tipN) ? ((paise(Number(tendered)) - paise(Number(amount || 0)) - paise(tipN)) / 100).toFixed(2) : null
  const itemCount = draft ? draft.itemCount : bill.lines.filter((l) => l.type === 'ITEM').reduce((n, l) => n + (Number(l.quantity) || 0), 0)
  const shares = showSplit ? equalShares(bill.grandTotal, people) : []

  async function pay() {
    setBusy(true); setError(null)
    try {
      let billId = bill.id
      if (draft) {                       // the bill is saved only now, when the payment is recorded
        const made = await draft.ensure(); if (!made) return
        billId = made.id
        if (draft.free || made.complimentary) return     // a free bill has nothing to pay
      }
      await api(`/bills/${billId}/payments`, { method: 'POST', headers: { 'Idempotency-Key': newIdempotencyKey() },
        body: JSON.stringify({ method, amount, ...(method === 'CASH' && tendered ? { tenderedAmount: tendered } : {}), ...(method !== 'CASH' && !onCredit && ref ? { reference: ref } : {}), ...(tipN > 0 ? { tipAmount: tip, ...(tipStaff ? { tipStaffId: tipStaff } : {}) } : {}) }) })
      playActionSound('payment')
      if (draft) await draft.refresh(billId); else await onChanged()
    } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }

  async function voidBill() {
    const reason = voidReason.trim()
    if (reason.length < 5) return
    setBusy(true); setError(null)
    try { await api(`/bills/${bill.id}/void`, { method: 'POST', body: JSON.stringify({ reason }) }); setVoiding(false); onBack() } catch (e) { setError(msg(e)); setVoiding(false) } finally { setBusy(false) }
  }

  return (
    <section className="panel stack pay-screen" aria-label="Payment">
      <div className="pay-head">
        <div className="pay-title"><span className="pay-title-ico" aria-hidden="true"><IcRupee size={28} /></span><div><h2>Record Payment</h2><p className="muted">Add payment for this bill and complete the transaction.</p></div></div>
        <div className="pay-head-bill"><span className="pay-bill-ico" aria-hidden="true"><IcReceipt size={44} /></span><div><div className="pay-bill-no"><span>Bill No.</span><strong>{bill.billNumber || 'on payment'}</strong></div><div className="pay-bill-tot"><span>Total Amount</span><h3>{rupees(bill.grandTotal)}</h3></div></div></div>
      </div>
      {(error ?? draft?.error) && <div role="alert" className="alert">{error ?? draft?.error}</div>}
      {draft?.billsSlot}
      {taken.length > 0 && <ul className="plain">{taken.map((p) => <li key={p.id}>{p.method} {rupees(p.amount)}{p.tipAmount && Number(p.tipAmount) > 0 ? ` + tip ${rupees(p.tipAmount)}` : ''}{p.changeAmount && Number(p.changeAmount) > 0 ? ` (change ${rupees(p.changeAmount)})` : ''}</li>)}</ul>}
      {notes.length > 0 && <ul className="plain">{notes.map((n) => <li key={n.id}>Refund {n.number} · {rupees(n.grandTotal)} <button className="btn" type="button" onClick={() => { setDup(true); setShown(n) }}>View</button></li>)}</ul>}
      {refunding && <RefundDialog billId={bill.id} outletId={outletId} role={role} onCancel={() => setRefunding(false)} onDone={(n) => { setRefunding(false); setDup(false); setShown(n); loadNotes() }} />}
      {shown && <div className="modal" role="dialog" aria-modal="true" aria-label="Credit note"><div className="stack"><CreditNoteSheet note={shown} restaurant={restaurant} duplicate={dup} /><div className="row no-print"><button className="btn primary" onClick={() => window.print()}>Print</button><button className="btn" onClick={() => setShown(null)}>Close</button></div></div></div>}
      <div className="pay-body">
<div className="pay-main">
      {draft?.free && bill.complimentary && <p role="status" className="ok">Complimentary: nothing to pay.</p>}
      {paid ? <div role="status" className="ok">{bill.complimentary ? 'Complimentary bill: nothing to pay.' : 'Paid in full. Thank you!'}</div> : (<>
        <div className="pay-card pay-card-amount">
          <h4><span className="pay-h-ico o" aria-hidden="true"><IcRupee size={20} /></span>Payment Amount</h4>
          {method !== 'UPI' && <label className="pay-amount">Amount<span className="pay-rs" aria-hidden="true">₹</span><input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" /><span className="pay-pencil" aria-hidden="true"><IcPencil size={24} /></span></label>}
          <p className="pay-still">Still to pay: <strong>{rupees(bill.remaining)}</strong></p>
        </div>
        {!noNet && (
          <div className="stack pay-customer" aria-label="Customer">
            {customer ? <p>Customer: <strong>{customer.name}</strong> · {customer.phone}{Number(customer.balance) > 0 ? ` · owes ${rupees(customer.balance)}` : ''}{customer.points > 0 ? ` · ${customer.points} points` : ''} <button type="button" className="btn" disabled={busy} onClick={() => setPicking(true)}>Change</button> <button type="button" className="btn" disabled={busy} onClick={() => void setGuestOnOrder(null)}>Remove</button></p>
              : !picking && <div><button type="button" className="btn" onClick={() => setPicking(true)}>Add customer</button></div>}
            {picking && <CustomerPicker onPick={(c) => void setGuestOnOrder(c)} onCancel={() => setPicking(false)} />}
          </div>)}
        {draft?.guestSlot}
        {draft?.discountSlot}
        <div className="pay-card pay-card-method"><h4><span className="pay-h-ico d" aria-hidden="true"><IcCard size={20} /></span>Payment Method</h4><div className="seg pay-methods" role="group" aria-label="Payment method">
          {(['CASH' as const, 'CARD' as const, 'UPI' as const, 'OTHER' as const, ...(customer && !noNet ? ['ON_ACCOUNT' as const] : []), ...(customer && !noNet && prog?.enabled ? ['LOYALTY' as const] : [])]).map((m) => <button key={m} type="button" className={method === m ? 'on' : ''} aria-pressed={method === m} onClick={() => { setMethod(m); setTip(''); setTipStaff(''); setTendered('') }}><span className="pay-ico" aria-hidden="true">{m === 'CASH' ? <IcCash size={34} /> : m === 'CARD' ? <IcCard size={34} /> : m === 'UPI' ? <IcUpi size={34} /> : <IcWallet size={34} />}</span>{m === 'CASH' ? 'Cash' : m === 'CARD' ? 'Card' : m === 'UPI' ? 'UPI' : m === 'OTHER' ? 'Other' : m === 'ON_ACCOUNT' ? 'On account' : 'Points'}{method === m && <span className="pay-tick" aria-hidden="true"><IcCheck size={14} /></span>}</button>)}
        </div></div>
        {method === 'ON_ACCOUNT' && customer && <p className="muted">Adds to {customer.name}'s account. Credit left: {rupees(customer.creditAvailable)}.</p>}
        {method === 'LOYALTY' && customer && prog && <p className="muted">{customer.name} has {customer.points} points; each is worth {rupees(prog.rupeesPerPoint)}. At least {prog.minRedeemPoints} points at a time, and points can pay at most {+prog.maxRedeemPercent}% of the bill. <button type="button" className="btn" onClick={() => { const cap = Math.floor((Number(bill.grandTotal) * Number(prog.maxRedeemPercent)) / 100 / Number(prog.rupeesPerPoint)); const pts = Math.min(customer.points, cap, Math.floor(Number(bill.remaining) / Number(prog.rupeesPerPoint))); setAmount((pts * Number(prog.rupeesPerPoint)).toFixed(2)) }}>Use as many as allowed</button></p>}
        {method === 'UPI' ? (draft ? <div className="stack"><p className="muted">UPI needs the bill to be saved first. Nothing is charged yet.</p><button className="btn primary" type="button" disabled={busy || !draft.ready} onClick={() => void draft.ensure()}>Continue with UPI</button></div> : <UpiPanel billId={bill.id} outletId={outletId} remaining={bill.remaining} onDone={onChanged} tip={tip} tipStaff={tipStaff} tipSlot={tipsOn ? <TipBox base={bill.remaining} tip={tip} onTip={setTip} staff={tipStaff} onStaff={setTipStaff} staffList={staffList} /> : null} />) : (<>
        <div className="row wrap pay-extra">
          {method === 'CASH' ? <div className="pay-cash"><label>Cash given<input value={tendered} onChange={(e) => setTendered(e.target.value)} inputMode="decimal" /></label><div className="pay-quick" role="group" aria-label="Quick cash"><button type="button" className="btn" onClick={() => setTendered((paise(Number(amount || 0)) / 100 + tipN).toFixed(2))}>Exact</button>{[100, 200, 500, 2000].map((n) => <button key={n} type="button" className="btn" onClick={() => setTendered(String(n))}>{rupees(String(n)).replace(/\.00$/, '')}</button>)}</div></div> : onCredit ? null : <label>{method === 'OTHER' ? 'Reference (optional)' : 'Card slip / reference'}<input value={ref} onChange={(e) => setRef(e.target.value)} maxLength={60} /></label>}
        </div>
        {tipsOn && !onCredit && <TipBox base={amount || bill.remaining} tip={tip} onTip={setTip} staff={tipStaff} onStaff={setTipStaff} staffList={staffList} />}
        {change && <p role="status" className="pay-change">Change to return: <strong>{rupees(change)}</strong></p>}
        {showSplit && (
          <div className="stack"><label>Number of people<input type="number" min={2} max={20} value={people} onChange={(e) => setPeople(Math.max(2, Math.min(20, Number(e.target.value) || 2)))} /></label>
            <div className="row wrap">{shares.map((s, i) => <button key={i} className="btn" type="button" onClick={() => setAmount(s)}>Person {i + 1}: {rupees(s)}</button>)}</div>
            <p className="muted">Tap a share, then record that person's payment. The last person gets the extra paise.</p></div>)}
        </>)}
      </>)}
</div>
      <aside className="pay-summary" aria-label="Bill summary">
        <h4><span className="pay-h-ico d" aria-hidden="true"><IcDoc size={20} /></span>Bill Summary</h4>
        <dl>
          <div className="pay-items-row"><dt><IcUtensils size={20} /><span>Items</span></dt><dd><button type="button" className="pay-items-btn" aria-expanded={showItems} aria-label={`Items ${itemCount} (tap to ${showItems ? 'hide' : 'see'} all items)`} onClick={() => setShowItems((v) => !v)}>{itemCount} <span aria-hidden="true">{showItems ? '▴' : '▾'}</span></button></dd></div>
          {showItems && draft && draft.itemsSlot}
          {showItems && !draft && <ul className="plain pay-items" aria-label="Items on this bill">{bill.lines.filter((l) => l.type === 'ITEM').map((l) => <li key={l.lineNo}><span>{l.quantity} × {l.name}</span><span>{rupees(l.gross)}</span></li>)}</ul>}
          <div><dt>Bill Amount</dt><dd>{rupees(bill.grandTotal)}</dd></div>
          {Number(bill.discountTotal) > 0 && <div><dt>Discount</dt><dd>−{rupees(bill.discountTotal)}</dd></div>}
          {bill.complimentary && Number(bill.ncTaxLiability ?? 0) > 0 && <div><dt>Tax the restaurant bears</dt><dd>{rupees(bill.ncTaxLiability ?? '0')}</dd></div>}
          <div><dt>Tip</dt><dd>{rupees(tipN.toFixed(2))}</dd></div>
          <div className="pay-summary-total"><dt>Total to Pay</dt><dd>{rupees((paise(Number(bill.remaining)) / 100 + tipN).toFixed(2))}</dd></div>
        </dl>
        <p className="pay-note"><span aria-hidden="true"><IcInfo size={24} /></span>Total includes all items and tip (if any).</p>
        {!paid && method !== 'UPI' && (
          <div className="pay-go">
            <button className="btn primary" disabled={busy || !amount || (!!draft && !draft.ready)} onClick={pay}>{busy ? 'Saving…' : draft?.free ? 'Save free bill' : 'Record payment'}</button>
            <button className="btn" type="button" onClick={() => setShowSplit((s) => !s)}>Split equally</button>
          </div>)}
      </aside>
</div>
      {printMsg && <p role="status" className="muted">{printMsg}</p>}
      <div className="row wrap pay-actions"><div className="pay-actions-l"><button className="btn" disabled={!!draft} onClick={() => window.print()}><IcPrinter size={20} />Print bill</button><button className="btn" disabled={busy || !!draft} onClick={() => void sendPrint(false)}><IcPrinter size={20} />Send to printer</button><button className="btn" disabled={busy || !!draft} onClick={() => void sendPrint(true)}><IcCopy size={20} />Reprint (duplicate)</button>{bill.status !== 'VOID' && <button className="btn" type="button" disabled={!!draft} onClick={() => setWaOpen(true)}><IcWhatsApp size={20} />Send to WhatsApp</button>}</div><div className="pay-actions-r">{!paid && <button className="btn" onClick={onBack}><IcBack size={20} />Back</button>}<button className="btn pay-close" onClick={onClose}><IcCheck size={20} />{paid ? 'Done' : 'Close'}</button>{canRefund && <button className="btn" disabled={busy || noNet} title={noNet ? NEEDS_INTERNET_HINT : undefined} onClick={() => setRefunding(true)}>Refund</button>}{canVoid && <button className="btn pay-void" disabled={busy || noNet} title={noNet ? NEEDS_INTERNET_HINT : undefined} onClick={() => { setVoidReason(''); setVoiding(true) }}><IcBan size={20} />Void bill</button>}</div></div>
      {voiding && <div className="modal no-print" role="dialog" aria-modal="true" aria-label="Void bill"><div className="pay-wa-box"><h4 style={{ margin: 0 }}>Void this bill?</h4><p className="muted">{paid ? 'This paid bill will be cancelled and its payments marked refunded.' : 'The bill will be cancelled and the items can be billed again.'}</p><label>Why is this bill being voided? (at least 5 characters)<textarea rows={3} value={voidReason} maxLength={200} autoFocus onChange={(e) => setVoidReason(e.target.value)} /></label><div className="row wrap"><button className="btn pay-void-go" type="button" disabled={busy || voidReason.trim().length < 5} onClick={() => void voidBill()}>Void this bill</button><button className="btn" type="button" onClick={() => setVoiding(false)}>Keep bill</button></div></div></div>}
      {waOpen && <div className="modal no-print" role="dialog" aria-modal="true" aria-label="WhatsApp"><div className="pay-wa-box"><ShareBillCard bill={bill} restaurant={restaurant} /><div className="row"><button className="btn" type="button" onClick={() => setWaOpen(false)}>Close WhatsApp</button></div></div></div>}
      {!draft && <BillSheet bill={bill} restaurant={restaurant} outlet={outletInfo} />}
    </section>
  )
}

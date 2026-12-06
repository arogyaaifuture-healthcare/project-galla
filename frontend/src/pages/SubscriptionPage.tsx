import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../lib/api'
import { day, rupees } from '../lib/format'
import Qr from '../ui/Qr'

export type Invoice = { id: string; number: string; amount: string; currency: string; cycle: string; periodStart: string; periodEnd: string; status: string; upiUri: string | null }
export type Sub = { status: string; planName: string; cycle: string; trialEndsAt: string | null; periodEnd: string | null; daysLeft: number; pricingSet: boolean; priceMonthly: string; priceQuarterly: string; priceYearly: string
  accessMode: string; upiConfigured: boolean; openInvoice: Invoice | null; pendingClaim: { utr: string; status: string } | null; cancelAtPeriodEnd?: boolean; pendingPlanName?: string | null; renewalAvailable?: boolean }
type PlanOption = { id: string; name: string; priceMonthly: string; priceQuarterly: string; priceYearly: string; maxUsers: number; maxOutlets: number; current: boolean; pending: boolean }
type Detail = { id: string; number: string; planName: string; cycle: string; periodStart: string; periodEnd: string; amountBeforeTax: string; taxLabel: string | null; taxPercent: string; taxAmount: string; total: string; currency: string; status: string }
const STATUS_TEXT: Record<string, string> = { TRIALING: 'Free trial', ACTIVE: 'Active', PAST_DUE: 'Payment overdue', SUSPENDED: 'Subscription ended', CANCELLED: 'Cancelled' }

export default function SubscriptionPage({ isOwner }: { isOwner: boolean }) {
  const [sub, setSub] = useState<Sub | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [cycle, setCycle] = useState<'MONTHLY' | 'QUARTERLY' | 'YEARLY'>('MONTHLY')
  const [busy, setBusy] = useState(false)
  const [utr, setUtr] = useState('')
  const [history, setHistory] = useState<Detail[]>([])
  const [shown, setShown] = useState<Detail | null>(null)
  const [options, setOptions] = useState<PlanOption[]>([])
  const [paymentNeedsRefresh, setPaymentNeedsRefresh] = useState(false)
  const loadSequence = useRef(0)
  const load = useCallback(async () => {
    const sequence = ++loadSequence.current
    try {
      const next = await api<Sub>('/subscription')
      if (sequence !== loadSequence.current) return
      setSub(next)
      const invoiceCycle = next.openInvoice?.cycle
      if (invoiceCycle === 'MONTHLY' || invoiceCycle === 'QUARTERLY' || invoiceCycle === 'YEARLY') setCycle(invoiceCycle)
      setPaymentNeedsRefresh(false)
      setError(null)
    }
    catch (e) { if (sequence === loadSequence.current) setError(e instanceof ApiError ? e.message : 'Could not load the subscription.') }
  }, [])
  useEffect(() => { void load() }, [load])
  useEffect(() => { api<Detail[]>('/subscription/invoices').then((l) => setHistory(Array.isArray(l) ? l : [])).catch(() => setHistory([])) }, [sub?.status, sub?.openInvoice?.id, sub?.periodEnd])
  const loadOptions = useCallback(() => { api<PlanOption[]>('/subscription/plans').then((l) => setOptions(Array.isArray(l) ? l : [])).catch(() => setOptions([])) }, [])
  useEffect(() => { loadOptions() }, [loadOptions, sub?.openInvoice?.id])
  async function choose(id: string) {
    if (sub?.openInvoice && !window.confirm(`Changing plans voids invoice ${sub.openInvoice.number}. If you have already paid, contact support instead. Continue?`)) return
    loadSequence.current++
    setPaymentNeedsRefresh(true)
    setBusy(true); setError(null)
    try { await api('/subscription/plan', { method: 'POST', body: JSON.stringify({ planId: id }) }); await load(); loadOptions() } catch (e) { setError(e instanceof ApiError ? e.message : 'Could not change the plan.') } finally { setBusy(false) }
  }
  async function plan(action: 'cancel' | 'resume') {
    if (action === 'cancel' && !window.confirm('Cancel your plan? You keep full access until the end of the paid period, then it stops.')) return
    setBusy(true); setError(null)
    try { await api('/subscription/' + action, { method: 'POST' }); await load() } catch (e) { setError(e instanceof ApiError ? e.message : 'Could not update the plan.') } finally { setBusy(false) }
  }

  async function pay() {
    if (sub?.openInvoice && !window.confirm(`Replace invoice ${sub.openInvoice.number}? This voids the current invoice and creates a new one. Do not replace it if you have already paid; contact support instead.`)) return
    loadSequence.current++
    setPaymentNeedsRefresh(true)
    setBusy(true); setError(null)
    try { await api('/subscription/invoices', { method: 'POST', body: JSON.stringify({ cycle }) }); await load() }
    catch (e) { setError(e instanceof ApiError ? e.message : 'Could not create the invoice.') } finally { setBusy(false) }
  }
  async function submitClaim(invoiceId: string) {
    loadSequence.current++
    setPaymentNeedsRefresh(true)
    setBusy(true); setError(null)
    try { await api(`/subscription/invoices/${invoiceId}/claim`, { method: 'POST', body: JSON.stringify({ utr }) }); setUtr(''); await load() }
    catch (e) { setError(e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Could not submit the payment.') } finally { setBusy(false) }
  }

  if (!sub) return error ? <div role="alert" className="alert">{error} <button className="btn" onClick={() => void load()}>Retry</button></div> : <p role="status">Loading…</p>
  const inv = sub.openInvoice
  const needsPay = sub.status !== 'ACTIVE' || (sub.renewalAvailable ?? sub.daysLeft <= 7)
  return (
    <section className="panel stack workspace-surface subscription-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">👑</span><div><p className="workspace-eyebrow">YOUR PLAN</p><h2>Subscription</h2><p>View your plan, payments and invoices.</p></div></header>
      <div className="workspace-card subscription-current">
      <p className="workspace-eyebrow">CURRENT SUBSCRIPTION</p>
      <p><strong>{STATUS_TEXT[sub.status] ?? sub.status}</strong> · {sub.planName}
        {(sub.status === 'TRIALING' || sub.status === 'ACTIVE') && <> · {sub.daysLeft} day{sub.daysLeft === 1 ? '' : 's'} left (till {day(sub.status === 'TRIALING' ? sub.trialEndsAt : sub.periodEnd)})</>}</p>
      </div>
      {sub.status === 'SUSPENDED' && <div role="alert" className="alert">Your free trial has ended. Pay to continue using Galla. Your data is safe.</div>}
      {error && <div role="alert" className="alert">{error}</div>}
      {isOwner && paymentNeedsRefresh && <div className="alert" role="status">Refresh the invoice status before paying.
        {' '}<button className="btn" disabled={busy} onClick={() => void load()}>Refresh invoice status</button></div>}
      {!isOwner && <p className="muted">Only the restaurant owner can pay. Please ask them.</p>}
      {isOwner && !sub.pricingSet && <p className="alert" role="status">Pricing is not available yet. Please contact support.</p>}
      {isOwner && !paymentNeedsRefresh && sub.pricingSet && (!sub.upiConfigured || (inv && !inv.upiUri)) && (
        <div className="alert" role="status">The subscription payment QR is unavailable. Ask the platform administrator to configure the subscription UPI ID and payee name.
          {' '}<button className="btn" disabled={busy} onClick={() => void load()}>Refresh payment details</button></div>)}
      {isOwner && !paymentNeedsRefresh && sub.pricingSet && (inv ? !sub.pendingClaim : needsPay) && (
        <div className="stack workspace-card">
          <h3>{inv ? 'Change billing period' : 'Choose a billing period'}</h3>
          <p className="subscription-period-help">{inv ? `Replacing invoice ${inv.number} voids it. If you have already paid, contact support instead. Select a period, then confirm Replace invoice to see its payment QR.` : 'Select a period, then choose Pay now to create its invoice and payment QR.'}</p>
          <fieldset className="subscription-periods">
            <legend>Billing period</legend>
            <label className="subscription-period">
              <input type="radio" name="subscription-cycle" value="MONTHLY" checked={cycle === 'MONTHLY'} onChange={() => setCycle('MONTHLY')} />
              <span><strong>Monthly</strong><small>1 month</small><b>{rupees(sub.priceMonthly)}</b></span>
            </label>
            {(Number(sub.priceQuarterly) > 0 || inv?.cycle === 'QUARTERLY') && <label className="subscription-period">
              <input type="radio" name="subscription-cycle" value="QUARTERLY" checked={cycle === 'QUARTERLY'} disabled={!(Number(sub.priceQuarterly) > 0)} onChange={() => setCycle('QUARTERLY')} />
              <span><strong>Quarterly</strong><small>3 months</small><b>{Number(sub.priceQuarterly) > 0 ? rupees(sub.priceQuarterly) : 'Price unavailable'}</b></span>
            </label>}
            <label className="subscription-period">
              <input type="radio" name="subscription-cycle" value="YEARLY" checked={cycle === 'YEARLY'} onChange={() => setCycle('YEARLY')} />
              <span><strong>Yearly</strong><small>12 months</small><b>{rupees(sub.priceYearly)}</b></span>
            </label>
          </fieldset>
          <button className="btn primary" disabled={busy || (!!inv && cycle === inv.cycle)} onClick={() => void pay()}>{busy ? 'Please wait…' : inv ? 'Replace invoice' : 'Pay now'}</button>
        </div>)}
      {isOwner && inv && !paymentNeedsRefresh && (
        <div className="stack center workspace-card subscription-payment">
          <p>Invoice <strong>{inv.number}</strong> · {inv.cycle.toLowerCase()} · <strong>{rupees(inv.amount)}</strong> for {day(inv.periodStart)} – {day(inv.periodEnd)}</p>
          {inv.upiUri && cycle !== inv.cycle && !sub.pendingClaim && <p className="alert" role="status">This QR is for the current invoice, not the selected period. Confirm Replace invoice to change it.</p>}
          {inv.upiUri ? (<>
            <Qr value={inv.upiUri} />
            <a className="btn primary" href={inv.upiUri}>Open in UPI app</a>
            <p className="muted">Scan with any UPI app (PhonePe, Google Pay, Paytm…). The amount is filled in. Pay exactly {rupees(inv.amount)}.</p></>)
            : null}
          {sub.pendingClaim ? (
            <p role="status" className="ok">Payment reference <strong>{sub.pendingClaim.utr}</strong> received. We will confirm it shortly. The billing period cannot be changed while confirmation is pending.</p>
          ) : (
            <form className="stack" onSubmit={(e) => { e.preventDefault(); void submitClaim(inv.id) }}>
              <label>After paying, enter the 12-digit UTR / reference number
                <input value={utr} onChange={(e) => setUtr(e.target.value)} inputMode="text" autoComplete="off" required minLength={10} maxLength={30} placeholder="e.g. 412345678901" /></label>
              <button className="btn primary" disabled={busy || utr.trim().length < 10}>I have paid</button>
            </form>)}
        </div>)}
      {isOwner && sub.cancelAtPeriodEnd && (sub.status === 'ACTIVE' || sub.status === 'PAST_DUE') && (
        <div role="status" className="banner warn">Your plan will end on {day(sub.periodEnd)} and will not renew. <button className="link" disabled={busy} onClick={() => void plan('resume')}>Keep my plan</button></div>)}
      {isOwner && !sub.cancelAtPeriodEnd && (sub.status === 'ACTIVE' || sub.status === 'PAST_DUE') && (
        <p><button className="btn" disabled={busy} onClick={() => void plan('cancel')}>Cancel plan</button></p>)}
      {isOwner && options.length > 1 && (
        <div className="stack workspace-card"><h3>Plan</h3>
          {sub.pendingPlanName && <div role="status" className="banner info">You will move to {sub.pendingPlanName} from your next invoice.</div>}
          <ul className="plans">{options.map((o) => (
            <li key={o.id}><strong>{o.name}</strong> · {rupees(o.priceMonthly)}/month{Number(o.priceQuarterly) > 0 ? <>, {rupees(o.priceQuarterly)}/quarter</> : null} or {rupees(o.priceYearly)}/year · up to {o.maxUsers} users, {o.maxOutlets} outlet{o.maxOutlets === 1 ? '' : 's'}
              {o.current && !sub.pendingPlanName ? <span className="badge">Current</span>
                : <button className="btn" disabled={busy || (o.pending)} onClick={() => void choose(o.id)}>{o.current ? 'Stay on ' + o.name : o.pending ? 'Chosen' : 'Switch to ' + o.name}</button>}</li>))}</ul></div>)}
      {history.length > 0 && (
        <div className="stack workspace-card"><h3>Invoices</h3>
          <table className="tbl"><thead><tr><th>Number</th><th>Period</th><th>Amount</th><th>Status</th><th /></tr></thead>
            <tbody>{history.map((h) => <tr key={h.id}><td>{h.number}</td><td>{day(h.periodStart)} – {day(h.periodEnd)}</td><td>{rupees(h.total)}</td><td>{h.status === 'PAID' ? 'Paid' : h.status === 'DUE' ? 'Unpaid' : 'Cancelled'}</td>
              <td><button className="btn" onClick={() => setShown(h)}>View</button></td></tr>)}</tbody></table></div>)}
      {shown && (
        <article className="print-invoice panel stack" aria-label={'Invoice ' + shown.number}>
          <h3>Invoice {shown.number}</h3>
          <p>Galla subscription · {shown.planName} ({shown.cycle.toLowerCase()})<br />Period {day(shown.periodStart)} – {day(shown.periodEnd)}</p>
          <table className="tbl"><tbody>
            <tr><td>Amount</td><td>{rupees(shown.amountBeforeTax)}</td></tr>
            <tr><td>{shown.taxLabel ?? 'Tax'} ({shown.taxPercent}%)</td><td>{rupees(shown.taxAmount)}</td></tr>
            <tr><td><strong>Total</strong></td><td><strong>{rupees(shown.total)}</strong></td></tr></tbody></table>
          <p>Status: {shown.status === 'PAID' ? 'Paid' : shown.status === 'DUE' ? 'Unpaid' : 'Cancelled'}</p>
          <p className="no-print"><button className="btn primary" onClick={() => window.print()}>Print</button> <button className="btn" onClick={() => setShown(null)}>Close</button></p>
        </article>)}
    </section>)
}

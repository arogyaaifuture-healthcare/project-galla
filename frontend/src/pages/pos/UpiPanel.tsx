import { useEffect, useState, type ReactNode } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import { playActionSound } from '../../lib/actionSounds'
import Qr from '../../ui/Qr'

type Account = { id: string; label: string; isDefault: boolean; active: boolean }
type UpiQr = { paymentId: string; qrPayload: string; amount: string; expiresAt: string; tipAmount?: string; qrAmount?: string; accountLabel: string; payeeName?: string | null; upiId?: string | null }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** Plan 9.2: show a QR for the balance, the guest pays, the cashier presses "Payment received" after seeing the credit. */
export default function UpiPanel({ billId, outletId, remaining, onDone, tip = '', tipStaff = '', tipSlot = null }: { billId: string; outletId: string; remaining: string; onDone: () => Promise<void>; tip?: string; tipStaff?: string; tipSlot?: ReactNode }) {
  const [accounts, setAccounts] = useState<Account[] | null>(null)
  const [accountAttempt, setAccountAttempt] = useState(0)
  const [accountId, setAccountId] = useState('')
  const [qr, setQr] = useState<UpiQr | null>(null)
  const [ref, setRef] = useState('')
  const [now, setNow] = useState(() => Date.now())
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let current = true
    setAccounts(null); setError(null)
    api<Account[]>('/payment-accounts?outletId=' + outletId).then((l) => {
      if (current) { const live = l.filter((a) => a.active); setAccounts(live); setAccountId(live.find((a) => a.isDefault)?.id ?? live[0]?.id ?? '') }
    }).catch((e) => { if (current) setError(msg(e)) })
    return () => { current = false }
  }, [outletId, accountAttempt])
  useEffect(() => { if (!qr) return; const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t) }, [qr])

  const left = qr ? Math.max(0, Math.floor((new Date(qr.expiresAt).getTime() - now) / 1000)) : 0
  const expired = qr !== null && left === 0

  async function create() {
    setBusy(true); setError(null)
    try { setQr(await api<UpiQr>(`/bills/${billId}/upi-qr`, { method: 'POST', body: JSON.stringify({ ...(accountId ? { paymentAccountId: accountId } : {}), ...(Number(tip) > 0 ? { tipAmount: tip, ...(tipStaff ? { tipStaffId: tipStaff } : {}) } : {}) }) })); setNow(Date.now()); setRef('') }
    catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  async function confirm() {
    if (!qr) return
    setBusy(true); setError(null)
    try { await api(`/payments/${qr.paymentId}/confirm`, { method: 'POST', body: JSON.stringify(ref.trim() ? { reference: ref.trim() } : {}) }); playActionSound('payment'); setQr(null); await onDone() }
    catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  async function cancel() {
    if (!qr) return
    setBusy(true); setError(null)
    try { await api(`/payments/${qr.paymentId}/cancel`, { method: 'POST' }); setQr(null) } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }

  if (accounts === null) return error
    ? <div className="stack"><div role="alert" className="alert">{error}</div><button className="btn" onClick={() => setAccountAttempt((n) => n + 1)}>Retry loading accounts</button></div>
    : <p role="status">Loading…</p>
  return (
    <div className="stack" aria-label="UPI payment">
      {error && <div role="alert" className="alert">{error}</div>}
      {!qr && (accounts.length === 0
        ? <p className="muted">No UPI account is set up. Ask the owner to add a UPI ID in Settings → Payment accounts.</p>
        : <>
          {accounts.length > 1 && <label>Pay to<select value={accountId} onChange={(e) => setAccountId(e.target.value)}>{accounts.map((a) => <option key={a.id} value={a.id}>{a.label}{a.isDefault ? ' (default)' : ''}</option>)}</select></label>}
          {tipSlot}   {/* the tip is fixed into the QR, so it can only be chosen before the QR is shown */}
          <button className="btn primary" disabled={busy} onClick={() => void create()}>{busy ? 'Creating…' : `Show QR for ${rupees(Number(tip) > 0 ? (Number(remaining) + Number(tip)).toFixed(2) : remaining)}`}</button>
        </>)}
      {qr && <div className="stack">
        <p className="amount-big" style={{ fontSize: '1.6rem' }}>Amount to collect: <strong>{rupees(qr.qrAmount ?? qr.amount)}</strong></p>
        {qr.tipAmount && Number(qr.tipAmount) > 0 && <p className="muted">Bill {rupees(qr.amount)} + tip {rupees(qr.tipAmount)}</p>}
        {expired ? <p role="alert" className="alert">This QR has expired. Create a new one.</p> : <Qr value={qr.qrPayload} />}
        <p className="muted">{qr.payeeName ? `${qr.payeeName} · ` : ''}{qr.upiId ?? qr.accountLabel}{expired ? '' : ` · valid for ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}`}</p>
        <label>UPI reference (optional)<input value={ref} onChange={(e) => setRef(e.target.value)} maxLength={60} /></label>
        <p className="muted">Press the button only after your bank or UPI app shows the credit.</p>
        <div className="row wrap">
          <button className="btn primary" disabled={busy || expired} onClick={() => void confirm()}>Payment received</button>
          {expired && <button className="btn" disabled={busy} onClick={() => void create()}>New QR</button>}
          <button className="btn" disabled={busy} onClick={() => void cancel()}>Cancel QR</button>
        </div>
      </div>}
    </div>
  )
}

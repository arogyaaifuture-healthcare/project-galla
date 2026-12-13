import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { rupees } from '../../lib/format'
import Qr from '../../ui/Qr'
import { billMessage, consentSentence, publicBillUrl, waMeUrl } from '../../lib/whatsapp'
import { NEEDS_INTERNET_HINT, useNoInternet } from '../../lib/offline/useNoInternet'
import type { Bill } from './types'

type ShareOut = { token: string; expiresAt: string; phoneE164: string | null; phoneMasked: string; consent: string | null }
type AutoRow = { id: string; status: string; phoneMasked: string; lastError?: string | null }
const STATUS: Record<string, string> = { QUEUED: 'Waiting to be sent', SENDING: 'Sending', SENT: 'Sent', DELIVERED: 'Delivered', READ: 'Read', FAILED: 'Could not be sent' }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** Gives the guest their bill on WhatsApp: the cashier confirms the guest agrees, then WhatsApp opens with the message ready. The cashier presses send in WhatsApp. */
export default function ShareBillCard({ bill, restaurant }: { bill: Bill; restaurant: string }) {
  const [phone, setPhone] = useState(bill.customerPhone ?? '')
  const [agreed, setAgreed] = useState(false)
  const [busy, setBusy] = useState(false); const [error, setError] = useState<string | null>(null)
  const [askLandline, setAskLandline] = useState(false)
  const [link, setLink] = useState<{ url: string; phone: string | null } | null>(null)
  const [copied, setCopied] = useState(false)
  const [auto, setAuto] = useState(false)           // automatic WhatsApp is set up on the server and switched on for this outlet
  const [sends, setSends] = useState<AutoRow[]>([])
  const noNet = useNoInternet()
  useEffect(() => {
    let live = true
    void (async () => {
      try {
        const outlets = await api<{ id: string }[]>('/outlets'); if (!Array.isArray(outlets) || !outlets[0]) return
        const st = await api<{ available: boolean; autoSend: boolean }>('/whatsapp/status?outletId=' + outlets[0].id)
        if (!live || !st || !st.available || !st.autoSend) return
        setAuto(true)
        const rows = await api<AutoRow[]>(`/bills/${bill.id}/whatsapp`); if (live && Array.isArray(rows)) setSends(rows)
      } catch { /* automatic sending just stays hidden; the manual share below still works */ }
    })()
    return () => { live = false }
  }, [bill.id])
  const sentence = consentSentence(restaurant)
  const text = (url: string) => billMessage({ restaurant, guestName: bill.customerName, amount: rupees(bill.grandTotal), generatedAt: bill.generatedAt, link: url })

  async function make(withPhone: boolean, allowLandline = false) {
    setBusy(true); setError(null); setAskLandline(false)
    try {
      const out = await api<ShareOut>(`/bills/${bill.id}/share-link`, { method: 'POST',
        body: JSON.stringify(withPhone ? { phone, consentConfirmed: agreed, statementShown: agreed ? sentence : undefined, allowLandline } : { consentConfirmed: false, allowLandline: false }) })
      const url = publicBillUrl(window.location.origin, out.token)
      setLink({ url, phone: out.phoneE164 })
      if (withPhone) window.open(waMeUrl(out.phoneE164, text(url)), '_blank', 'noopener')
    } catch (e) {
      if (e instanceof ApiError && e.code === 'NOT_A_MOBILE_NUMBER') setAskLandline(true)
      setError(msg(e))
    } finally { setBusy(false) }
  }
  async function sendAuto(allowLandline = false) {
    setBusy(true); setError(null); setAskLandline(false)
    try {
      await api(`/bills/${bill.id}/whatsapp`, { method: 'POST', body: JSON.stringify({ phone, consentConfirmed: agreed, statementShown: agreed ? sentence : undefined, allowLandline }) })
      const rows = await api<AutoRow[]>(`/bills/${bill.id}/whatsapp`); if (Array.isArray(rows)) setSends(rows)
    } catch (e) {
      if (e instanceof ApiError && e.code === 'NOT_A_MOBILE_NUMBER') setAskLandline(true)
      setError(msg(e))
    } finally { setBusy(false) }
  }
  async function copy() {
    if (!link) return
    try { await navigator.clipboard.writeText(link.url); setCopied(true) } catch { setError('Could not copy. Press and hold the link to copy it.') }
  }
  if (bill.status === 'VOID') return null
  return (
    <section className="panel stack no-print" aria-label="Send bill on WhatsApp">
      <h4 style={{ margin: 0 }}>Send bill on WhatsApp</h4>
      {noNet && <p className="muted">{NEEDS_INTERNET_HINT}</p>}
      {error && <div role="alert" className="alert">{error}{askLandline && <> <button type="button" className="btn" onClick={() => void make(true, true)}>OK, it is a mobile</button></>}</div>}
      <label>Guest's mobile number<input value={phone} onChange={(e) => setPhone(e.target.value)} inputMode="tel" autoComplete="off" placeholder="98765 43210" maxLength={30} /></label>
      <label className="row"><input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} /> <span>{sentence}</span></label>
      <div className="row wrap">
        <button className="btn primary" type="button" disabled={busy || noNet || !phone.trim() || !agreed} onClick={() => void make(true)}>{busy ? 'Please wait…' : 'Share on WhatsApp'}</button>
        {auto && <button className="btn primary" type="button" disabled={busy || noNet || !phone.trim() || !agreed} onClick={() => void sendAuto()}>Send automatically</button>}
        <button className="btn" type="button" disabled={busy || noNet} onClick={() => void make(false)}>Get link or QR only</button>
      </div>
      {sends.length > 0 && (<ul className="plain" aria-label="Automatic WhatsApp messages">{sends.map((r) => <li key={r.id}>{r.phoneMasked}: {STATUS[r.status] ?? r.status}{r.status === 'FAILED' && r.lastError ? ` (${r.lastError})` : ''}</li>)}</ul>)}
      {link && (<div className="stack" role="status">
        <p className="muted">Link ready{link.phone ? '. WhatsApp opened with the message. Press send there.' : '. No number is used, so nothing is sent from here.'}</p>
        <div className="row wrap">
          {link.phone && <a className="btn" href={waMeUrl(link.phone, text(link.url))} target="_blank" rel="noopener noreferrer">Open WhatsApp again</a>}
          <button className="btn" type="button" onClick={() => void copy()}>{copied ? 'Copied' : 'Copy link'}</button>
        </div>
        <Qr value={link.url} size={160} label="Bill QR code" />
        <p className="muted">The guest can scan this to see the bill. The link stops working after the days set for this outlet.</p>
      </div>)}
    </section>)
}

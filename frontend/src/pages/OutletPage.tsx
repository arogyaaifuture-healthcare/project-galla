import { useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
import BillSheet from './pos/BillSheet'
import type { Bill } from './pos/types'
type Outlet = { id: string; name: string; addressLine1?: string; addressLine2?: string; city?: string; state?: string; postalCode?: string; phone?: string; email?: string; gstin?: string; fssai?: string; billHeader?: string; billFooter?: string; eodEmailEnabled?: boolean; eodEmailTime?: string | null; eodEmailRecipients?: string[]; legalName?: string; stateCode?: string; pan?: string; registrationType?: string; documentTitle?: string; printHsn?: boolean; placeOfSupplyMode?: string; billLanguage?: string; version: number }
const FIELDS: [keyof Outlet, string, string?][] = [
  ['name', 'Restaurant / outlet name'], ['addressLine1', 'Address line 1'], ['addressLine2', 'Address line 2'], ['city', 'City'], ['state', 'State'], ['postalCode', 'PIN code'],
  ['phone', 'Phone'], ['email', 'Email'], ['fssai', 'FSSAI licence number', '14 digits'], ['billHeader', 'Bill header'], ['billFooter', 'Bill footer'],
]
const LEGAL: [keyof Outlet, string, string?][] = [['legalName', 'Legal name (as registered)'], ['gstin', 'GSTIN', 'e.g. 27ABCDE1234F1Z5'], ['stateCode', 'State code', '2 digits, e.g. 27'], ['pan', 'PAN', 'e.g. ABCDE1234F']]
const UPPER = new Set(['gstin', 'pan'])
const SAMPLE_BILL: Bill = { id: 'sample', orderId: 'sample', orderNo: 1, billNumber: 'B-2026-27-000001', status: 'GENERATED', generatedAt: new Date().toISOString(), pricesIncludeTax: false, subtotal: '320.00', discountTotal: '0.00', serviceChargeTotal: '0.00', taxTotal: '16.00', totalBeforeRoundOff: '336.00', roundOff: '0.00', grandTotal: '336.00', discountReason: null, amountPaid: '0.00', remaining: '336.00', customerName: null, payments: [],
  taxSummary: [{ name: 'CGST', ratePercent: '2.5', amount: '8.00' }, { name: 'SGST', ratePercent: '2.5', amount: '8.00' }],
  lines: [{ lineNo: 1, orderItemId: null, type: 'ITEM', name: 'Paneer Tikka', quantity: '1', unitPrice: '220.00', gross: '220.00', discount: '0.00', tax: '11.00', total: '231.00', taxes: [] }, { lineNo: 2, orderItemId: null, type: 'ITEM', name: 'Masala Chai', quantity: '2', unitPrice: '50.00', gross: '100.00', discount: '0.00', tax: '5.00', total: '105.00', taxes: [] }] } as unknown as Bill
export default function OutletPage({ canEdit }: { canEdit: boolean }) {
  const [o, setO] = useState<Outlet | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [saved, setSaved] = useState(false)
  const [busy, setBusy] = useState(false)
  const [draft, setDraft] = useState<Record<string, string>>({})
  useEffect(() => {
    api<{ id: string }[]>('/outlets').then((l) => (l.length ? api<Outlet>('/outlets/' + l[0].id).then(setO) : Promise.reject(new ApiError(404, 'NO_OUTLET', 'No outlet found for this restaurant.')))).catch((e) => setError(e instanceof ApiError ? e.message : 'Could not load settings.'))
  }, [])
  async function save(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); if (!o) return
    setError(null); setSaved(false); setBusy(true)
    const f = new FormData(e.currentTarget); const body: Record<string, unknown> = { version: o.version }
    for (const [k] of FIELDS) body[k] = String(f.get(k) ?? '').trim()
    for (const [k] of LEGAL) body[k] = String(f.get(k) ?? '').trim().toUpperCase()
    for (const k of ['registrationType', 'documentTitle', 'placeOfSupplyMode', 'billLanguage']) body[k] = String(f.get(k) ?? '')
    body.printHsn = f.get('printHsn') === 'on'
    body.eodEmailEnabled = f.get('eodEmailEnabled') === 'on'; body.eodEmailTime = String(f.get('eodEmailTime') ?? '')
    body.eodEmailRecipients = String(f.get('eodEmailRecipients') ?? '').split(/[\s,;]+/).filter(Boolean)
    try { setO(await api<Outlet>('/outlets/' + o.id, { method: 'PATCH', body: JSON.stringify(body) })); setSaved(true) }
    catch (err) {
      if (err instanceof ApiError && err.code === 'STALE_VERSION') setError('Someone else changed these settings. Reload the page and try again.')
      else setError(err instanceof ApiError ? (err.details.length ? err.details.map((d) => d.message).join(' ') : err.message) : 'Could not save.')
    } finally { setBusy(false) }
  }
  if (!o) return error ? <div role="alert" className="alert">{error}</div> : <p role="status">Loading…</p>
  return (
    <section className="panel"><h2>Restaurant details</h2>
      <p className="muted">These appear on your bills. GSTIN and FSSAI are optional now and can be added later.</p>
      {error && <div role="alert" className="alert">{error}</div>}
      {saved && <div role="status" className="banner info">Saved.</div>}
      <div className="outlet-grid">
      <form className="stack" onSubmit={save} key={o.version} onInput={(e) => setDraft(Object.fromEntries(new FormData(e.currentTarget) as unknown as Iterable<[string, string]>))}>
        {FIELDS.map(([k, l, ph]) => <label key={k}>{l}<input name={k} defaultValue={(o[k] as string | undefined) ?? ''} placeholder={ph} disabled={!canEdit} /></label>)}
        <h3>Legal &amp; invoice</h3>
        <p className="muted">GSTIN is only format-checked here (not verified with the government). Only the owner can change these.</p>
        {LEGAL.map(([k, l, ph]) => <label key={k}>{l}<input name={k} defaultValue={(o[k] as string | undefined) ?? ''} placeholder={ph} disabled={!canEdit} style={UPPER.has(k) ? { textTransform: 'uppercase' } : undefined} /></label>)}
        <label>Registration type<select name="registrationType" defaultValue={o.registrationType ?? 'UNREGISTERED'} disabled={!canEdit}><option value="UNREGISTERED">Unregistered</option><option value="REGULAR">Regular</option><option value="COMPOSITION">Composition</option></select></label>
        <label>Document title<select name="documentTitle" defaultValue={o.documentTitle ?? 'BILL'} disabled={!canEdit}><option value="BILL">Bill</option><option value="INVOICE">Invoice</option><option value="TAX_INVOICE">Tax Invoice</option><option value="BILL_OF_SUPPLY">Bill of Supply</option></select></label>
        <label>Place of supply<select name="placeOfSupplyMode" defaultValue={o.placeOfSupplyMode ?? 'OUTLET_STATE'} disabled={!canEdit}><option value="OUTLET_STATE">Restaurant's state</option><option value="DESTINATION_STATE">Customer's state</option></select></label>
        <label>Bill language<select name="billLanguage" defaultValue={o.billLanguage ?? 'en'} disabled={!canEdit}><option value="en">English</option><option value="hi">हिन्दी</option></select></label>
        <label className="check"><input type="checkbox" name="printHsn" defaultChecked={o.printHsn ?? false} disabled={!canEdit} /> Print HSN/SAC code on each bill line</label>
        <h3>End-of-day email</h3>
        <p className="muted">When you close the day, the summary is emailed. If you forget to close, a provisional summary is sent at the time below.</p>
        <label className="check"><input type="checkbox" name="eodEmailEnabled" defaultChecked={o.eodEmailEnabled ?? false} disabled={!canEdit} /> Send a provisional summary if the day is still open</label>
        <label>Send at (local time)<input type="time" name="eodEmailTime" defaultValue={o.eodEmailTime ?? ''} disabled={!canEdit} /></label>
        <label>Send to (up to 5 emails, separated by commas)<input name="eodEmailRecipients" defaultValue={(o.eodEmailRecipients ?? []).join(', ')} placeholder="Leave empty to email the owners" disabled={!canEdit} /></label>
        {canEdit && <button className="btn primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button>}
      </form>
      <div className="stack"><h3>Bill preview</h3><p className="muted">This is how your bill looks, with sample items. It updates as you type.</p>
        <BillSheet preview bill={SAMPLE_BILL} restaurant={String(draft.name ?? o.name)} outlet={{ ...o, ...draft }} /></div>
      </div>
    </section>)
}

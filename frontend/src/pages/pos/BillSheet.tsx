import { rupees } from '../../lib/format'
import { t } from '../../lib/i18n'
import type { Bill } from './types'
import { orderLabel } from './orderLabel'

/** What the restaurant prints at the top and bottom of a bill (the outlet's own details). */
export type BillOutlet = { billHeader?: string; billFooter?: string; addressLine1?: string; addressLine2?: string; city?: string; state?: string; postalCode?: string; phone?: string; gstin?: string; fssai?: string; legalName?: string; documentTitle?: string; printHsn?: boolean; billLanguage?: string }
const clean = (v?: string) => (typeof v === 'string' ? v.trim() : '')

/** The printable bill. Hidden on screen, the only thing shown when printing (browser print). With `preview` it is shown on screen: the Settings screen renders the same sheet next to the form. */
export default function BillSheet({ bill, restaurant, outlet, preview = false }: { bill: Bill; restaurant: string; outlet?: BillOutlet; preview?: boolean }) {
  const base = outlet ?? {}
  const h = bill.header   // the seller details frozen when the bill was generated win over today's settings
  const o: BillOutlet = h ? { ...base, legalName: h.legalName ?? base.legalName, gstin: h.gstin ?? base.gstin, fssai: h.fssai ?? base.fssai, documentTitle: h.documentTitle ?? base.documentTitle, printHsn: h.printHsn } : base
  const L = (k: string) => t(o.billLanguage, k)
  const showHsn = !!o.printHsn
  const address = [clean(o.addressLine1), clean(o.addressLine2), [clean(o.city), clean(o.state), clean(o.postalCode)].filter(Boolean).join(' ')].filter(Boolean)
  return (
    <section className={preview ? 'print-sheet preview' : 'print-sheet'} aria-label={preview ? 'Bill preview' : 'Printable bill'}>
      {clean(o.billHeader) && <p className="bill-header">{clean(o.billHeader)}</p>}
      {clean(o.documentTitle) && <p className="bill-title"><strong>{L(clean(o.documentTitle))}</strong></p>}
      <h2>{clean(o.legalName) || restaurant}</h2>
      {clean(o.legalName) && clean(o.legalName) !== restaurant && <p className="bill-trade">{restaurant}</p>}
      {address.length > 0 && <p className="bill-address">{address.map((l, i) => <span key={i}>{i > 0 && <br />}{l}</span>)}{clean(o.phone) && <><br />{L('phone')}: {clean(o.phone)}</>}</p>}
      {(clean(o.gstin) || clean(o.fssai)) && <p className="bill-ids">{clean(o.gstin) && <>GSTIN: {clean(o.gstin)}</>}{clean(o.gstin) && clean(o.fssai) && <br />}{clean(o.fssai) && <>FSSAI: {clean(o.fssai)}</>}</p>}
      <p>{L('bill')} {bill.billNumber} · {L('order')} {orderLabel(bill)}<br />{new Date(bill.generatedAt).toLocaleString('en-IN')}{bill.customerName || bill.customerPhone ? <><br />{L('guest')}: {[bill.customerName, bill.customerPhone].filter(Boolean).join(' · ')}</> : null}</p>
      {bill.complimentary && <p className="bill-nc"><strong>COMPLIMENTARY — NO CHARGE</strong>{bill.ncReasonCode ? <><br />{bill.ncReasonCode.replace(/_/g, ' ').toLowerCase()}</> : null}</p>}
      <table>
        <thead><tr><th align="left">{L('item')}</th><th>{L('qty')}</th><th align="right">{L('amount')}</th></tr></thead>
        <tbody>{bill.lines.map((l) => <tr key={l.lineNo}><td>{l.name}{showHsn && l.hsn ? <small className="muted"> ({L('hsn')} {l.hsn})</small> : null}</td><td align="center">{l.type === 'ITEM' ? l.quantity : ''}</td><td align="right">{rupees(l.gross)}</td></tr>)}</tbody>
      </table>
      <hr />
      <dl>
        <div><dt>{L('subtotal')}</dt><dd>{rupees(bill.subtotal)}</dd></div>
        {Number(bill.discountTotal) > 0 && <div><dt>{bill.couponCode ? `${L('discount')} (${bill.couponCode})` : L('discount')}</dt><dd>-{rupees(bill.discountTotal)}</dd></div>}
        {Number(bill.serviceChargeTotal) > 0 && <div><dt>{L('serviceCharge')}</dt><dd>{rupees(bill.serviceChargeTotal)}</dd></div>}
        {bill.taxSummary.map((t) => <div key={t.name + t.ratePercent}><dt>{t.name} {t.ratePercent}%</dt><dd>{rupees(t.amount)}</dd></div>)}
        {Number(bill.roundOff) !== 0 && <div><dt>{L('roundOff')}</dt><dd>{rupees(bill.roundOff)}</dd></div>}
        <div className="grand"><dt>{L('total')}</dt><dd>{rupees(bill.grandTotal)}</dd></div>
      </dl>
      {bill.payments?.length > 0 && <dl className="bill-paid">{bill.payments.filter((p) => p.status !== 'FAILED').map((p) => <div key={p.id}><dt>Paid by {p.method.toLowerCase()}</dt><dd>{rupees(p.amount)}</dd></div>)}
        {bill.payments.some((p) => p.changeAmount && Number(p.changeAmount) > 0) && <div><dt>Change returned</dt><dd>{rupees(bill.payments.reduce((a, p) => a + Number(p.changeAmount ?? 0), 0).toFixed(2))}</dd></div>}
        {Number(bill.tipTotal ?? 0) > 0 && <div><dt>Tip (not part of the bill)</dt><dd>{rupees(bill.tipTotal ?? '0')}</dd></div>}</dl>}
      <p>{bill.pricesIncludeTax ? L('pricesInclude') : L('taxAdded')} {clean(o.billFooter) || L('thanks')}</p>
    </section>
  )
}

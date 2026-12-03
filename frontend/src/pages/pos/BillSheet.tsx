import { rupees } from '../../lib/format'
import type { Bill } from './types'

/** What the restaurant prints at the top and bottom of a bill (the outlet's own details). */
export type BillOutlet = { billHeader?: string; billFooter?: string; addressLine1?: string; addressLine2?: string; city?: string; state?: string; postalCode?: string; phone?: string; gstin?: string; fssai?: string }
const clean = (v?: string) => (typeof v === 'string' ? v.trim() : '')

/** The printable bill. Hidden on screen, the only thing shown when printing (browser print). With `preview` it is shown on screen: the Settings screen renders the same sheet next to the form. */
export default function BillSheet({ bill, restaurant, outlet, preview = false }: { bill: Bill; restaurant: string; outlet?: BillOutlet; preview?: boolean }) {
  const o = outlet ?? {}
  const address = [clean(o.addressLine1), clean(o.addressLine2), [clean(o.city), clean(o.state), clean(o.postalCode)].filter(Boolean).join(' ')].filter(Boolean)
  return (
    <section className={preview ? 'print-sheet preview' : 'print-sheet'} aria-label={preview ? 'Bill preview' : 'Printable bill'}>
      {clean(o.billHeader) && <p className="bill-header">{clean(o.billHeader)}</p>}
      <h2>{restaurant}</h2>
      {address.length > 0 && <p className="bill-address">{address.map((l, i) => <span key={i}>{i > 0 && <br />}{l}</span>)}{clean(o.phone) && <><br />Phone: {clean(o.phone)}</>}</p>}
      {(clean(o.gstin) || clean(o.fssai)) && <p className="bill-ids">{clean(o.gstin) && <>GSTIN: {clean(o.gstin)}</>}{clean(o.gstin) && clean(o.fssai) && <br />}{clean(o.fssai) && <>FSSAI: {clean(o.fssai)}</>}</p>}
      <p>Bill {bill.billNumber} · Order #{bill.orderNo}<br />{new Date(bill.generatedAt).toLocaleString('en-IN')}{bill.customerName || bill.customerPhone ? <><br />Guest: {[bill.customerName, bill.customerPhone].filter(Boolean).join(' · ')}</> : null}</p>
      <table>
        <thead><tr><th align="left">Item</th><th>Qty</th><th align="right">Amount</th></tr></thead>
        <tbody>{bill.lines.map((l) => <tr key={l.lineNo}><td>{l.name}</td><td align="center">{l.type === 'ITEM' ? l.quantity : ''}</td><td align="right">{rupees(l.gross)}</td></tr>)}</tbody>
      </table>
      <hr />
      <dl>
        <div><dt>Subtotal</dt><dd>{rupees(bill.subtotal)}</dd></div>
        {Number(bill.discountTotal) > 0 && <div><dt>Discount</dt><dd>-{rupees(bill.discountTotal)}</dd></div>}
        {Number(bill.serviceChargeTotal) > 0 && <div><dt>Service charge</dt><dd>{rupees(bill.serviceChargeTotal)}</dd></div>}
        {bill.taxSummary.map((t) => <div key={t.name + t.ratePercent}><dt>{t.name} {t.ratePercent}%</dt><dd>{rupees(t.amount)}</dd></div>)}
        {Number(bill.roundOff) !== 0 && <div><dt>Round off</dt><dd>{rupees(bill.roundOff)}</dd></div>}
        <div className="grand"><dt>Total</dt><dd>{rupees(bill.grandTotal)}</dd></div>
      </dl>
      {bill.payments?.length > 0 && <dl className="bill-paid">{bill.payments.filter((p) => p.status !== 'FAILED').map((p) => <div key={p.id}><dt>Paid by {p.method.toLowerCase()}</dt><dd>{rupees(p.amount)}</dd></div>)}
        {bill.payments.some((p) => p.changeAmount && Number(p.changeAmount) > 0) && <div><dt>Change returned</dt><dd>{rupees(bill.payments.reduce((a, p) => a + Number(p.changeAmount ?? 0), 0).toFixed(2))}</dd></div>}</dl>}
      <p>{bill.pricesIncludeTax ? 'Prices include tax.' : 'Tax is added to the prices.'} {clean(o.billFooter) || 'Thank you, visit again!'}</p>
    </section>
  )
}

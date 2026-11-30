import { rupees } from '../../lib/format'
import type { Bill } from './types'

/** The printable bill. Hidden on screen, the only thing shown when printing (browser print, plan: Phase 1 print). */
export default function BillSheet({ bill, restaurant }: { bill: Bill; restaurant: string }) {
  return (
    <section className="print-sheet" aria-label="Printable bill">
      <h2>{restaurant}</h2>
      <p>Bill {bill.billNumber} · Order #{bill.orderNo}<br />{new Date(bill.generatedAt).toLocaleString('en-IN')}{bill.customerName ? <><br />Guest: {bill.customerName}</> : null}</p>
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
      <p>{bill.pricesIncludeTax ? 'Prices include tax.' : 'Tax is added to the prices.'} Thank you, visit again!</p>
    </section>
  )
}

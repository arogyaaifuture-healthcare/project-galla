import { useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'
import BillFeedback from '../components/BillFeedback'

type Outlet = { name: string; addressLines: string[]; phone?: string | null; taxLabel?: string | null; taxNo?: string | null; licenseLabel?: string | null; licenseNo?: string | null; currencySymbol?: string | null }
type Line = { name: string; quantity: string; unitPrice: string; total: string }
type Tax = { name: string; ratePercent: string; amount: string }
type PublicBillData = { outlet: Outlet; billNumber: string; status: string; generatedAt: string; pricesIncludeTax: boolean; subtotal: string; discountTotal: string; serviceChargeTotal: string; taxes: Tax[]; roundOff: string; grandTotal: string; amountPaid: string; paid: boolean; lines: Line[]; paidWith: string[]; couponCode?: string | null; complimentary?: boolean; tipTotal?: string }

const nonZero = (s: string) => Number(s) !== 0

/** The page a customer opens from the WhatsApp link. No sign-in, no menu, nothing but their own bill. */
export default function PublicBill({ token }: { token: string }) {
  const [bill, setBill] = useState<PublicBillData | null>(null)
  const [state, setState] = useState<'loading' | 'ok' | 'gone' | 'error'>('loading')
  useEffect(() => {
    let live = true
    document.title = 'Your bill'
    api<PublicBillData>(`/public/bills/${encodeURIComponent(token)}`)
      .then((b) => { if (live) { setBill(b); setState('ok') } })
      .catch((e: unknown) => { if (live) setState(e instanceof ApiError && (e.status === 410 || e.status === 404) ? 'gone' : 'error') })
    return () => { live = false }
  }, [token])
  if (state === 'loading') return <main className="stage"><p role="status" className="muted">Loading your bill…</p></main>
  if (state === 'gone') return <main className="stage"><section className="panel stack"><h1>This bill link has expired</h1><p>Please ask the restaurant for a new copy of your bill.</p></section></main>
  if (state === 'error' || !bill) return <main className="stage"><section className="panel stack"><h1>We could not open your bill</h1><p role="alert">Check your internet and open the link again.</p></section></main>
  const sym = bill.outlet.currencySymbol || '₹'
  const m = (v: string) => `${sym}${Number(v).toFixed(2)}`
  const void_ = bill.status === 'VOID'
  return (
    <main className="stage">
      <section className="panel stack print-invoice" aria-label="Bill" style={{ maxWidth: 480, margin: '0 auto' }}>
        {void_ && <div role="alert" className="alert"><strong>VOID</strong> — the restaurant cancelled this bill. It is not a valid bill.</div>}
        <h1 style={{ margin: 0 }}>{bill.outlet.name}</h1>
        {bill.outlet.addressLines.length > 0 && <p className="muted" style={{ margin: 0 }}>{bill.outlet.addressLines.map((l, i) => <span key={i}>{i > 0 && <br />}{l}</span>)}{bill.outlet.phone ? <><br />Phone: {bill.outlet.phone}</> : null}</p>}
        {(bill.outlet.taxNo || bill.outlet.licenseNo) && <p className="muted" style={{ margin: 0 }}>{bill.outlet.taxNo && <>{bill.outlet.taxLabel || 'Tax no.'}: {bill.outlet.taxNo}</>}{bill.outlet.taxNo && bill.outlet.licenseNo && <br />}{bill.outlet.licenseNo && <>{bill.outlet.licenseLabel || 'License'}: {bill.outlet.licenseNo}</>}</p>}
        <p style={{ margin: 0 }}>Bill <strong>{bill.billNumber}</strong><br />{new Date(bill.generatedAt).toLocaleString('en-IN')}</p>
        <table style={{ width: '100%', borderCollapse: 'collapse' }}>
          <thead><tr><th align="left">Item</th><th>Qty</th><th align="right">Amount</th></tr></thead>
          <tbody>{bill.lines.map((l, i) => <tr key={i}><td>{l.name}</td><td align="center">{l.quantity}</td><td align="right">{m(l.total)}</td></tr>)}</tbody>
        </table>
        <dl className="totals">
          <div><dt>Subtotal</dt><dd>{m(bill.subtotal)}</dd></div>
          {nonZero(bill.discountTotal) && <div><dt>{bill.couponCode ? `Coupon ${bill.couponCode}` : 'Discount'}</dt><dd>−{m(bill.discountTotal)}</dd></div>}
          {nonZero(bill.serviceChargeTotal) && <div><dt>Service charge</dt><dd>{m(bill.serviceChargeTotal)}</dd></div>}
          {bill.taxes.map((t, i) => <div key={i}><dt>{t.name} {t.ratePercent}%</dt><dd>{m(t.amount)}</dd></div>)}
          {nonZero(bill.roundOff) && <div><dt>Round off</dt><dd>{m(bill.roundOff)}</dd></div>}
          <div className="grand"><dt>Total</dt><dd>{m(bill.grandTotal)}</dd></div>
          {nonZero(bill.tipTotal ?? '0') && <div><dt>Tip (not part of the bill)</dt><dd>{m(bill.tipTotal ?? '0')}</dd></div>}
        </dl>
        {!void_ && <p role="status" className={bill.paid ? 'ok' : 'muted'}>{bill.complimentary ? 'Complimentary bill: no charge. Thank you!' : bill.paid ? `Paid${bill.paidWith.length ? ` by ${bill.paidWith.join(', ').toLowerCase()}` : ''}. Thank you!` : 'Payment is not complete yet.'}</p>}
        {!void_ && <BillFeedback token={token} />}
        <button className="btn no-print" type="button" onClick={() => window.print()}>Print or save as PDF</button>
      </section>
    </main>)
}

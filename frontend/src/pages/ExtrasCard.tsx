import { rupees } from '../lib/format'

export type Extras = {
  ncBills: number; ncListValue: string; ncTaxLiability: string; ncByReason: { reason: string; bills: number; listValue: string }[]
  couponBills: number; couponDiscount: string; couponsByCode: { code: string; bills: number; discount: string }[]
  tipsTotal: string; tipsCash: string; tipsOther: string
  creditNotes?: number; creditNoteTotal?: string; packagingTotal?: string; openItemLines?: number; openItemsValue?: string; openItems?: { name: string; quantity: string; amount: string }[]; creditCharged?: string; creditSettled?: string; creditOutstanding?: string
}
const pretty = (r: string) => { const t = r.replace(/_/g, ' ').toLowerCase(); return t.charAt(0).toUpperCase() + t.slice(1) }

/** Free bills, coupons, refunds and tips for the day. They are shown apart because none of them is ordinary sales: free bills are at menu price but add no sales, and tips belong to staff. */
export default function ExtrasCard({ extras }: { extras?: Extras | null }) {
  if (!extras) return null
  const tips = Number(extras.tipsTotal) > 0
  const refunds = (extras.creditNotes ?? 0) > 0; const packaging = Number(extras.packagingTotal ?? 0) > 0; const openLines = extras.openItems ?? []
  const credit = Number(extras.creditCharged ?? 0) > 0 || Number(extras.creditSettled ?? 0) > 0 || Number(extras.creditOutstanding ?? 0) !== 0
  if (extras.ncBills === 0 && extras.couponBills === 0 && !tips && !refunds && !packaging && openLines.length === 0 && !credit) return null
  return (
    <section className="workspace-card" aria-label="Free bills, coupons, refunds and tips">
      <h3>Free bills, coupons, refunds and tips</h3>
      <table className="tbl"><tbody>
        {extras.ncBills > 0 && <tr><td>Complimentary bills</td><td>{extras.ncBills}</td><td>{rupees(extras.ncListValue)} at menu price</td></tr>}
        {extras.ncByReason.map((r) => <tr key={r.reason} className="muted"><td>&nbsp;&nbsp;{pretty(r.reason)}</td><td>{r.bills}</td><td>{rupees(r.listValue)}</td></tr>)}
        {Number(extras.ncTaxLiability) > 0 && <tr><td>Tax on free bills (paid by the restaurant)</td><td /><td>{rupees(extras.ncTaxLiability)}</td></tr>}
        {extras.couponBills > 0 && <tr><td>Coupons used</td><td>{extras.couponBills}</td><td>{rupees(extras.couponDiscount)} off</td></tr>}
        {extras.couponsByCode.map((c) => <tr key={c.code} className="muted"><td>&nbsp;&nbsp;{c.code}</td><td>{c.bills}</td><td>{rupees(c.discount)}</td></tr>)}
        {packaging && <tr><td>Packaging charges</td><td /><td>{rupees(extras.packagingTotal ?? '0')}</td></tr>}
        {openLines.length > 0 && <tr><td>Open items (not on the menu)</td><td>{openLines.length}</td><td>{rupees(extras.openItemsValue ?? '0')}: {openLines.map((x) => `${x.name} ×${x.quantity}`).join(', ')}</td></tr>}
        {refunds && <tr><td>Refunds (credit notes)</td><td>{extras.creditNotes}</td><td>{rupees(extras.creditNoteTotal ?? '0')} given back</td></tr>}
        {credit && <tr><td>Customer credit (on account)</td><td /><td>{rupees(extras.creditCharged ?? '0')} charged, {rupees(extras.creditSettled ?? '0')} settled, {rupees(extras.creditOutstanding ?? '0')} still owed</td></tr>}
        {tips && <tr><td>Tips for staff</td><td /><td>{rupees(extras.tipsTotal)} ({rupees(extras.tipsCash)} cash, {rupees(extras.tipsOther)} other)</td></tr>}
      </tbody></table>
      {tips && <p className="muted">Tips are not part of sales or tax.</p>}
    </section>
  )
}

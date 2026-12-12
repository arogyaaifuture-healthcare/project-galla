import { rupees } from '../../lib/format'

export type CreditNote = {
  id: string; number: string; billId: string; billNumber: string; businessDate: string; reasonCode: string; reason: string; refundMethod: string; refundReference?: string | null
  taxableTotal: string; taxTotal: string; roundOff: string; grandTotal: string; approvedBy?: string | null; createdBy?: string | null; createdAt: string
  lines: { billLineId: string; name: string; quantity: string; gross: string; taxable: string; tax: string; total: string; restock: boolean }[]
  taxes: { name: string; ratePercent: string; taxable: string; tax: string }[]
}

/** The printable credit note. Browser print only; a second print is marked DUPLICATE. */
export default function CreditNoteSheet({ note, restaurant, duplicate = false }: { note: CreditNote; restaurant: string; duplicate?: boolean }) {
  return (
    <article className="print-invoice panel stack" aria-label="Credit note">
      <h3>{restaurant}</h3>
      <h4>CREDIT NOTE{duplicate ? ' (DUPLICATE)' : ''}</h4>
      <p>{note.number} · {note.businessDate}<br />Against bill {note.billNumber}</p>
      <table className="tbl"><tbody>
        {note.lines.map((l) => <tr key={l.billLineId}><td>{l.name}</td><td>{l.quantity}</td><td>{rupees(l.total)}</td></tr>)}
      </tbody></table>
      <table className="tbl"><tbody>
        <tr><td>Taxable value</td><td>{rupees(note.taxableTotal)}</td></tr>
        {note.taxes.map((x) => <tr key={`${x.name}${x.ratePercent}`}><td>{x.name} {x.ratePercent}%</td><td>{rupees(x.tax)}</td></tr>)}
        {Number(note.roundOff) !== 0 && <tr><td>Round off</td><td>{rupees(note.roundOff)}</td></tr>}
        <tr><td><strong>Refund total</strong></td><td><strong>{rupees(note.grandTotal)}</strong></td></tr>
      </tbody></table>
      <p>Refunded by {note.refundMethod.toLowerCase()}{note.refundReference ? ` (${note.refundReference})` : ''}<br />Reason: {note.reason}{note.approvedBy ? <><br />Approved by {note.approvedBy}</> : null}</p>
    </article>
  )
}

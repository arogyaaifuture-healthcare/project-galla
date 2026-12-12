import type { Bill } from '../../pages/pos/types'
import type { LocalOrder } from './db'

/** The printed bill and kitchen ticket when the server cannot be asked to print (browser print dialog, plan 24.9). A reprint says DUPLICATE, as on the server. */
const esc = (s: string | null | undefined) => (s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c] as string)
const page = (title: string, body: string) => `<!doctype html><html><head><meta charset="utf-8"><title>${esc(title)}</title><style>body{font:12px/1.35 monospace;width:72mm;margin:0 auto;padding:4mm}h1{font-size:14px;text-align:center;margin:0 0 4px}.c{text-align:center}.r{text-align:right}table{width:100%;border-collapse:collapse}td{padding:1px 0;vertical-align:top}hr{border:0;border-top:1px dashed #000;margin:6px 0}.dup{text-align:center;font-weight:bold;margin:6px 0}</style></head><body>${body}</body></html>`

export type PrintOutlet = { name?: string; legalName?: string; gstin?: string; fssai?: string; addressLine1?: string; city?: string; phone?: string; billFooter?: string; documentTitle?: string }

export function billHtml(bill: Bill, outlet: PrintOutlet | null, duplicate: boolean): string {
  const h = bill.header; const name = h?.legalName || outlet?.legalName || outlet?.name || ''
  const rows = bill.lines.map((l) => `<tr><td>${esc(l.name)}${l.type === 'ITEM' ? ` x${esc(l.quantity)}` : ''}</td><td class="r">${esc(l.total)}</td></tr>`).join('')
  const taxes = bill.taxSummary.map((t) => `<tr><td>${esc(t.name)} ${esc(t.ratePercent)}%</td><td class="r">${esc(t.amount)}</td></tr>`).join('')
  const pays = bill.payments.map((p) => `<tr><td>${esc(p.method)}</td><td class="r">${esc(p.amount)}</td></tr>`).join('') + (bill.payments.some((p) => Number(p.tipAmount ?? 0) > 0) ? `<tr><td>Tip (not part of bill)</td><td class="r">${bill.payments.reduce((a, p) => a + Number(p.tipAmount ?? 0), 0).toFixed(2)}</td></tr>` : '')
  return page(bill.billNumber, `<h1>${esc(name)}</h1>${outlet?.addressLine1 ? `<p class="c">${esc(outlet.addressLine1)}${outlet.city ? ', ' + esc(outlet.city) : ''}</p>` : ''}${(h?.gstin || outlet?.gstin) ? `<p class="c">GSTIN ${esc(h?.gstin || outlet?.gstin)}</p>` : ''}
    <p class="c"><b>${esc(h?.documentTitle || outlet?.documentTitle || 'Bill')}</b></p>${duplicate ? '<p class="dup">** DUPLICATE **</p>' : ''}
    <p>No. ${esc(bill.billNumber)}<br>${esc(new Date(bill.generatedAt).toLocaleString())}${bill.deviceOrderNo ? `<br>Order ${esc(bill.deviceOrderNo)}` : ''}${bill.customerName ? `<br>${esc(bill.customerName)}` : ''}</p><hr>
    <table>${rows}</table><hr><table><tr><td>Subtotal</td><td class="r">${esc(bill.subtotal)}</td></tr>${Number(bill.discountTotal) ? `<tr><td>Discount</td><td class="r">-${esc(bill.discountTotal)}</td></tr>` : ''}${taxes}${Number(bill.roundOff) ? `<tr><td>Round off</td><td class="r">${esc(bill.roundOff)}</td></tr>` : ''}
    <tr><td><b>Total</b></td><td class="r"><b>${esc(bill.grandTotal)}</b></td></tr></table>${pays ? `<hr><table>${pays}</table>` : ''}${outlet?.billFooter ? `<hr><p class="c">${esc(outlet.billFooter)}</p>` : ''}`)
}

export function kotHtml(o: LocalOrder, kotId: string, duplicate: boolean): string | null {
  const k = o.kots.find((x) => x.id === kotId); if (!k) return null
  const rows = o.items.filter((i) => k.itemIds.includes(i.id) && i.status === 'ACTIVE').map((i) => `<tr><td>${esc(i.quantity)} x ${esc(i.name)}${i.modifiers.length ? `<br>&nbsp;&nbsp;${esc(i.modifiers.map((m) => m.name).join(', '))}` : ''}${i.notes ? `<br>&nbsp;&nbsp;<i>${esc(i.notes)}</i>` : ''}</td></tr>`).join('')
  return page('KOT ' + k.kotNo, `<h1>KOT ${esc(k.kotNo)}</h1>${duplicate ? '<p class="dup">** DUPLICATE **</p>' : ''}<p class="c">${esc(k.stationName ?? 'Kitchen')}</p><p>${o.tableName ? 'Table ' + esc(o.tableName) : esc(o.orderType)} · Order ${esc(o.orderNo)}<br>${esc(new Date(k.sentAt).toLocaleTimeString())}</p><hr><table>${rows}</table>`)
}

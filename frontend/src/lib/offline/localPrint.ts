import type { Bill } from '../../pages/pos/types'
import type { LocalOrder } from './db'
import type { PrintOutlet } from './offlinePrint'

/** Printing straight to the Galla print agent on this PC (127.0.0.1), so bills and kitchen tickets print with no internet (plan 24.8). */
export type PrintLine = { left: string; right?: string; align?: 'center'; bold?: boolean }
export type PrintDocument = { type: 'BILL' | 'KOT'; lines: PrintLine[] }

const KEY = 'galla.localPrint'
export const LOCAL_PRINT_URL = 'http://127.0.0.1:9171'

/** The agent's pairing token, saved on this device only. */
export function getLocalPrintToken(): string | null { try { return localStorage.getItem(KEY) || null } catch { return null } }
export function setLocalPrintToken(token: string | null): void { try { if (token && token.trim()) localStorage.setItem(KEY, token.trim()); else localStorage.removeItem(KEY) } catch { /* storage unavailable */ } }

export function billDocument(bill: Bill, outlet: PrintOutlet | null, duplicate: boolean): PrintDocument {
  const h = bill.header; const L: PrintLine[] = []
  const name = h?.legalName || outlet?.legalName || outlet?.name || ''
  if (name) L.push({ left: name, align: 'center', bold: true })
  if (outlet?.addressLine1) L.push({ left: outlet.addressLine1 + (outlet.city ? ', ' + outlet.city : ''), align: 'center' })
  const gstin = h?.gstin || outlet?.gstin; if (gstin) L.push({ left: 'GSTIN ' + gstin, align: 'center' })
  L.push({ left: h?.documentTitle || outlet?.documentTitle || 'Bill', align: 'center', bold: true })
  if (duplicate) L.push({ left: '** DUPLICATE **', align: 'center', bold: true })
  L.push({ left: 'No. ' + bill.billNumber }, { left: new Date(bill.generatedAt).toLocaleString() })
  if (bill.deviceOrderNo) L.push({ left: 'Order ' + bill.deviceOrderNo })
  if (bill.customerName) L.push({ left: bill.customerName })
  L.push({ left: '------------------------------------------' })
  for (const l of bill.lines) L.push({ left: l.name + (l.type === 'ITEM' ? ' x' + l.quantity : ''), right: l.total })
  L.push({ left: '------------------------------------------' }, { left: 'Subtotal', right: bill.subtotal })
  if (Number(bill.discountTotal)) L.push({ left: 'Discount', right: '-' + bill.discountTotal })
  for (const t of bill.taxSummary) L.push({ left: `${t.name} ${t.ratePercent}%`, right: t.amount })
  if (Number(bill.roundOff)) L.push({ left: 'Round off', right: bill.roundOff })
  L.push({ left: 'Total', right: bill.grandTotal, bold: true })
  for (const p of bill.payments) L.push({ left: p.method, right: p.amount })
  const tips = bill.payments.reduce((a, p) => a + Number(p.tipAmount ?? 0), 0)
  if (tips > 0) L.push({ left: 'Tip (not part of bill)', right: tips.toFixed(2) })
  if (outlet?.billFooter) L.push({ left: outlet.billFooter, align: 'center' })
  return { type: 'BILL', lines: L }
}

export function kotDocument(o: LocalOrder, kotId: string, duplicate: boolean): PrintDocument | null {
  const k = o.kots.find((x) => x.id === kotId); if (!k) return null
  const L: PrintLine[] = [{ left: 'KOT ' + k.kotNo, align: 'center', bold: true }]
  if (duplicate) L.push({ left: '** DUPLICATE **', align: 'center', bold: true })
  L.push({ left: k.stationName ?? 'Kitchen', align: 'center' }, { left: `${o.tableName ? 'Table ' + o.tableName : o.orderType} - Order ${o.orderNo}` }, { left: new Date(k.sentAt).toLocaleTimeString() }, { left: '------------------------------------------' })
  for (const i of o.items.filter((x) => k.itemIds.includes(x.id) && x.status === 'ACTIVE')) {
    L.push({ left: `${i.quantity} x ${i.name}`, bold: true })
    if (i.modifiers.length) L.push({ left: '  ' + i.modifiers.map((m) => m.name).join(', ') })
    if (i.notes) L.push({ left: '  ' + i.notes })
  }
  return { type: 'KOT', lines: L }
}

/** Sends the document to the agent. True only when the agent answered that it printed; any other outcome (no agent, wrong token, printer down, browser blocks the call) returns false so the caller can fall back to the print dialog. */
export async function sendLocal(doc: PrintDocument, token: string | null = getLocalPrintToken(), fetcher: typeof fetch = fetch): Promise<boolean> {
  if (!token) return false
  const ctl = typeof AbortController !== 'undefined' ? new AbortController() : null; const timer = ctl ? setTimeout(() => ctl.abort(), 3000) : null
  try {
    const r = await fetcher(LOCAL_PRINT_URL + '/print', { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Galla-Print-Token': token }, body: JSON.stringify(doc), signal: ctl?.signal })
    return r.ok
  } catch { return false } finally { if (timer) clearTimeout(timer) }
}

/** Asks the agent if it is there and has a printer for bills and kitchen tickets. Never shows printer addresses (the agent does not give any). */
export async function checkLocalAgent(token: string | null = getLocalPrintToken(), fetcher: typeof fetch = fetch): Promise<'OK' | 'NO_TOKEN' | 'TOKEN_REFUSED' | 'NOT_REACHABLE' | { missing: string[] }> {
  if (!token) return 'NO_TOKEN'
  try {
    const r = await fetcher(LOCAL_PRINT_URL + '/health', { headers: { 'X-Galla-Print-Token': token } })
    if (r.status === 401) return 'TOKEN_REFUSED'
    if (!r.ok) return 'NOT_REACHABLE'
    const j = await r.json() as { printers?: { BILL?: boolean; KOT?: boolean } }; const missing = (['BILL', 'KOT'] as const).filter((k) => !j.printers?.[k])
    return missing.length ? { missing } : 'OK'
  } catch { return 'NOT_REACHABLE' }
}

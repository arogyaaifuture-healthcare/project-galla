import DecimalLib from 'decimal.js'
import { api, ApiError } from '../api'
import { nextSyncSeq } from './counters'
import { offlineDb, type LocalBill, type LocalOrder, type SyncState } from './db'
import { writeLog } from './log'
import { forgetThisDevice, type Terminal } from './terminal'

/**
 * Sending what was done offline to the server (plan 24.6). Each order travels as ONE document holding the order, its kitchen tickets, bills and payments.
 * The server merges a document by id, so sending it again after a lost answer, or again with a few more lines, can never double anything.
 * Orders are sent oldest first. A failure is retried with a growing pause; after 5 refusals the order is parked and shown to the owner, never dropped.
 */
const Decimal = DecimalLib.clone({ precision: 28, rounding: DecimalLib.ROUND_HALF_UP })
export const BATCH = 50
export const PARK_AFTER = 5
export const backoffMs = (failures: number) => Math.min(300_000, 5_000 * 2 ** Math.max(0, failures - 1))

type Doc = Record<string, unknown>
const numberOf = (deviceNo: string) => Number(deviceNo.slice(deviceNo.lastIndexOf('-') + 1))
const two = (v: InstanceType<typeof Decimal>) => v.toFixed(2)

/** The order as the server wants it (ORDER_SYNC, schema 1). */
export function orderDoc(o: LocalOrder, bills: LocalBill[], t: Terminal): Doc {
  return {
    id: o.id, deviceOrderNo: numberOf(o.orderNo), orderType: o.orderType, tableId: o.tableId, notes: o.notes, businessDate: o.businessDate, createdAt: o.createdAt,
    items: o.items.filter((i) => i.status === 'ACTIVE').map((i) => ({ id: i.id, menuItemId: i.menuItemId, variantId: i.variantId, name: i.name, quantity: i.quantity, unitPrice: i.unitPrice, listUnitPrice: i.listUnitPrice, notes: i.notes,
      kotId: i.kotId, stationId: i.stationId, taxProfileId: i.taxProfileId, modifiers: i.modifiers.map((m) => ({ id: m.id ?? null, name: m.name, price: m.price })), createdAt: i.createdAt })),
    kots: o.kots.map((k) => ({ id: k.id, deviceKotNo: numberOf(k.kotNo), stationId: k.stationId, sentAt: k.sentAt })),
    bills: bills.filter((r) => r.orderId === o.id).sort((a, b) => a.seq - b.seq).map((r) => {
      const b = r.bill
      return { id: r.id, series: t.seriesCode, fiscalYear: r.fiscalYear, seq: r.seq, billNumber: b.billNumber, pricesIncludeTax: b.pricesIncludeTax, subtotal: b.subtotal, discountType: r.discount?.type ?? null, discountValue: r.discount?.value ?? null,
        discountTotal: b.discountTotal, discountReason: b.discountReason, serviceChargeTotal: b.serviceChargeTotal, taxTotal: b.taxTotal, totalBeforeRoundOff: b.totalBeforeRoundOff, roundOff: b.roundOff, grandTotal: b.grandTotal,
        customerName: b.customerName, customerPhone: b.customerPhone ?? null, userId: r.userId, generatedAt: b.generatedAt,
        lines: b.lines.map((l) => ({ lineNo: l.lineNo, type: l.type, orderItemId: l.orderItemId, name: l.name, quantity: l.quantity, unitPrice: l.unitPrice, gross: l.gross, discount: l.discount, taxable: two(new Decimal(l.total).minus(l.tax)),
          tax: l.tax, total: l.total, taxes: l.taxes.map((x) => ({ name: x.name, ratePercent: x.ratePercent, amount: x.amount })) })),
        payments: b.payments.map((p) => ({ id: p.id, method: p.method, amount: p.amount, tendered: p.tenderedAmount, change: p.changeAmount, reference: p.reference ?? null, createdAt: p.createdAt, ...(p.tipAmount && Number(p.tipAmount) > 0 ? { tip: p.tipAmount } : {}), ...(p.paymentAccountId ? { paymentAccountId: p.paymentAccountId } : {}) })) }
    }),
  }
}

/** A short fingerprint of a document: two equal documents have the same one, so unchanged orders are not sent again. */
export function fingerprint(doc: Doc): string {
  const s = JSON.stringify(doc); let h = 0x811c9dc5
  for (let i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 0x01000193) >>> 0 }
  return `${s.length}:${h.toString(16)}`
}

async function documents(t: Terminal): Promise<{ order: LocalOrder; doc: Doc; fp: string }[]> {
  const orders = (await offlineDb.orders.where('tenantId').equals(t.tenantId).toArray()).filter((o) => o.deviceId === t.deviceId).sort((a, b) => a.createdAt.localeCompare(b.createdAt))
  const bills = await offlineDb.bills.where('tenantId').equals(t.tenantId).toArray()
  return orders.map((order) => { const doc = orderDoc(order, bills, t); return { order, doc, fp: fingerprint(doc) } })
}

/** True when the server already has this order exactly as it is on this terminal. */
export async function isCurrent(orderId: string): Promise<boolean> {
  const s = await offlineDb.sync.get(orderId); if (!s || s.status !== 'SYNCED') return false
  const o = await offlineDb.orders.get(orderId); if (!o) return true
  const t = await offlineDb.terminal.get('this'); if (!t) return false
  const bills = await offlineDb.bills.where('orderId').equals(orderId).toArray()
  return fingerprint(orderDoc(o, bills, t)) === s.fingerprint
}

/** `oldestAt` is when the oldest order still waiting to be sent was made (ms), so the screen can turn amber after 1 hour and red after 12. */
export type SyncSummary = { pending: number; parked: number; synced: number; lastError: string | null; nextTryAt: number | null; oldestAt: number | null }
export async function syncSummary(tenantId: string): Promise<SyncSummary> {
  const t = await offlineDb.terminal.get('this'); const empty: SyncSummary = { pending: 0, parked: 0, synced: 0, lastError: null, nextTryAt: null, oldestAt: null }
  if (!t || t.tenantId !== tenantId) return empty
  const docs = await documents(t); const states = new Map((await offlineDb.sync.where('tenantId').equals(tenantId).toArray()).map((s) => [s.orderId, s]))
  let pending = 0, parked = 0, synced = 0; let lastError: string | null = null; let next: number | null = null; let oldest: number | null = null
  const waiting = (d: { order: LocalOrder }) => { const at = Date.parse(d.order.createdAt); if (!Number.isNaN(at)) oldest = oldest === null ? at : Math.min(oldest, at) }
  for (const d of docs) {
    const s = states.get(d.order.id)
    if (s && s.fingerprint === d.fp && s.status === 'SYNCED') synced++
    else if (s && s.fingerprint === d.fp && s.status === 'PARKED') { parked++; waiting(d); lastError = s.lastError ?? lastError }
    else { pending++; waiting(d); if (s?.lastError) lastError = s.lastError; if (s && s.fingerprint === d.fp && s.nextTryAt > 0) next = next === null ? s.nextTryAt : Math.min(next, s.nextTryAt) }
  }
  return { pending, parked, synced, lastError, nextTryAt: next, oldestAt: oldest }
}

/** True when this device holds no orders Galla is still waiting for (also true on a device that is not a paired counter). */
export async function queueIsEmpty(): Promise<boolean> {
  try {
    const t = await offlineDb.terminal.get('this'); if (!t) return true
    const s = await syncSummary(t.tenantId); return s.pending + s.parked === 0
  } catch { return true }
}

/** How worried the screen should look about the oldest unsent order: amber after 1 hour, red after 12 hours. */
export function queueAge(oldestAt: number | null, now: number = Date.now()): 'fresh' | 'amber' | 'red' {
  if (oldestAt === null) return 'fresh'
  const hours = (now - oldestAt) / 3_600_000
  return hours >= 12 ? 'red' : hours >= 1 ? 'amber' : 'fresh'
}

type Command = { commandId: string; deviceSeq: number; type: 'ORDER_SYNC'; schemaVersion: 1; aggregateId: string; clientCreatedAt: string; payload: Doc }
type Result = { commandId: string; result: 'APPLIED' | 'CONFLICT_FLAGGED' | 'DUPLICATE' | 'REJECTED'; error?: string | null; serverOrderNo?: number | null; conflicts?: string[] }
export type Sender = (t: Terminal, commands: Command[]) => Promise<{ results: Result[] }>
const defaultSender: Sender = (t, commands) => api('/sync/push', { method: 'POST', headers: { 'X-Device-Key': t.deviceKey }, body: JSON.stringify({ commands }) })

export type SyncOutcome = 'nothing' | 'sent' | 'offline' | 'switched-off'

/** One pass: sends every order the server does not yet have in its current form. `force` also retries parked orders and ignores waiting times. */
export async function syncNow(t: Terminal, opts: { now?: number; force?: boolean; send?: Sender } = {}): Promise<SyncOutcome> {
  const now = opts.now ?? Date.now(); const send = opts.send ?? defaultSender
  const due: { order: LocalOrder; doc: Doc; fp: string; state: SyncState }[] = []
  for (const d of await documents(t)) {
    let s = await offlineDb.sync.get(d.order.id)
    if (s && s.fingerprint === d.fp) {
      if (s.status === 'SYNCED') continue
      if (!opts.force && (s.status === 'PARKED' || s.nextTryAt > now)) continue
      if (opts.force && s.status === 'PARKED') s = { ...s, status: 'PENDING', failures: 0, nextTryAt: 0 }
    } else {
      // new or changed since last time: a fresh command with the next number in this terminal's sequence
      s = { orderId: d.order.id, tenantId: t.tenantId, commandId: '', deviceSeq: 0, fingerprint: d.fp, status: 'PENDING', serverOrderNo: s?.serverOrderNo ?? null, failures: 0, nextTryAt: 0, lastError: null, updatedAt: now }
    }
    if (!s.commandId) { s = { ...s, commandId: crypto.randomUUID(), deviceSeq: await nextSyncSeq(t, now) } }
    await offlineDb.sync.put({ ...s, updatedAt: now })
    due.push({ ...d, state: s })
  }
  if (due.length === 0) return 'nothing'
  due.sort((a, b) => a.state.deviceSeq - b.state.deviceSeq)
  for (let i = 0; i < due.length; i += BATCH) {
    const chunk = due.slice(i, i + BATCH)
    const commands: Command[] = chunk.map((c) => ({ commandId: c.state.commandId, deviceSeq: c.state.deviceSeq, type: 'ORDER_SYNC', schemaVersion: 1, aggregateId: c.order.id, clientCreatedAt: new Date(now).toISOString(), payload: c.doc }))
    let answer: { results: Result[] }
    try { answer = await send(t, commands) } catch (e) {
      if (e instanceof ApiError && (e.code === 'DEVICE_REVOKED' || e.code === 'DEVICE_NOT_PAIRED')) { await forgetThisDevice(); return 'switched-off' }
      const network = e instanceof ApiError && e.status === 0
      void writeLog(t.tenantId, 'SYNC', network ? `No internet: ${chunk.length} order(s) kept for later` : `Server refused ${chunk.length} order(s): ${e instanceof Error ? e.message : 'error'}`, now)
      for (const c of chunk) {
        const failures = c.state.failures + 1
        await offlineDb.sync.put({ ...c.state, failures, status: !network && e instanceof ApiError && e.status < 500 && failures >= PARK_AFTER ? 'PARKED' : 'PENDING', nextTryAt: now + backoffMs(failures), lastError: network ? null : (e instanceof Error ? e.message : 'Could not send'), updatedAt: now })
      }
      return network ? 'offline' : 'sent'
    }
    const byId = new Map(answer.results.map((r) => [r.commandId, r]))
    const bad = answer.results.filter((r) => r.result === 'REJECTED').length
    void writeLog(t.tenantId, 'SYNC', `Sent ${chunk.length} order(s): ${chunk.length - bad} accepted${bad ? `, ${bad} refused` : ''}`, now)
    for (const c of chunk) {
      const r = byId.get(c.state.commandId)
      if (r && r.result !== 'REJECTED') { await offlineDb.sync.put({ ...c.state, status: 'SYNCED', serverOrderNo: r.serverOrderNo ?? c.state.serverOrderNo, failures: 0, nextTryAt: 0, lastError: null, updatedAt: now }); continue }
      const failures = c.state.failures + 1
      // a refused command is stored by the server under its number, so the next try is a new command
      await offlineDb.sync.put({ ...c.state, commandId: '', deviceSeq: 0, failures, status: failures >= PARK_AFTER ? 'PARKED' : 'PENDING', nextTryAt: now + backoffMs(failures), lastError: r?.error ?? 'The server did not answer for this order', updatedAt: now })
    }
  }
  return 'sent'
}

/** The server's number of an order that was made offline, for the `#45 · C-12` display. */
export async function serverNumberOf(orderId: string): Promise<number | null> { return (await offlineDb.sync.get(orderId))?.serverOrderNo ?? null }

/** Forgets orders the server has had in full for a while, so the terminal's storage does not fill up. Unsynced or parked orders are never removed. */
export async function pruneSynced(tenantId: string, now: number = Date.now(), keepDays = 3): Promise<number> {
  const limit = now - keepDays * 86_400_000; let n = 0
  for (const s of await offlineDb.sync.where('tenantId').equals(tenantId).toArray()) {
    if (s.status !== 'SYNCED' || s.updatedAt > limit) continue
    const o = await offlineDb.orders.get(s.orderId); if (o && (o.status === 'OPEN' || o.status === 'BILLED')) continue
    if (!(await isCurrent(s.orderId))) continue
    await offlineDb.transaction('rw', offlineDb.orders, offlineDb.bills, offlineDb.sync, async () => { await offlineDb.bills.where('orderId').equals(s.orderId).delete(); await offlineDb.orders.delete(s.orderId); await offlineDb.sync.delete(s.orderId) }); n++
  }
  return n
}

/** Everything the server does not have yet, as a file the owner can keep or send to support, for the day something goes wrong with this device. */
export async function exportUnsynced(t: Terminal): Promise<{ filename: string; json: string; count: number }> {
  const states = new Map((await offlineDb.sync.where('tenantId').equals(t.tenantId).toArray()).map((s) => [s.orderId, s]))
  const missing = (await documents(t)).filter((d) => { const s = states.get(d.order.id); return !(s && s.status === 'SYNCED' && s.fingerprint === d.fp) })
  const json = JSON.stringify({ app: 'galla', kind: 'unsynced-orders', terminal: { name: t.name, series: t.seriesCode }, exportedAt: new Date().toISOString(), orders: missing.map((d) => d.doc) }, null, 2)
  return { filename: `galla-unsynced-${t.seriesCode}-${new Date().toISOString().slice(0, 10)}.json`, json, count: missing.length }
}
export function downloadText(filename: string, text: string): void {
  const url = URL.createObjectURL(new Blob([text], { type: 'application/json' })); const a = document.createElement('a'); a.href = url; a.download = filename; document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(url), 10_000)
}

import DecimalLib from 'decimal.js'
import { ApiError } from '../api'
import { BillError, calculate, type CalcLine, type CalcOptions, type CalcResult } from '../billCalculator'
import type { Bill, BillHeader, BillInput, BillLine, BillPreview, Payment, TaxPart } from '../../pages/pos/types'
import { nextBillNumber } from './counters'
import { offlineDb, type LocalBill, type LocalOrder } from './db'
import { businessDate, fiscalYearLabel } from './deviceRules'
import type { EngineContext } from './orderEngine'

/**
 * Bills and cash/card payments on a counter with no internet (plan 24.2 and 24.5). The numbers come from the ported bill calculator
 * (the same one the server is tested against); the bill number from this counter's own series. The server recomputes every bill when it syncs.
 */
export type BillingPackData = {
  timezone: string; dayStartHour: number; fiscalYearStartMonth: number; pricesIncludeTax: boolean; roundOffMode: string; serviceChargePercent: number | string
  serviceChargeTax: { name: string; ratePercent: number | string }[]; cashierDiscountLimitPercent: number | string | null; itemTaxes: { menuItemId: string; parts: { name: string; ratePercent: number | string }[] }[]
}
export type BillContext = EngineContext & { pack: BillingPackData; role: string; userId: string; header?: BillHeader | null }

const Decimal = DecimalLib.clone({ precision: 28, rounding: DecimalLib.ROUND_HALF_UP })
type Dec = InstanceType<typeof Decimal>
const m = (d: Dec) => d.toDecimalPlaces(2, Decimal.ROUND_HALF_UP).toFixed(2)
const plain = (v: Dec | string | number) => new Decimal(v).toFixed()
const unprocessable = (code: string, message: string) => new ApiError(422, code, message)
const conflict = (code: string, message: string) => new ApiError(409, code, message)
const notFound = (what: string) => new ApiError(404, 'NOT_FOUND', what + ' not found')
const idOf = (c: EngineContext) => (c.newId ?? (() => crypto.randomUUID()))()
const nowOf = (c: EngineContext) => (c.now ?? (() => new Date()))()

const allowed = (o: LocalOrder) => { if (o.status !== 'OPEN' && o.status !== 'BILLED') throw conflict('ORDER_CLOSED', `This order is ${o.status.toLowerCase()} and cannot be billed`) }

/** Lines not yet on a bill, in the order they were added. */
const billable = (o: LocalOrder) => o.items.filter((i) => i.status === 'ACTIVE' && !i.billId)

type Computed = { items: LocalOrder['items']; result: CalcResult; lines: CalcLine[]; discount: [('PERCENT' | 'AMOUNT'), string] | null; reason: string | null }

function compute(c: BillContext, o: LocalOrder, input: BillInput): Computed {
  const all = billable(o); let items = all
  const chosen = input.orderItemIds
  if (chosen && chosen.length > 0) {
    if (new Set(chosen).size !== chosen.length) throw unprocessable('ITEM_DUPLICATE', 'A line was chosen twice')
    items = all.filter((b) => chosen.includes(b.id))
    if (items.length !== chosen.length) throw conflict('ITEM_NOT_BILLABLE', 'One of the chosen lines is already billed, cancelled or not in this order')
  }
  if (items.length === 0) throw conflict('NO_ITEMS_TO_BILL', 'There is nothing left to bill on this order')
  const tax = new Map(c.pack.itemTaxes.map((t) => [t.menuItemId, t.parts]))
  const lines: CalcLine[] = items.map((b, idx) => ({ id: String(idx).padStart(5, '0'), name: b.name, qty: b.quantity, unitPrice: b.unitPrice, comps: (tax.get(b.menuItemId) ?? []).map((p) => [p.name, String(p.ratePercent)] as [string, string]) }))
  let discount: Computed['discount'] = null; let reason: string | null = null
  if (input.discountType || input.discountValue) {
    if (!input.discountType || !input.discountValue) throw unprocessable('DISCOUNT_INCOMPLETE', 'Choose a discount type and value')
    discount = [input.discountType, input.discountValue]; reason = (input.discountReason ?? '').trim()
    if (!reason) throw unprocessable('DISCOUNT_REASON_REQUIRED', 'A reason is required for any discount')
  }
  const opts: CalcOptions = { pricesIncludeTax: c.pack.pricesIncludeTax, roundOffMode: c.pack.roundOffMode === 'NONE' ? 'NONE' : 'NEAREST_1', discount,
    serviceChargePercent: String(c.pack.serviceChargePercent ?? 0), serviceChargeComps: c.pack.serviceChargeTax.map((p) => [p.name, String(p.ratePercent)] as [string, string]) }
  let result: CalcResult
  try { result = calculate(lines, opts) } catch (e) {
    if (e instanceof BillError) throw unprocessable(e.code, e.code === 'DISCOUNT_EXCEEDS_SUBTOTAL' ? 'The discount is more than the bill' : 'Check the discount value')
    throw e
  }
  return { items, result, lines, discount, reason }
}

function viewLines(r: CalcResult, items: LocalOrder['items']): { lines: BillLine[]; taxSummary: TaxPart[] } {
  const lines: BillLine[] = r.lines.map((l, i) => {
    const it = l.type === 'ITEM' ? items[i] : undefined
    return { lineNo: i + 1, orderItemId: it?.id ?? null, type: l.type, name: l.name, quantity: it ? plain(it.quantity) : '1', unitPrice: it ? m(new Decimal(it.unitPrice)) : m(l.gross), gross: m(l.gross), discount: m(l.discount),
      tax: m(l.tax), total: m(l.total), hsn: null, taxes: l.comps.map(([name, rate, amount]) => ({ name, ratePercent: plain(rate), amount: m(amount) })) }
  })
  const sum = new Map<string, { name: string; rate: Dec; amount: Dec }>()
  for (const l of r.lines) for (const [name, rate, amount] of l.comps) { const k = name + '|' + plain(rate); const cur = sum.get(k); sum.set(k, { name, rate, amount: (cur?.amount ?? new Decimal(0)).plus(amount) }) }
  const taxSummary = [...sum.entries()].sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0)).map(([, v]) => ({ name: v.name, ratePercent: plain(v.rate), amount: m(v.amount) }))
  return { lines, taxSummary }
}
const serviceCharge = (r: CalcResult) => r.lines.filter((l) => l.type === 'SERVICE_CHARGE').reduce((s, l) => s.plus(l.gross), new Decimal(0))

function previewOf(c: BillContext, k: Computed): BillPreview {
  const r = k.result; const v = viewLines(r, k.items)
  return { pricesIncludeTax: c.pack.pricesIncludeTax, subtotal: m(r.subtotal), discountTotal: m(r.discountTotal), serviceChargeTotal: m(serviceCharge(r)), taxTotal: m(r.taxTotal), totalBeforeRoundOff: m(r.totalBeforeRoundOff),
    roundOff: m(r.roundOff), grandTotal: m(r.grandTotal), lines: v.lines, taxSummary: v.taxSummary }
}

export async function previewBill(c: BillContext, orderId: string, input: BillInput): Promise<BillPreview> {
  const o = await offlineDb.orders.get(orderId); if (!o) throw notFound('Order'); allowed(o)
  return previewOf(c, compute(c, o, input))
}

/** Order status after a bill or payment change (plan 5.1), same rule as the server. */
function recompute(o: LocalOrder, bills: LocalBill[]) {
  if (o.status === 'CANCELLED') return
  const active = o.items.filter((i) => i.status === 'ACTIVE'); const live = bills.filter((b) => b.bill.status !== 'VOID')
  const liveIds = new Set(live.map((b) => b.id))
  const billed = active.filter((i) => i.billId && liveIds.has(i.billId)).length
  if (active.length === 0) o.status = 'OPEN'
  else if (billed === active.length) o.status = live.some((b) => b.bill.status === 'GENERATED') ? 'BILLED' : 'PAID'
  else o.status = 'OPEN'
}

export async function generateBill(c: BillContext, orderId: string, input: BillInput): Promise<Bill> {
  const at = nowOf(c)
  return offlineDb.transaction('rw', offlineDb.orders, offlineDb.bills, offlineDb.counters, async () => {
    const o = await offlineDb.orders.get(orderId); if (!o) throw notFound('Order'); allowed(o)
    const k = compute(c, o, input); const r = k.result
    if (k.discount && c.role === 'CASHIER') {
      const limit = new Decimal(String(c.pack.cashierDiscountLimitPercent ?? 0))
      const effective = r.subtotal.isZero() ? new Decimal(0) : r.discountTotal.times(100).dividedBy(r.subtotal).toDecimalPlaces(6, Decimal.ROUND_HALF_UP)
      if (effective.gt(limit)) throw conflict('MANAGER_NEEDED_ONLINE', 'This discount is above what a cashier may give. A manager must approve it, and that needs the internet.')
    }
    const local = new Intl.DateTimeFormat('en-CA', { timeZone: c.pack.timezone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(at)
    const fy = fiscalYearLabel(local, c.pack.fiscalYearStartMonth)
    const n = await nextBillNumber(c.terminal, fy, at.getTime())
    const paidNow = r.grandTotal.isZero(); const id = idOf(c)
    const bill: Bill = { ...previewOf(c, k), header: c.header ?? null, id, orderId, orderNo: 0, deviceOrderNo: o.orderNo, billNumber: n.number, status: paidNow ? 'PAID' : 'GENERATED', generatedAt: at.toISOString(),
      discountReason: k.reason || null, amountPaid: '0.00', remaining: m(r.grandTotal), customerName: input.customerName?.trim() || null, customerPhone: input.customerPhone?.trim() || null, payments: [] }
    const row: LocalBill = { id, tenantId: c.terminal.tenantId, orderId, deviceId: c.terminal.deviceId, userId: c.userId, seq: n.seq, fiscalYear: fy, businessDate: businessDate(at.toISOString(), c.pack.timezone, c.pack.dayStartHour), itemIds: k.items.map((i) => i.id), discount: k.discount ? { type: k.discount[0], value: k.discount[1] } : null, bill }
    await offlineDb.bills.put(row)
    for (const i of o.items) if (row.itemIds.includes(i.id)) i.billId = id
    recompute(o, [...(await offlineDb.bills.where('orderId').equals(orderId).toArray())])
    await offlineDb.orders.put(o)
    return bill
  })
}

export type PaymentInput = { method: string; amount: string; tenderedAmount?: string | null; reference?: string | null }

/** Cash, card and other manual payments. UPI needs its QR and confirmation, which come with the server's flow. */
export async function payBill(c: BillContext, billId: string, input: PaymentInput): Promise<Bill> {
  const at = nowOf(c)
  return offlineDb.transaction('rw', offlineDb.orders, offlineDb.bills, async () => {
    const row = await offlineDb.bills.get(billId); if (!row) throw notFound('Bill'); const b = row.bill
    if (b.status === 'VOID') throw conflict('BILL_VOID', 'A void bill cannot take payments')
    if (b.status === 'PAID') throw conflict('BILL_ALREADY_PAID', 'This bill is already fully paid')
    if (input.method === 'UPI') throw unprocessable('UPI_NEEDS_INTERNET', 'UPI payments need the internet for now. Take cash or card, or wait until the internet is back.')
    if (!['CASH', 'CARD', 'OTHER'].includes(input.method)) throw unprocessable('METHOD_INVALID', 'Choose cash, card or other')
    if (!/^\d{1,10}(\.\d{1,2})?$/.test(input.amount)) throw unprocessable('AMOUNT_INVALID', 'Amount must have at most 2 decimals')
    const amount = new Decimal(input.amount)
    if (amount.lte(0)) throw unprocessable('AMOUNT_INVALID', 'Amount must be greater than zero')
    const paid = new Decimal(b.amountPaid); const remaining = new Decimal(b.grandTotal).minus(paid)
    if (amount.gt(remaining)) throw unprocessable('AMOUNT_EXCEEDS_REMAINING', `Amount is more than the ${m(remaining)} still due`)
    let tendered: string | null = null; let change: string | null = null
    if (input.method === 'CASH') {
      const t = input.tenderedAmount ? new Decimal(input.tenderedAmount) : amount
      if (t.lt(amount)) throw unprocessable('TENDERED_TOO_LOW', 'The cash given is less than the amount being paid')
      tendered = m(t); change = m(t.minus(amount))
    } else if (input.tenderedAmount) throw unprocessable('TENDERED_CASH_ONLY', 'Cash given only applies to cash payments')
    const p: Payment = { id: idOf(c), method: input.method, amount: m(amount), tenderedAmount: tendered, changeAmount: change, status: 'SUCCESS', createdAt: at.toISOString() }
    const total = paid.plus(amount)
    b.payments = [...b.payments, p]; b.amountPaid = m(total); b.remaining = m(new Decimal(b.grandTotal).minus(total))
    if (total.eq(b.grandTotal)) b.status = 'PAID'
    await offlineDb.bills.put(row)
    const o = await offlineDb.orders.get(row.orderId)
    if (o) { recompute(o, await offlineDb.bills.where('orderId').equals(row.orderId).toArray()); await offlineDb.orders.put(o) }
    return b
  })
}

export async function getBill(billId: string): Promise<Bill> { const r = await offlineDb.bills.get(billId); if (!r) throw notFound('Bill'); return r.bill }
export async function billsForOrder(orderId: string): Promise<Bill[]> {
  const rows = await offlineDb.bills.where('orderId').equals(orderId).toArray()
  return rows.sort((a, b) => a.bill.generatedAt.localeCompare(b.bill.generatedAt)).map((r) => r.bill)
}

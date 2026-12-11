import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it } from 'vitest'
import type { PosCatalog } from '../../pages/pos/types'
import { billsForOrder, cancelUpi, clearPendingUpi, confirmUpi, createUpiQr, generateBill, getBill, payBill, previewBill, upiLink, type BillContext, type BillingPackData } from './billEngine'
import { offlineDb } from './db'
import { addItem, getOrder, openOrder, sendToKitchen } from './orderEngine'
import type { Terminal } from './terminal'

const terminal: Terminal = { key: 'this', tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'Counter 1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1 }
const gst5 = [{ name: 'CGST', ratePercent: 2.5 }, { name: 'SGST', ratePercent: 2.5 }]
const catalog: PosCatalog = { etag: 'e', categories: [{ id: 'c1', name: 'Mains' }], groups: [], items: [
  { id: 'a', categoryId: 'c1', name: 'Item A', shortCode: null, basePrice: '100.00', foodType: 'VEG', available: true, variants: [], groupIds: [] },
  { id: 'b', categoryId: 'c1', name: 'Item B', shortCode: null, basePrice: '150.00', foodType: 'VEG', available: true, variants: [], groupIds: [] },
  { id: 'w', categoryId: 'c1', name: 'Water', shortCode: null, basePrice: '20.00', foodType: 'VEG', available: true, variants: [], groupIds: [] }] }
const pack = (o: Partial<BillingPackData> = {}): BillingPackData => ({ timezone: 'Asia/Kolkata', dayStartHour: 4, fiscalYearStartMonth: 4, pricesIncludeTax: false, roundOffMode: 'NEAREST_1', serviceChargePercent: 0, serviceChargeTax: [],
  cashierDiscountLimitPercent: 5, itemTaxes: [{ menuItemId: 'a', parts: gst5 }, { menuItemId: 'b', parts: gst5 }], ...o })
let n = 0
const ctx = (role = 'MANAGER', p: Partial<BillingPackData> = {}): BillContext => ({ terminal, catalog, timezone: 'Asia/Kolkata', dayStartHour: 4, pack: pack(p), role, userId: 'u1', now: () => new Date('2026-12-09T06:00:00Z'), newId: () => 'id' + ++n })
const fails = async (p: Promise<unknown>, code: string) => { await expect(p).rejects.toMatchObject({ code }) }
beforeEach(async () => { for (const t of [offlineDb.orders, offlineDb.bills, offlineDb.counters]) await t.clear(); n = 0 })
async function order(items: string[] = ['a', 'b']) {
  const c = ctx(); const id = (await openOrder(c, { orderType: 'TAKEAWAY' })).order.id
  for (const i of items) await addItem(c, id, { menuItemId: i, quantity: '1' })
  return id
}

describe('bill numbers (the golden vectors cover the calculator itself)', () => {
  it('works out the same totals as the server for tax on top, with round-off', async () => {
    const id = await order(); const b = await generateBill(ctx(), id, {})
    expect(b).toMatchObject({ subtotal: '250.00', taxTotal: '12.50', totalBeforeRoundOff: '262.50', roundOff: '0.50', grandTotal: '263.00', status: 'GENERATED', remaining: '263.00', amountPaid: '0.00' })
    expect(b.billNumber).toBe('C-2026-27-000001'); expect(b.deviceOrderNo).toBe('C-1'); expect(b.lines).toHaveLength(2)
    expect(b.lines[0]).toMatchObject({ lineNo: 1, name: 'Item A', gross: '100.00', tax: '5.00', total: '105.00', quantity: '1' })
    expect(b.taxSummary).toEqual([{ name: 'CGST', ratePercent: '2.5', amount: '6.25' }, { name: 'SGST', ratePercent: '2.5', amount: '6.25' }])
  })
  it('handles prices that include tax', async () => {
    const id = await order(['a']); const b = await generateBill({ ...ctx('MANAGER', { pricesIncludeTax: true }) }, id, {})
    expect(b).toMatchObject({ subtotal: '100.00', taxTotal: '4.76', grandTotal: '100.00' })
  })
  it('adds the service charge and keeps untaxed items untaxed', async () => {
    const id = await order(['a', 'b', 'w']); const b = await generateBill(ctx('MANAGER', { serviceChargePercent: 10 }), id, {})
    expect(b.serviceChargeTotal).toBe('27.00'); expect(b.lines.map((l) => l.type)).toEqual(['ITEM', 'ITEM', 'ITEM', 'SERVICE_CHARGE']); expect(b.grandTotal).toBe('310.00')
  })
  it('numbers bills one after another and shows the preview without using a number', async () => {
    const id1 = await order(); const id2 = await order(['w'])
    expect((await previewBill(ctx(), id1, {})).grandTotal).toBe('263.00')
    expect((await generateBill(ctx(), id1, {})).billNumber).toBe('C-2026-27-000001'); expect((await generateBill(ctx(), id2, {})).billNumber).toBe('C-2026-27-000002')
  })
})

describe('discounts', () => {
  it('needs a type, value and reason', async () => {
    const id = await order()
    await fails(generateBill(ctx(), id, { discountType: 'PERCENT' }), 'DISCOUNT_INCOMPLETE'); await fails(generateBill(ctx(), id, { discountType: 'PERCENT', discountValue: '10' }), 'DISCOUNT_REASON_REQUIRED')
    await fails(generateBill(ctx(), id, { discountType: 'AMOUNT', discountValue: '999', discountReason: 'x' }), 'DISCOUNT_EXCEEDS_SUBTOTAL')
  })
  it('a manager gives any discount; a cashier only up to the limit, and above it needs a manager online', async () => {
    const id = await order()
    const b = await generateBill(ctx('MANAGER'), id, { discountType: 'PERCENT', discountValue: '10', discountReason: 'regular' })
    expect(b).toMatchObject({ discountTotal: '25.00', grandTotal: '236.00', roundOff: '-0.26', discountReason: 'regular' })
    const id2 = await order()
    await fails(generateBill(ctx('CASHIER'), id2, { discountType: 'PERCENT', discountValue: '10', discountReason: 'regular' }), 'MANAGER_NEEDED_ONLINE')
    expect((await generateBill(ctx('CASHIER'), id2, { discountType: 'PERCENT', discountValue: '5', discountReason: 'regular' })).discountTotal).toBe('12.50')
  })
})

describe('what can be billed', () => {
  it('a split bill takes chosen lines; the rest stay to bill; nothing left is refused', async () => {
    const id = await order(); const items = (await getOrder(ctx(), id)).items
    const first = await generateBill(ctx(), id, { orderItemIds: [items[0].id] }); expect(first.subtotal).toBe('100.00')
    await fails(generateBill(ctx(), id, { orderItemIds: [items[0].id] }), 'ITEM_NOT_BILLABLE'); await fails(generateBill(ctx(), id, { orderItemIds: [items[1].id, items[1].id] }), 'ITEM_DUPLICATE')
    expect((await generateBill(ctx(), id, {})).subtotal).toBe('150.00')
    await fails(generateBill(ctx(), id, {}), 'NO_ITEMS_TO_BILL')
  })
  it('an order with nothing on it, or a paid one, cannot be billed', async () => {
    const empty = (await openOrder(ctx(), { orderType: 'TAKEAWAY' })).order.id; await fails(generateBill(ctx(), empty, {}), 'NO_ITEMS_TO_BILL')
    const id = await order(['w']); await offlineDb.orders.update(id, { status: 'PAID' }); await fails(generateBill(ctx(), id, {}), 'ORDER_CLOSED')
    await fails(generateBill(ctx(), 'ghost', {}), 'NOT_FOUND')
  })
  it('billing marks the order billed and its lines locked; a sent kitchen order can still be billed', async () => {
    const id = await order(['w']); await sendToKitchen(ctx(), id); await generateBill(ctx(), id, {})
    expect((await getOrder(ctx(), id)).order.status).toBe('BILLED')
    expect((await offlineDb.orders.get(id))!.items[0].billId).not.toBeNull()
  })
})

const upiPack: Partial<BillingPackData> = { paymentAccounts: [{ id: 'ac1', label: 'Counter UPI', vpa: 'shop@okbank', payeeName: 'Spice Hut', isDefault: true }, { id: 'ac2', label: 'Second', vpa: 'two@okbank', payeeName: null, isDefault: false }] }
describe('UPI with no internet', () => {
  beforeEach(() => clearPendingUpi())
  it('builds the same link as the server (escaping, 2 decimals, bill number as note)', () => {
    expect(upiLink('shop@okbank', "Raj's Café (Main)", '263', 'C-2026-27-000001')).toBe('upi://pay?pa=shop%40okbank&pn=Raj%27s%20Caf%C3%A9%20%28Main%29&am=263.00&cu=INR&tn=C-2026-27-000001')
  })
  it('shows a QR for the balance, then Payment received saves a finished UPI payment', async () => {
    const b = await generateBill(ctx('MANAGER', upiPack), await order(), {})
    const qr = await createUpiQr(ctx('MANAGER', upiPack), b.id)
    expect(qr).toMatchObject({ amount: '263.00', accountLabel: 'Counter UPI', upiId: 'shop@okbank', confirmation: 'MANUAL' }); expect(qr.qrPayload).toBe(`upi://pay?pa=shop%40okbank&pn=Spice%20Hut&am=263.00&cu=INR&tn=${b.billNumber}`)
    expect(new Date(qr.expiresAt).getTime()).toBe(new Date('2026-12-09T06:10:00Z').getTime())
    const paid = await confirmUpi(ctx('MANAGER', upiPack), qr.paymentId, ' UTR99 ')
    expect(paid).toMatchObject({ status: 'PAID', remaining: '0.00' }); expect(paid.payments[0]).toMatchObject({ id: qr.paymentId, method: 'UPI', amount: '263.00', reference: 'UTR99', paymentAccountId: 'ac1', status: 'SUCCESS' })
    await fails(confirmUpi(ctx('MANAGER', upiPack), qr.paymentId, null), 'NOT_FOUND')
  })
  it('uses the chosen account, names the payee by label when there is none, and a new QR replaces the old one', async () => {
    const b = await generateBill(ctx('MANAGER', upiPack), await order(), {})
    const first = await createUpiQr(ctx('MANAGER', upiPack), b.id); const second = await createUpiQr(ctx('MANAGER', upiPack), b.id, 'ac2')
    expect(second.qrPayload).toContain('pa=two%40okbank&pn=Second'); await fails(confirmUpi(ctx('MANAGER', upiPack), first.paymentId, null), 'NOT_FOUND')
    await fails(createUpiQr(ctx('MANAGER', upiPack), b.id, 'nope'), 'NO_PAYMENT_ACCOUNT')
  })
  it('collects only what is still due after a cash part-payment', async () => {
    const b = await generateBill(ctx('MANAGER', upiPack), await order(), {}); await payBill(ctx('MANAGER', upiPack), b.id, { method: 'CASH', amount: '63.00' })
    expect((await createUpiQr(ctx('MANAGER', upiPack), b.id)).amount).toBe('200.00')
  })
  it('an expired QR cannot be confirmed, and a cancelled one is gone', async () => {
    const b = await generateBill(ctx('MANAGER', upiPack), await order(), {}); const qr = await createUpiQr(ctx('MANAGER', upiPack), b.id)
    await fails(confirmUpi({ ...ctx('MANAGER', upiPack), now: () => new Date('2026-12-09T06:10:00Z') }, qr.paymentId, null), 'PAYMENT_EXPIRED'); await fails(confirmUpi(ctx('MANAGER', upiPack), qr.paymentId, null), 'NOT_FOUND')
    const again = await createUpiQr(ctx('MANAGER', upiPack), b.id); cancelUpi(again.paymentId); expect(() => cancelUpi(again.paymentId)).toThrow()
  })
  it('refuses a QR when no account is saved, or the bill is paid or void', async () => {
    const b = await generateBill(ctx(), await order(), {}); await fails(createUpiQr(ctx(), b.id), 'NO_PAYMENT_ACCOUNT')
    await payBill(ctx('MANAGER', upiPack), b.id, { method: 'CASH', amount: '263.00' }); await fails(createUpiQr(ctx('MANAGER', upiPack), b.id), 'BILL_ALREADY_PAID')
  })
})

describe('payments', () => {
  it('cash with change, then the rest by card, closes the bill and the order', async () => {
    const id = await order(); const b = await generateBill(ctx(), id, {})
    const p1 = await payBill(ctx(), b.id, { method: 'CASH', amount: '100.00', tenderedAmount: '500' })
    expect(p1.payments[0]).toMatchObject({ method: 'CASH', amount: '100.00', tenderedAmount: '500.00', changeAmount: '400.00', status: 'SUCCESS' }); expect(p1).toMatchObject({ status: 'GENERATED', amountPaid: '100.00', remaining: '163.00' })
    expect((await getOrder(ctx(), id)).order.status).toBe('BILLED')
    const p2 = await payBill(ctx(), b.id, { method: 'CARD', amount: '163.00', reference: 'xx12' })
    expect(p2).toMatchObject({ status: 'PAID', remaining: '0.00', amountPaid: '263.00' }); expect((await getOrder(ctx(), id)).order.status).toBe('PAID')
    await fails(payBill(ctx(), b.id, { method: 'CASH', amount: '1' }), 'BILL_ALREADY_PAID')
  })
  it('refuses overpaying, bad amounts, too little cash, UPI without an account and unknown methods', async () => {
    const b = await generateBill(ctx(), await order(), {})
    await fails(payBill(ctx(), b.id, { method: 'CASH', amount: '300' }), 'AMOUNT_EXCEEDS_REMAINING'); await fails(payBill(ctx(), b.id, { method: 'CASH', amount: '0' }), 'AMOUNT_INVALID')
    await fails(payBill(ctx(), b.id, { method: 'CASH', amount: '1.234' }), 'AMOUNT_INVALID'); await fails(payBill(ctx(), b.id, { method: 'CASH', amount: '100', tenderedAmount: '50' }), 'TENDERED_TOO_LOW')
    await fails(payBill(ctx(), b.id, { method: 'CARD', amount: '100', tenderedAmount: '100' }), 'TENDERED_CASH_ONLY'); await fails(payBill(ctx(), b.id, { method: 'UPI', amount: '100' }), 'NO_PAYMENT_ACCOUNT')
    await fails(payBill(ctx(), b.id, { method: 'GOLD', amount: '100' }), 'METHOD_INVALID'); await fails(payBill(ctx(), 'ghost', { method: 'CASH', amount: '1' }), 'NOT_FOUND')
  })
  it('two payments at the same moment can never overpay', async () => {
    const b = await generateBill(ctx(), await order(), {})
    const r = await Promise.allSettled([payBill(ctx(), b.id, { method: 'CASH', amount: '263.00' }), payBill(ctx(), b.id, { method: 'CASH', amount: '263.00' })])
    expect(r.filter((x) => x.status === 'fulfilled')).toHaveLength(1); expect((await getBill(b.id)).amountPaid).toBe('263.00')
  })
  it('lists the bills of an order and reads one back', async () => {
    const id = await order(); const b = await generateBill(ctx(), id, {})
    expect((await billsForOrder(id)).map((x) => x.id)).toEqual([b.id]); expect((await getBill(b.id)).billNumber).toBe(b.billNumber); await fails(getBill('ghost'), 'NOT_FOUND')
  })
})

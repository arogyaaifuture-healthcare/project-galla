import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it } from 'vitest'
import { ApiError } from '../api'
import type { PosCatalog } from '../../pages/pos/types'
import { generateBill, payBill, type BillContext } from './billEngine'
import { offlineDb } from './db'
import { addItem, openOrder, sendToKitchen } from './orderEngine'
import { queueIsEmpty, queueAge, backoffMs, exportUnsynced, isCurrent, orderDoc, pruneSynced, PARK_AFTER, serverNumberOf, syncNow, syncSummary, type Sender } from './sync'
import type { Terminal } from './terminal'

const terminal: Terminal = { key: 'this', tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'Counter 1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1 }
const gst5 = [{ name: 'CGST', ratePercent: 2.5 }, { name: 'SGST', ratePercent: 2.5 }]
const catalog: PosCatalog = { etag: 'e', categories: [{ id: 'c1', name: 'Mains' }], groups: [{ id: 'g', name: 'Extras', minSelect: 0, maxSelect: 2, active: true, modifiers: [{ id: 'm1', name: 'Cheese', price: '10.00', active: true }] }],
  items: [{ id: 'a', categoryId: 'c1', name: 'Item A', shortCode: null, basePrice: '100.00', foodType: 'VEG', available: true, variants: [], groupIds: ['g'], stationId: 's1', taxProfileId: 'tp' }] }
const ctx = (): BillContext => ({ terminal, catalog, timezone: 'Asia/Kolkata', dayStartHour: 4, stations: [{ id: 's1', name: 'Kitchen' }], role: 'MANAGER', userId: 'u1', now: () => new Date('2026-12-09T06:00:00Z'),
  pack: { timezone: 'Asia/Kolkata', dayStartHour: 4, fiscalYearStartMonth: 4, pricesIncludeTax: false, roundOffMode: 'NONE', serviceChargePercent: 0, serviceChargeTax: [], cashierDiscountLimitPercent: 5, itemTaxes: [{ menuItemId: 'a', parts: gst5 }] } })
beforeEach(async () => { for (const t of [offlineDb.orders, offlineDb.bills, offlineDb.counters, offlineDb.sync, offlineDb.terminal]) await t.clear(); await offlineDb.terminal.put(terminal) })

async function paidOrder() {
  const c = ctx(); const id = (await openOrder(c, { orderType: 'TAKEAWAY' })).order.id
  await addItem(c, id, { menuItemId: 'a', quantity: '2', modifierIds: ['m1'] }); await sendToKitchen(c, id)
  const bill = await generateBill(c, id, {}); await payBill(c, bill.id, { method: 'CASH', amount: bill.grandTotal, tenderedAmount: '500' })
  return { id, billId: bill.id }
}
const applied = (serverOrderNo = 45): Sender => async (_t, cmds) => ({ results: cmds.map((c) => ({ commandId: c.commandId, result: 'APPLIED' as const, serverOrderNo })) })

describe('the document that is sent', () => {
  it('carries the order, kitchen ticket, bill and payment with the numbers printed on this counter', async () => {
    const { id } = await paidOrder(); const o = (await offlineDb.orders.get(id))!; const d = orderDoc(o, await offlineDb.bills.toArray(), terminal) as Record<string, any> // eslint-disable-line @typescript-eslint/no-explicit-any
    expect(d).toMatchObject({ id, deviceOrderNo: 1, orderType: 'TAKEAWAY', businessDate: '2026-12-09' })
    expect(d.items).toHaveLength(1); expect(d.items[0]).toMatchObject({ menuItemId: 'a', quantity: '2', unitPrice: '110.00', stationId: 's1', taxProfileId: 'tp', modifiers: [{ id: 'm1', name: 'Cheese', price: '10.00' }] })
    expect(d.kots).toEqual([{ id: o.kots[0].id, deviceKotNo: 1, stationId: 's1', sentAt: '2026-12-09T06:00:00.000Z' }])
    const b = d.bills[0]; expect(b).toMatchObject({ series: 'C', fiscalYear: '2026-27', seq: 1, billNumber: 'C-2026-27-000001', subtotal: '220.00', taxTotal: '11.00', grandTotal: '231.00', userId: 'u1' })
    expect(b.lines[0]).toMatchObject({ gross: '220.00', tax: '11.00', total: '231.00', taxable: '220.00' }); expect(b.payments[0]).toMatchObject({ method: 'CASH', amount: '231.00', tendered: '500.00', change: '269.00' })
  })
  it('keeps the discount kind and value, which the server needs to check the bill', async () => {
    const c = ctx(); const id = (await openOrder(c, { orderType: 'TAKEAWAY' })).order.id; await addItem(c, id, { menuItemId: 'a', quantity: '1' })
    await generateBill(c, id, { discountType: 'PERCENT', discountValue: '10', discountReason: 'Regular guest' })
    const d = orderDoc((await offlineDb.orders.get(id))!, await offlineDb.bills.toArray(), terminal) as Record<string, any> // eslint-disable-line @typescript-eslint/no-explicit-any
    expect(d.bills[0]).toMatchObject({ discountType: 'PERCENT', discountValue: '10', discountTotal: '10.00', discountReason: 'Regular guest' })
  })
})

describe('how old the queue is', () => {
  it('turns amber after an hour and red after twelve', () => {
    const now = Date.parse('2026-12-09T12:00:00Z')
    expect(queueAge(null, now)).toBe('fresh'); expect(queueAge(now - 59 * 60_000, now)).toBe('fresh'); expect(queueAge(now - 60 * 60_000, now)).toBe('amber')
    expect(queueAge(now - 11 * 3_600_000, now)).toBe('amber'); expect(queueAge(now - 12 * 3_600_000, now)).toBe('red')
  })
  it('the summary says when the oldest waiting order was made', async () => {
    await paidOrder(); const s = await syncSummary('t1')
    expect(s.pending).toBe(1); expect(s.oldestAt).toBe(Date.parse('2026-12-09T06:00:00Z'))
    await syncNow(terminal, { send: applied() }); expect((await syncSummary('t1')).oldestAt).toBeNull()
  })
})

describe('queue empty check (used before an app update takes over)', () => {
  it('is true with nothing waiting and false while an order is unsent', async () => {
    expect(await queueIsEmpty()).toBe(true); await paidOrder(); expect(await queueIsEmpty()).toBe(false)
    await syncNow(terminal, { send: applied() }); expect(await queueIsEmpty()).toBe(true)
  })
})

describe('sending', () => {
  it('sends once, remembers the server number, and does not send an unchanged order again', async () => {
    const { id } = await paidOrder(); let calls = 0; const send: Sender = async (t, c) => { calls++; return applied()(t, c) }
    expect(await syncNow(terminal, { send })).toBe('sent'); expect(await syncNow(terminal, { send })).toBe('nothing'); expect(calls).toBe(1)
    expect(await serverNumberOf(id)).toBe(45); expect(await isCurrent(id)).toBe(true); expect(await syncSummary('t1')).toMatchObject({ pending: 0, parked: 0, synced: 1 })
  })
  it('sends an order again, as a new command, after it changed', async () => {
    const c = ctx(); const id = (await openOrder(c, { orderType: 'TAKEAWAY' })).order.id; await addItem(c, id, { menuItemId: 'a', quantity: '1' })
    const seen: { commandId: string; deviceSeq: number }[] = []; const send: Sender = async (t, cmds) => { seen.push(...cmds); return applied()(t, cmds) }
    await syncNow(terminal, { send }); await addItem(c, id, { menuItemId: 'a', quantity: '1' }); expect(await isCurrent(id)).toBe(false); await syncNow(terminal, { send })
    expect(seen).toHaveLength(2); expect(seen[1].commandId).not.toBe(seen[0].commandId); expect(seen[1].deviceSeq).toBe(seen[0].deviceSeq + 1)
  })
  it('keeps the same command when the answer was lost, so the server can recognise it', async () => {
    await paidOrder(); const ids: string[] = []
    const lost: Sender = async (_t, c) => { ids.push(c[0].commandId); throw new ApiError(0, 'NETWORK', 'down') }
    expect(await syncNow(terminal, { send: lost, now: 1_000 })).toBe('offline'); expect(await syncSummary('t1')).toMatchObject({ pending: 1, parked: 0 })
    expect(await syncNow(terminal, { send: lost, now: 2_000 })).toBe('nothing')          // still waiting its pause
    await syncNow(terminal, { send: applied(), now: 60_000 }); await syncNow(terminal, { send: async (_t, c) => { ids.push(c[0].commandId); return applied()(_t, c) }, force: true, now: 61_000 })
    expect(new Set(ids).size).toBe(1)
  })
  it('treats DUPLICATE as done', async () => {
    const { id } = await paidOrder(); await syncNow(terminal, { send: async (_t, c) => ({ results: c.map((x) => ({ commandId: x.commandId, result: 'DUPLICATE' as const, serverOrderNo: 7 })) }) })
    expect(await serverNumberOf(id)).toBe(7); expect((await syncSummary('t1')).synced).toBe(1)
  })
  it('still counts an order with a flagged difference as sent (the owner sees it on the Terminals page)', async () => {
    await paidOrder(); await syncNow(terminal, { send: async (_t, c) => ({ results: c.map((x) => ({ commandId: x.commandId, result: 'CONFLICT_FLAGGED' as const, serverOrderNo: 3, conflicts: ['CALC_MISMATCH'] })) }) })
    expect((await syncSummary('t1')).synced).toBe(1)
  })
  it('sends 50 at a time, oldest first', async () => {
    for (let i = 0; i < 52; i++) await openOrder(ctx(), { orderType: 'TAKEAWAY' })
    const sizes: number[] = []; await syncNow(terminal, { send: async (t, c) => { sizes.push(c.length); return applied()(t, c) } })
    expect(sizes).toEqual([50, 2])
  })
  it('parks an order after repeated refusals, never deletes it, and can retry it', async () => {
    const { id } = await paidOrder(); const refuse: Sender = async (_t, c) => ({ results: c.map((x) => ({ commandId: x.commandId, result: 'REJECTED' as const, error: 'MENU_ITEM_UNKNOWN' })) })
    for (let i = 0; i < PARK_AFTER; i++) await syncNow(terminal, { send: refuse, force: false, now: 1_000_000 * (i + 1) })
    expect(await syncSummary('t1')).toMatchObject({ pending: 0, parked: 1, lastError: 'MENU_ITEM_UNKNOWN' }); expect(await offlineDb.orders.get(id)).toBeTruthy()
    expect(await syncNow(terminal, { send: refuse, now: 99_000_000 })).toBe('nothing')
    await syncNow(terminal, { send: applied(), force: true, now: 100_000_000 }); expect((await syncSummary('t1')).synced).toBe(1)
  })
  it('removes the pairing when the owner has switched this terminal off', async () => {
    await paidOrder(); expect(await syncNow(terminal, { send: async () => { throw new ApiError(403, 'DEVICE_REVOKED', 'off') } })).toBe('switched-off'); expect(await offlineDb.terminal.count()).toBe(0)
  })
  it('waits longer after each failure, up to five minutes', () => { expect([1, 2, 3, 4, 5, 9].map(backoffMs)).toEqual([5_000, 10_000, 20_000, 40_000, 80_000, 300_000]) })
})

describe('keeping the terminal tidy and safe', () => {
  it('removes old fully-sent orders but never unsent ones', async () => {
    const a = await paidOrder(); const b = await paidOrder(); await syncNow(terminal, { send: async (_t, c) => ({ results: c.map((x) => ({ commandId: x.commandId, result: x.aggregateId === a.id ? 'APPLIED' as const : 'REJECTED' as const, serverOrderNo: 1, error: 'X' })) }), now: 1000 })
    expect(await pruneSynced('t1', 1000 + 4 * 86_400_000)).toBe(1); expect(await offlineDb.orders.get(a.id)).toBeUndefined(); expect(await offlineDb.orders.get(b.id)).toBeTruthy()
  })
  it('exports exactly what the server does not have yet', async () => {
    const a = await paidOrder(); await syncNow(terminal, { send: applied() }); const b = await paidOrder()
    const e = await exportUnsynced(terminal); const j = JSON.parse(e.json)
    expect(e.count).toBe(1); expect(j.orders[0].id).toBe(b.id); expect(j.orders.map((o: { id: string }) => o.id)).not.toContain(a.id); expect(e.filename).toMatch(/^galla-unsynced-C-\d{4}-\d{2}-\d{2}\.json$/)
  })
})

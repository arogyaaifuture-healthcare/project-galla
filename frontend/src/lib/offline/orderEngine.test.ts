import 'fake-indexeddb/auto'
import { beforeEach, describe, expect, it } from 'vitest'
import type { PosCatalog } from '../../pages/pos/types'
import { offlineDb } from './db'
import { addItem, cleanQuantity, getOrder, listLocalOrders, openOrder, removeDraft, sendToKitchen, updateItem, type EngineContext } from './orderEngine'
import type { Terminal } from './terminal'

const terminal: Terminal = { key: 'this', tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'Counter 1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1 }
const catalog: PosCatalog = {
  etag: 'e', categories: [{ id: 'c1', name: 'Mains' }],
  items: [
    { id: 'tea', categoryId: 'c1', name: 'Tea', shortCode: null, basePrice: '20.00', foodType: 'VEG', available: true, variants: [], groupIds: [], stationId: 'bar', taxProfileId: 'tx' },
    { id: 'pizza', categoryId: 'c1', name: 'Pizza', shortCode: null, basePrice: '200.00', foodType: 'VEG', available: true, variants: [{ id: 'vs', name: 'Small', price: '150.00', active: true }, { id: 'vl', name: 'Large', price: '300.00', active: true }], groupIds: [], stationId: 'kitchen' },
    { id: 'burger', categoryId: 'c1', name: 'Burger', shortCode: null, basePrice: '100.00', foodType: 'NON_VEG', available: true, variants: [], groupIds: ['g1'], stationId: 'kitchen' },
    { id: 'off', categoryId: 'c1', name: 'Soup', shortCode: null, basePrice: '80.00', foodType: 'VEG', available: false, variants: [], groupIds: [] },
  ],
  groups: [{ id: 'g1', name: 'Extras', minSelect: 1, maxSelect: 2, active: true, modifiers: [{ id: 'm1', name: 'Cheese', price: '15.00', active: true }, { id: 'm2', name: 'Egg', price: '10.50', active: true }, { id: 'm3', name: 'Bacon', price: '30.00', active: true }] }],
}
let n = 0
const ctx = (): EngineContext => ({ terminal, catalog, timezone: 'Asia/Kolkata', dayStartHour: 4, stations: [{ id: 'bar', name: 'Bar' }, { id: 'kitchen', name: 'Kitchen' }], now: () => new Date('2026-12-09T06:00:00Z'), newId: () => 'id' + ++n })
const fails = async (p: Promise<unknown>, code: string) => { await expect(p).rejects.toMatchObject({ code }) }
beforeEach(async () => { await offlineDb.orders.clear(); await offlineDb.counters.clear(); n = 0 })
const newOrder = async () => (await openOrder(ctx(), { orderType: 'TAKEAWAY' })).order.id

describe('opening an order', () => {
  it('gets this counter’s own number and the trading date', async () => {
    const a = await openOrder(ctx(), { orderType: 'TAKEAWAY' }); const b = await openOrder(ctx(), { orderType: 'DELIVERY' })
    expect(a.order.deviceOrderNo).toBe('C-1'); expect(b.order.deviceOrderNo).toBe('C-2'); expect(a.order.orderNo).toBe(0); expect(a.order.status).toBe('OPEN')
    expect((await offlineDb.orders.get(a.order.id))!.businessDate).toBe('2026-12-09')
  })
  it('dine-in needs a table, and a table holds one running order', async () => {
    await fails(openOrder(ctx(), { orderType: 'DINE_IN' }), 'TABLE_REQUIRED')
    await openOrder(ctx(), { orderType: 'DINE_IN', tableId: 'T1', tableName: 'T1' })
    await fails(openOrder(ctx(), { orderType: 'DINE_IN', tableId: 'T1' }), 'TABLE_OCCUPIED')
    await openOrder(ctx(), { orderType: 'DINE_IN', tableId: 'T2' })
  })
  it('refuses an unknown order type', async () => { await fails(openOrder(ctx(), { orderType: 'FLY' }), 'ORDER_TYPE_INVALID') })
})

describe('adding lines', () => {
  it('adds a plain item at the saved price', async () => {
    const id = await newOrder(); const d = await addItem(ctx(), id, { menuItemId: 'tea', quantity: '2' })
    expect(d.items[0]).toMatchObject({ name: 'Tea', unitPrice: '20.00', lineTotal: '40.00', quantity: '2' }); expect(d.order.subtotal).toBe('40.00'); expect(d.order.itemCount).toBe(1)
  })
  it('needs a variant when the item has them, and prices and names the line by it', async () => {
    const id = await newOrder()
    await fails(addItem(ctx(), id, { menuItemId: 'pizza', quantity: '1' }), 'VARIANT_REQUIRED')
    await fails(addItem(ctx(), id, { menuItemId: 'pizza', variantId: 'zz', quantity: '1' }), 'NOT_FOUND')
    const d = await addItem(ctx(), id, { menuItemId: 'pizza', variantId: 'vl', quantity: '1' }); expect(d.items[0]).toMatchObject({ name: 'Pizza (Large)', unitPrice: '300.00' })
  })
  it('adds modifier prices and enforces the group limits', async () => {
    const id = await newOrder()
    await fails(addItem(ctx(), id, { menuItemId: 'burger', quantity: '1' }), 'MODIFIER_MIN')
    await fails(addItem(ctx(), id, { menuItemId: 'burger', modifierIds: ['m1', 'm2', 'm3'], quantity: '1' }), 'MODIFIER_MAX')
    await fails(addItem(ctx(), id, { menuItemId: 'burger', modifierIds: ['m1', 'm1'], quantity: '1' }), 'MODIFIER_DUPLICATE')
    await fails(addItem(ctx(), id, { menuItemId: 'burger', modifierIds: ['nope'], quantity: '1' }), 'MODIFIER_INVALID')
    const d = await addItem(ctx(), id, { menuItemId: 'burger', modifierIds: ['m1', 'm2'], quantity: '3' })
    expect(d.items[0].unitPrice).toBe('125.50'); expect(d.items[0].lineTotal).toBe('376.50'); expect(d.items[0].modifiers.map((m) => m.name)).toEqual(['Cheese', 'Egg'])
  })
  it('refuses an unavailable or unknown item and a bad quantity', async () => {
    const id = await newOrder()
    await fails(addItem(ctx(), id, { menuItemId: 'off', quantity: '1' }), 'ITEM_UNAVAILABLE'); await fails(addItem(ctx(), id, { menuItemId: 'ghost', quantity: '1' }), 'NOT_FOUND')
    for (const q of ['0', '-1', 'abc', '']) await fails(addItem(ctx(), id, { menuItemId: 'tea', quantity: q }), 'QUANTITY_INVALID')
  })
  it('cleans quantities like the server', () => { expect(cleanQuantity('2.50')).toBe('2.5'); expect(cleanQuantity('02')).toBe('2'); expect(cleanQuantity('0.5')).toBe('0.5') })
  it('a billed order runs again when a new line is added, and a paid one is closed', async () => {
    const id = await newOrder(); await offlineDb.orders.update(id, { status: 'BILLED' })
    expect((await addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' })).order.status).toBe('OPEN')
    await offlineDb.orders.update(id, { status: 'PAID' }); await fails(addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' }), 'ORDER_CLOSED')
  })
  it('many quick taps at once all land', async () => {
    const id = await newOrder(); await Promise.all(Array.from({ length: 12 }, () => addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' })))
    expect((await getOrder(ctx(), id)).items).toHaveLength(12)
  })
})

describe('changing lines', () => {
  it('changes quantity and notes of a line not yet sent, and removes it', async () => {
    const id = await newOrder(); const line = (await addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' })).items[0].id
    const d = await updateItem(ctx(), id, line, { quantity: '4', notes: ' less sugar ' }); expect(d.items[0]).toMatchObject({ quantity: '4', notes: 'less sugar', lineTotal: '80.00' })
    await fails(updateItem(ctx(), id, line, { quantity: '0' }), 'QUANTITY_INVALID')
    expect((await removeDraft(ctx(), id, line)).items).toHaveLength(0); await fails(removeDraft(ctx(), id, line), 'NOT_FOUND')
  })
  it('a line sent to the kitchen or put on a bill cannot be changed', async () => {
    const id = await newOrder(); const a = (await addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' })).items[0].id
    await sendToKitchen(ctx(), id)
    await fails(updateItem(ctx(), id, a, { quantity: '2' }), 'ITEM_LOCKED'); await fails(removeDraft(ctx(), id, a), 'ITEM_LOCKED')
    const b = (await addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' })).items[1].id
    const o = (await offlineDb.orders.get(id))!; o.items[1].billId = 'bill1'; await offlineDb.orders.put(o)
    await fails(removeDraft(ctx(), id, b), 'ITEM_BILLED')
  })
})

describe('kitchen tickets', () => {
  it('makes one ticket per station, numbered on this counter, and later sends only the new lines', async () => {
    const id = await newOrder()
    await addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' }); await addItem(ctx(), id, { menuItemId: 'pizza', variantId: 'vs', quantity: '1' })
    const d = await sendToKitchen(ctx(), id)
    expect(d.kots.map((k) => [k.deviceKotNo, k.stationName])).toEqual([['C-1', 'Bar'], ['C-2', 'Kitchen']]); expect(d.items.every((i) => i.kotId && i.deviceKotNo)).toBe(true)
    await fails(sendToKitchen(ctx(), id), 'NO_DRAFT_ITEMS')
    await addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' })
    const e = await sendToKitchen(ctx(), id); expect(e.kots).toHaveLength(3); expect(e.kots[2].deviceKotNo).toBe('C-3'); expect(e.kots[2].itemIds).toHaveLength(1)
  })
  it('only a running order can be sent', async () => {
    const id = await newOrder(); await addItem(ctx(), id, { menuItemId: 'tea', quantity: '1' }); await offlineDb.orders.update(id, { status: 'BILLED' })
    await fails(sendToKitchen(ctx(), id), 'ORDER_NOT_OPEN')
  })
})

describe('listing', () => {
  it('lists this restaurant’s local orders by status', async () => {
    const a = await newOrder(); await newOrder(); await offlineDb.orders.update(a, { status: 'PAID' })
    expect(await listLocalOrders('t1')).toHaveLength(2); expect(await listLocalOrders('t1', 'OPEN')).toHaveLength(1); expect(await listLocalOrders('t2')).toHaveLength(0)
  })
  it('an unknown order is not found', async () => { await fails(getOrder(ctx(), 'nope'), 'NOT_FOUND') })
})

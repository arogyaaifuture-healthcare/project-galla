import DecimalLib from 'decimal.js'
import { ApiError } from '../api'
import type { OrderDetail, OrderItem, PosCatalog } from '../../pages/pos/types'
import { nextKotNo, nextOrderNo } from './counters'
import { offlineDb, type LocalItem, type LocalOrder } from './db'
import { businessDate } from './deviceRules'
import type { Terminal } from './terminal'

/**
 * Orders on a counter with no internet (plan 24.2): open an order, add and change lines, send to the kitchen.
 * The rules copy the server's, and so do the error messages, so the order screen behaves the same either way.
 * Prices are the list price from the saved menu: a running price rule is not applied offline, because the saved menu
 * does not carry the rule's days and hours (the server flags the difference as PRICE_CHANGED when the order syncs).
 */
export type EngineContext = { terminal: Terminal; catalog: PosCatalog; timezone: string; dayStartHour: number; stations?: { id: string; name: string }[]; now?: () => Date; newId?: () => string }

const Decimal = DecimalLib.clone({ precision: 28, rounding: DecimalLib.ROUND_HALF_UP })
const money = (d: InstanceType<typeof Decimal>) => d.toDecimalPlaces(2, Decimal.ROUND_HALF_UP).toFixed(2)
const bad = (code: string, message: string) => new ApiError(422, code, message)
const conflict = (code: string, message: string) => new ApiError(409, code, message)
const notFound = (what: string) => new ApiError(404, 'NOT_FOUND', what + ' not found')
const idOf = (c: EngineContext) => (c.newId ?? (() => crypto.randomUUID()))()
const nowOf = (c: EngineContext) => (c.now ?? (() => new Date()))()

/** Positive quantity with trailing zeros removed, as the server stores it. */
export function cleanQuantity(q: string): string {
  let v: InstanceType<typeof Decimal>
  try { v = new Decimal(q) } catch { throw bad('QUANTITY_INVALID', 'Quantity must be greater than zero') }
  if (!v.isFinite() || v.lte(0)) throw bad('QUANTITY_INVALID', 'Quantity must be greater than zero')
  return v.toFixed()
}

const editable = (o: LocalOrder) => { if (o.status !== 'OPEN' && o.status !== 'BILLED') throw conflict('ORDER_CLOSED', `This order is ${o.status.toLowerCase()} and can no longer be changed`) }

async function load(id: string): Promise<LocalOrder> { const o = await offlineDb.orders.get(id); if (!o) throw notFound('Order'); return o }
/** Changes one order inside a database transaction, so two quick taps never overwrite each other. */
async function change<T>(id: string, fn: (o: LocalOrder) => T | Promise<T>): Promise<{ order: LocalOrder; result: T }> {
  return offlineDb.transaction('rw', offlineDb.orders, offlineDb.counters, async () => {
    const o = await load(id); const result = await fn(o); await offlineDb.orders.put(o); return { order: o, result }
  })
}

export async function openOrder(c: EngineContext, input: { orderType: string; tableId?: string | null; tableName?: string | null }): Promise<OrderDetail> {
  if (!['DINE_IN', 'TAKEAWAY', 'DELIVERY'].includes(input.orderType)) throw bad('ORDER_TYPE_INVALID', 'Choose dine-in, takeaway or delivery')
  if (input.orderType === 'DINE_IN' && !input.tableId) throw bad('TABLE_REQUIRED', 'Choose a table for a dine-in order')
  const at = nowOf(c); const day = businessDate(at.toISOString(), c.timezone, c.dayStartHour)
  const t = c.terminal
  const o = await offlineDb.transaction('rw', offlineDb.orders, offlineDb.counters, async () => {
    if (input.tableId) {
      const busy = await offlineDb.orders.where('tenantId').equals(t.tenantId).filter((x) => x.tableId === input.tableId && (x.status === 'OPEN' || x.status === 'BILLED')).first()
      if (busy) throw conflict('TABLE_OCCUPIED', 'This table already has a running order')
    }
    const order: LocalOrder = { id: idOf(c), tenantId: t.tenantId, outletId: t.outletId, deviceId: t.deviceId, orderNo: await nextOrderNo(t, day, at.getTime()), orderType: input.orderType,
      tableId: input.tableId ?? null, tableName: input.tableName ?? null, status: 'OPEN', notes: null, items: [], kots: [], createdAt: at.toISOString(), businessDate: day }
    await offlineDb.orders.put(order); return order
  })
  return toDetail(o)
}

export type ItemInput = { menuItemId: string; variantId?: string | null; modifierIds?: string[]; quantity: string; notes?: string | null }

export async function addItem(c: EngineContext, orderId: string, input: ItemInput): Promise<OrderDetail> {
  const { order } = await change(orderId, (o) => {
    editable(o)
    const item = c.catalog.items.find((i) => i.id === input.menuItemId); if (!item) throw notFound('Menu item')
    if (!item.available) throw conflict('ITEM_UNAVAILABLE', `${item.name} is not available right now`)
    const variant = input.variantId ? item.variants.find((v) => v.id === input.variantId && v.active !== false) : undefined
    if (input.variantId && !variant) throw notFound('Variant')
    if (!input.variantId && item.variants.some((v) => v.active !== false)) throw bad('VARIANT_REQUIRED', `Choose a size/variant for ${item.name}`)
    const picks = input.modifierIds ?? []
    if (new Set(picks).size !== picks.length) throw bad('MODIFIER_DUPLICATE', 'A modifier was selected twice')
    const groups = c.catalog.groups.filter((g) => item.groupIds.includes(g.id))
    const chosen = picks.map((id) => { for (const g of groups) { const m = g.modifiers.find((x) => x.id === id && x.active !== false); if (m) return { m, g } } throw bad('MODIFIER_INVALID', 'A selected modifier does not belong to this item') })
    for (const g of groups) {
      const n = chosen.filter((x) => x.g.id === g.id).length
      if (n < g.minSelect) throw bad('MODIFIER_MIN', `Select at least ${g.minSelect} option(s) in each required group`)
      if (n > g.maxSelect) throw bad('MODIFIER_MAX', `Select at most ${g.maxSelect} option(s) in a group`)
    }
    const extra = chosen.reduce((s, x) => s.plus(x.m.price), new Decimal(0))
    const unit = money(new Decimal(variant ? variant.price : item.basePrice).plus(extra))
    const line: LocalItem = { id: idOf(c), menuItemId: item.id, variantId: variant?.id ?? null, name: variant ? `${item.name} (${variant.name})` : item.name, quantity: cleanQuantity(input.quantity), unitPrice: unit, listUnitPrice: unit,
      notes: input.notes && input.notes.trim() ? input.notes.trim() : null, status: 'ACTIVE', kotId: null, stationId: item.stationId ?? null, taxProfileId: item.taxProfileId ?? null,
      modifiers: chosen.map((x) => ({ id: x.m.id, name: x.m.name, price: x.m.price })), createdAt: nowOf(c).toISOString(), billId: null }
    o.items.push(line)
    if (o.status === 'BILLED') o.status = 'OPEN'   // a new unbilled line: the order is running again (plan 5.1)
  })
  return toDetail(order, c)
}

function draftLine(o: LocalOrder, id: string): LocalItem {
  const l = o.items.find((i) => i.id === id); if (!l) throw notFound('Order item')
  if (l.kotId) throw conflict('ITEM_LOCKED', 'This line was already sent to the kitchen. Add a new line or cancel it with approval.')
  if (l.status !== 'ACTIVE') throw conflict('ITEM_LOCKED', 'This line was already sent to the kitchen. Add a new line or cancel it with approval.')
  if (l.billId) throw conflict('ITEM_BILLED', 'This line is on a bill. Void the bill first.')
  return l
}
export async function updateItem(c: EngineContext, orderId: string, itemId: string, patch: { quantity?: string; notes?: string | null }): Promise<OrderDetail> {
  const { order } = await change(orderId, (o) => {
    editable(o); const l = draftLine(o, itemId)
    if (patch.quantity !== undefined) l.quantity = cleanQuantity(patch.quantity)
    if (patch.notes !== undefined) l.notes = patch.notes && patch.notes.trim() ? patch.notes.trim() : null
  })
  return toDetail(order, c)
}
export async function removeDraft(c: EngineContext, orderId: string, itemId: string): Promise<OrderDetail> {
  const { order } = await change(orderId, (o) => { editable(o); draftLine(o, itemId); o.items = o.items.filter((i) => i.id !== itemId) })
  return toDetail(order, c)
}

/** One kitchen ticket per station for every line not yet sent, numbered on this terminal (`C-7`). */
export async function sendToKitchen(c: EngineContext, orderId: string): Promise<OrderDetail> {
  const { order } = await change(orderId, async (o) => {
    if (o.status !== 'OPEN') throw conflict('ORDER_NOT_OPEN', 'Only a running order can be sent to the kitchen')
    const drafts = o.items.filter((i) => i.status === 'ACTIVE' && !i.kotId)
    if (drafts.length === 0) throw conflict('NO_DRAFT_ITEMS', 'There is nothing new to send to the kitchen')
    const byStation = new Map<string | null, LocalItem[]>()
    for (const d of drafts) byStation.set(d.stationId, [...(byStation.get(d.stationId) ?? []), d])
    const at = nowOf(c)
    for (const [station, lines] of byStation) {
      const kot = { id: idOf(c), kotNo: await nextKotNo(c.terminal, o.businessDate, at.getTime()), stationId: station, stationName: c.stations?.find((s) => s.id === station)?.name ?? null, itemIds: lines.map((l) => l.id), sentAt: at.toISOString() }
      o.kots.push(kot); for (const l of lines) l.kotId = kot.id
    }
  })
  return toDetail(order, c)
}

export async function getOrder(c: EngineContext, orderId: string): Promise<OrderDetail> { return toDetail(await load(orderId), c) }

/** Orders of this restaurant that were made on this device and have not been paid or cancelled. */
export async function listLocalOrders(tenantId: string, status?: LocalOrder['status']): Promise<LocalOrder[]> {
  const all = await offlineDb.orders.where('tenantId').equals(tenantId).toArray()
  return all.filter((o) => !status || o.status === status).sort((a, b) => a.createdAt.localeCompare(b.createdAt))
}

/** The order in the shape the order screen already reads from the server. `orderNo` is 0 until the server gives its own; `deviceOrderNo` is the number printed meanwhile. */
export function toDetail(o: LocalOrder, c?: Pick<EngineContext, 'stations'>): OrderDetail {
  const live = o.items.filter((i) => i.status === 'ACTIVE')
  const items: OrderItem[] = o.items.map((i) => {
    const k = o.kots.find((x) => x.id === i.kotId)
    return { id: i.id, name: i.name, quantity: i.quantity, unitPrice: i.unitPrice, lineTotal: money(new Decimal(i.unitPrice).times(i.quantity)), notes: i.notes, status: i.status, kitchenStatus: k ? 'NEW' : null,
      kotId: i.kotId, kotNo: k ? 0 : null, deviceKotNo: k?.kotNo, modifiers: i.modifiers, listUnitPrice: i.listUnitPrice }
  })
  void c
  return {
    order: { id: o.id, orderNo: 0, deviceOrderNo: o.orderNo, orderType: o.orderType, tableId: o.tableId, tableName: o.tableName, status: o.status, createdAt: o.createdAt, itemCount: live.length,
      subtotal: money(live.reduce((s, i) => s.plus(new Decimal(i.unitPrice).times(i.quantity)), new Decimal(0))) },
    notes: o.notes, items, kots: o.kots.map((k) => ({ id: k.id, kotNo: 0, deviceKotNo: k.kotNo, stationName: k.stationName, status: 'NEW', itemIds: k.itemIds })),
  }
}

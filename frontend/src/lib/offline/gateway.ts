import { ApiError, LOCAL_NOT_HANDLED, type LocalHandler } from '../api'
import type { Bill, OrderSummary, PosCatalog, Table } from '../../pages/pos/types'
import { billsForOrder, cancelUpi, confirmUpi, createUpiQr, generateBill, getBill, isPendingUpi, payBill, previewBill, type BillContext, type BillingPackData } from './billEngine'
import { offlineDb, type LocalOrder } from './db'
import { lockMessage, lockState, noteOffline } from './guard'
import { billDocument, kotDocument, sendLocal } from './localPrint'
import { billHtml, kotHtml, type PrintOutlet } from './offlinePrint'
import { addItem, getOrder, listLocalOrders, openOrder, removeDraft, sendToKitchen, toDetail, updateItem } from './orderEngine'
import { savedCopy } from './snapshot'
import { isCurrent, serverNumberOf } from './sync'
import { thisTerminal } from './terminal'

/**
 * Makes the order and bill screens work with no changes when the internet is down on a paired terminal (plan 24.2).
 * The screens keep calling the same addresses; this answers them from the offline engines. Orders made on this terminal that the server does not
 * have yet are answered here even when the internet is back, because the server could not find them. Anything that cannot be done safely
 * offline (UPI, voiding a bill, cancelling after the kitchen has it, moving a table) says so in plain words instead of failing.
 */
export type Who = { tenantId: string; userId: string; role: string }
let who: Who | null = null
export const setOfflineUser = (w: Who | null) => { who = w }

const ORDER_ROLES = ['OWNER', 'MANAGER', 'CASHIER', 'CAPTAIN'], BILL_ROLES = ['OWNER', 'MANAGER', 'CASHIER']
const needsNet = (what: string) => new ApiError(409, 'NEEDS_INTERNET', `${what} needs the internet. It will work again as soon as this counter is back online.`)
type Route = { kind: string; order?: string; bill?: string; kot?: string; item?: string; payment?: string }

function route(method: string, path: string): Route | null {
  const seg = path.split('?')[0].split('/').filter(Boolean); const [a, id, b, c, d] = seg
  if (a === 'orders') {
    if (seg.length === 1) return method === 'POST' ? { kind: 'create' } : method === 'GET' ? { kind: 'list' } : null
    if (seg.length === 2) return method === 'GET' ? { kind: 'get', order: id } : null
    if (b === 'items' && seg.length === 3 && method === 'POST') return { kind: 'addItem', order: id }
    if (b === 'items' && seg.length === 4 && (method === 'PATCH' || method === 'DELETE')) return { kind: method === 'PATCH' ? 'updateItem' : 'removeItem', order: id, item: c }
    if (b === 'items' && seg.length === 5 && d === 'cancel' && method === 'POST') return { kind: 'cancelItem', order: id }
    if (b === 'kots' && seg.length === 3 && method === 'POST') return { kind: 'kots', order: id }
    if (b === 'bills' && seg.length === 3) return method === 'GET' ? { kind: 'bills', order: id } : method === 'POST' ? { kind: 'generate', order: id } : null
    if (b === 'bills' && c === 'preview' && seg.length === 4 && method === 'POST') return { kind: 'preview', order: id }
    if ((b === 'transfer' || b === 'cancel') && seg.length === 3 && method === 'POST') return { kind: b, order: id }
  }
  if (a === 'bills') {
    if (seg.length === 2 && method === 'GET') return { kind: 'bill', bill: id }
    if (seg.length === 3 && method === 'POST' && ['payments', 'void', 'upi-qr', 'print'].includes(b)) return { kind: b, bill: id }
  }
  if (a === 'payments' && seg.length === 3 && method === 'POST' && (b === 'confirm' || b === 'cancel')) return { kind: b === 'confirm' ? 'upiConfirm' : 'upiCancel', payment: id }
  if (a === 'payment-accounts' && seg.length === 1 && method === 'GET') return { kind: 'accounts' }
  if (a === 'kots' && seg.length === 3 && b === 'print' && method === 'POST') return { kind: 'printKot', kot: id }
  return null
}

/** The local order a request is about, if this terminal has it. */
async function localOrder(r: Route): Promise<LocalOrder | null> {
  if (r.order) return (await offlineDb.orders.get(r.order)) ?? null
  if (r.bill) { const b = await offlineDb.bills.get(r.bill); return b ? (await offlineDb.orders.get(b.orderId)) ?? null : null }
  if (r.payment) return null
  if (r.kot) return (await offlineDb.orders.filter((o) => o.kots.some((k) => k.id === r.kot)).first()) ?? null
  return null
}

async function context(): Promise<{ c: BillContext; outlet: PrintOutlet | null; pack: BillingPackData & { shiftsRequired?: boolean; offlineMaxHours?: number; offlineUntil?: string | null } } | null> {
  if (!who) return null
  const t = await thisTerminal(who.tenantId); if (!t) return null
  const cat = await savedCopy<PosCatalog>(`/catalog/pos?outletId=${t.outletId}`); const pack = await savedCopy<BillingPackData & { shiftsRequired?: boolean; offlineMaxHours?: number; offlineUntil?: string | null }>(`/sync/billing-pack?outletId=${t.outletId}`)
  if (!cat || !pack) throw new ApiError(503, 'OFFLINE_NOT_READY', 'This counter has not saved its menu and settings yet. Connect to the internet once, open the order screen, and try again.')
  const stations = (await savedCopy<{ id: string; name: string }[]>(`/stations?outletId=${t.outletId}`))?.data
  const o = (await savedCopy<Record<string, unknown> & PrintOutlet & { stateCode?: string; printHsn?: boolean }>(`/outlets/${t.outletId}`))?.data ?? null
  const header = o ? { documentTitle: o.documentTitle ?? null, legalName: o.legalName ?? null, gstin: o.gstin ?? null, fssai: o.fssai ?? null, stateCode: o.stateCode ?? null, printHsn: !!o.printHsn } : null
  return { c: { terminal: t, catalog: cat.data, timezone: pack.data.timezone, dayStartHour: pack.data.dayStartHour, stations, pack: pack.data, role: who.role, userId: who.userId, header }, outlet: o, pack: pack.data }
}

const summary = (o: LocalOrder): OrderSummary => toDetail(o).order

/** Once Galla has given an order its own number, show `#45 · C-12` instead of only the counter number. Works on orders, order lists and bills. */
async function fillServerNumbers<T>(x: T): Promise<T> {
  if (Array.isArray(x)) { for (const e of x) await fillServerNumbers(e); return x }
  if (!x || typeof x !== 'object') return x
  const o = x as Record<string, unknown>
  if (o.order && typeof o.order === 'object') await fillServerNumbers(o.order)
  if (typeof o.deviceOrderNo === 'string' && o.orderNo === 0) {
    const n = await serverNumberOf(String(o.orderId ?? o.id)); if (n) o.orderNo = n
  }
  return x
}

async function handleLocal(path: string, init: RequestInit, offline: boolean): Promise<unknown> {
  const method = (init.method ?? 'GET').toUpperCase(); const r = route(method, path); if (!r || !who) return LOCAL_NOT_HANDLED
  if ((r.kind === 'create' || r.kind === 'list') && !offline) return LOCAL_NOT_HANDLED
  const bare = r.kind === 'create' || r.kind === 'list' || r.kind === 'accounts' || r.kind === 'upiConfirm' || r.kind === 'upiCancel'
  if (r.kind === 'accounts' && !offline) return LOCAL_NOT_HANDLED
  if ((r.kind === 'upiConfirm' || r.kind === 'upiCancel') && !isPendingUpi(r.payment!)) return LOCAL_NOT_HANDLED
  const existing = bare ? null : await localOrder(r)
  if (!bare && (!existing || existing.tenantId !== who.tenantId)) return LOCAL_NOT_HANDLED
  const x = await context(); if (!x) return LOCAL_NOT_HANDLED
  const { c, pack } = x
  const body = init.body ? (JSON.parse(String(init.body)) as Record<string, unknown>) : {}
  if (r.kind === 'create' && body.outletId !== c.terminal.outletId) return LOCAL_NOT_HANDLED
  if (offline) {
    const max = pack.offlineMaxHours ?? 72; const s = lockState(max, Date.now(), pack.offlineUntil)
    if (s !== 'OK') { window.dispatchEvent(new CustomEvent('galla:offline-locked')); throw new ApiError(423, 'OFFLINE_LOCKED', lockMessage(s, max)) }
    noteOffline()
  }
  const wantsBill = ['bills', 'generate', 'preview', 'bill', 'payments', 'void', 'upi-qr', 'print', 'printKot', 'accounts', 'upiConfirm', 'upiCancel'].includes(r.kind)
  if (wantsBill ? !BILL_ROLES.includes(who.role) : !ORDER_ROLES.includes(who.role) && r.kind !== 'get' && r.kind !== 'list') throw new ApiError(403, 'FORBIDDEN', 'You do not have permission to do this.')
  switch (r.kind) {
    case 'create': {
      const tables = (await savedCopy<Table[]>(`/floor/tables?outletId=${c.terminal.outletId}`))?.data ?? []
      const tableId = (body.tableId as string | undefined) ?? null
      return openOrder(c, { orderType: String(body.orderType ?? ''), tableId, tableName: tables.find((t) => t.id === tableId)?.name ?? null })
    }
    case 'list': {
      const status = new URLSearchParams(path.split('?')[1] ?? '').get('status') as LocalOrder['status'] | null
      return (await listLocalOrders(who.tenantId, status ?? undefined)).map(summary)
    }
    case 'get': return getOrder(c, r.order!)
    case 'addItem': return addItem(c, r.order!, { menuItemId: String(body.menuItemId), variantId: (body.variantId as string | undefined) ?? null, modifierIds: (body.modifierIds as string[] | undefined) ?? [], quantity: String(body.quantity ?? '1'), notes: (body.notes as string | undefined) ?? null })
    case 'updateItem': return updateItem(c, r.order!, r.item!, { quantity: body.quantity as string | undefined, notes: body.notes as string | null | undefined })
    case 'removeItem': return removeDraft(c, r.order!, r.item!)
    case 'kots': return sendToKitchen(c, r.order!)
    case 'bills': return billsForOrder(r.order!)
    case 'preview': case 'generate': {
      if (typeof body.couponCode === 'string' && body.couponCode.trim()) throw needsNet('A coupon')   // its limits live on the server
      if (body.complimentary === true) throw needsNet('A complimentary bill')   // so do the manager approval and the reason list
      return r.kind === 'preview' ? previewBill(c, r.order!, body) : generateBill(c, r.order!, body)
    }
    case 'bill': return getBill(r.bill!)
    case 'payments': {
      if (pack.shiftsRequired) throw new ApiError(409, 'SHIFT_NEEDS_INTERNET', 'This restaurant takes payments inside a cash shift, which cannot be opened without the internet. This bill can be paid as soon as it has reached the server.')
      if (body.tipStaffId) throw needsNet('Choosing who gets the tip')
      return payBill(c, r.bill!, { tipAmount: (body.tipAmount as string | undefined) ?? null, method: String(body.method), amount: String(body.amount), tenderedAmount: (body.tenderedAmount as string | undefined) ?? null, reference: (body.reference as string | undefined) ?? null, paymentAccountId: (body.paymentAccountId as string | undefined) ?? null })
    }
    case 'accounts': return (pack.paymentAccounts ?? []).map((a) => ({ id: a.id, outletId: c.terminal.outletId, label: a.label, isDefault: a.isDefault, active: true }))
    case 'upi-qr': if (body.tipAmount && Number(body.tipAmount) > 0) throw needsNet('A tip on a UPI payment'); return createUpiQr(c, r.bill!, (body.paymentAccountId as string | undefined) ?? null)
    case 'upiConfirm': return confirmUpi(c, r.payment!, typeof body.reference === 'string' ? body.reference : null)
    case 'upiCancel': cancelUpi(r.payment!); return undefined
    case 'void': throw needsNet('Voiding a bill')
    case 'cancel': throw needsNet('Cancelling an order')
    case 'transfer': throw needsNet('Moving an order to another table')
    case 'cancelItem': throw needsNet('Cancelling a line the kitchen already has')
    case 'print': { const bill: Bill = await getBill(r.bill!); if (await sendLocal(billDocument(bill, x.outlet, body.duplicate === true))) return { mode: 'JOB', jobId: null, html: null }; return { mode: 'HTML', html: billHtml(bill, x.outlet, body.duplicate === true) } }
    case 'printKot': { const doc = kotDocument(existing!, r.kot!, body.duplicate === true); if (doc && await sendLocal(doc)) return { mode: 'JOB', jobId: null, html: null }; const html = kotHtml(existing!, r.kot!, body.duplicate === true); if (!html) throw new ApiError(404, 'NOT_FOUND', 'Kitchen ticket not found'); return { mode: 'HTML', html } }
    default: return LOCAL_NOT_HANDLED
  }
}

export const gateway: LocalHandler = {
  async claims(path, init) {
    const r = route((init.method ?? 'GET').toUpperCase(), path); if (!r || !who) return false
    if (r.kind === 'upiConfirm' || r.kind === 'upiCancel') return isPendingUpi(r.payment!)   // a QR made on this counter for a bill that only exists here
    const o = await localOrder(r); if (!o || o.tenantId !== who.tenantId) return false
    return !(await isCurrent(o.id))
  },

  async handle(path, init, offline) {
    const r = await handleLocal(path, init, offline)
    return r === LOCAL_NOT_HANDLED ? r : fillServerNumbers(r)
  },

  async overlay(path, data) {
    if (!who || !path.startsWith('/floor/tables') || !Array.isArray(data)) return data
    const t = await thisTerminal(who.tenantId); if (!t) return data
    const running = (await listLocalOrders(who.tenantId)).filter((o) => o.tableId && (o.status === 'OPEN' || o.status === 'BILLED'))
    return (data as Table[]).map((tb) => { const o = running.find((x) => x.tableId === tb.id); return o ? { ...tb, status: o.status === 'BILLED' ? 'BILL_PENDING' : 'OCCUPIED', orderId: o.id } : tb })
  },
}

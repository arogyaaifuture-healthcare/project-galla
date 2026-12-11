import 'fake-indexeddb/auto'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, setLocalHandler, setToken } from '../api'
import type { Bill, OrderDetail, PosCatalog } from '../../pages/pos/types'
import { offlineDb } from './db'
import { gateway, setOfflineUser } from './gateway'
import { noteOnline } from './guard'
import { saveCopy, setSnapshotOwner } from './snapshot'
import { syncNow } from './sync'
import type { Terminal } from './terminal'

const terminal: Terminal = { key: 'this', tenantId: 't1', deviceId: 'd1', outletId: 'o1', name: 'Counter 1', seriesCode: 'C', deviceKey: 'k', pairedAt: 1 }
const catalog: PosCatalog = { etag: 'e', categories: [{ id: 'c1', name: 'Mains' }], groups: [], items: [{ id: 'a', categoryId: 'c1', name: 'Item A', shortCode: null, basePrice: '100.00', foodType: 'VEG', available: true, variants: [], groupIds: [] }] }
const pack = (o: object = {}) => ({ timezone: 'Asia/Kolkata', dayStartHour: 4, fiscalYearStartMonth: 4, pricesIncludeTax: false, roundOffMode: 'NONE', serviceChargePercent: 0, serviceChargeTax: [], cashierDiscountLimitPercent: 5, shiftsRequired: false, offlineMaxHours: 72, itemTaxes: [{ menuItemId: 'a', parts: [{ name: 'CGST', ratePercent: 2.5 }, { name: 'SGST', ratePercent: 2.5 }] }], ...o })
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { 'Content-Type': 'application/json' } })
const down = vi.fn(() => Promise.reject(new TypeError('Failed to fetch')))
const post = (path: string, body: unknown) => api<never>(path, { method: 'POST', body: JSON.stringify(body) }) as Promise<never>
async function save(p = pack()) {
  await setSnapshotOwner('t1')
  await saveCopy('/catalog/pos?outletId=o1', catalog); await saveCopy('/sync/billing-pack?outletId=o1', p)
  await saveCopy('/floor/tables?outletId=o1', [{ id: 'tb1', areaId: 'ar', name: 'T1', capacity: 2, active: true, status: 'FREE', orderId: null }])
}
beforeEach(async () => {
  for (const t of [offlineDb.orders, offlineDb.bills, offlineDb.counters, offlineDb.sync, offlineDb.terminal, offlineDb.snapshot]) await t.clear()
  await offlineDb.terminal.put(terminal); localStorage.clear(); noteOnline(); down.mockClear(); vi.stubGlobal('fetch', down)
  setToken('tok'); setOfflineUser({ tenantId: 't1', userId: 'u1', role: 'CASHIER' }); setLocalHandler(gateway); await save()
})
afterEach(() => { setLocalHandler(null); setOfflineUser(null); vi.unstubAllGlobals() })

describe('the order screens with no internet', () => {
  it('takes an order from start to a paid bill using the same addresses as online', async () => {
    const d = await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' }) as OrderDetail; expect(d.order.deviceOrderNo).toBe('C-1')
    const id = d.order.id
    expect(((await api<unknown[]>('/orders?outletId=o1&status=OPEN'))).length).toBe(1)
    await post(`/orders/${id}/items`, { menuItemId: 'a', quantity: '2', modifierIds: [] })
    const sent = await post(`/orders/${id}/kots`, {}) as OrderDetail; expect(sent.kots[0].deviceKotNo).toBe('C-1')
    const preview = await post(`/orders/${id}/bills/preview`, {}) as { grandTotal: string }; expect(preview.grandTotal).toBe('210.00')
    const bill = await post(`/orders/${id}/bills`, {}) as Bill; expect(bill.billNumber).toBe('C-2026-27-000001')
    await post(`/bills/${bill.id}/payments`, { method: 'CASH', amount: '210.00', tenderedAmount: '500' })
    expect((await api<Bill>(`/bills/${bill.id}`)).status).toBe('PAID'); expect((await api<OrderDetail>(`/orders/${id}`)).order.status).toBe('PAID')
    expect((await api<Bill[]>(`/orders/${id}/bills`)).length).toBe(1)
  })
  it('shows a table with a running order as busy on the saved table board', async () => {
    await post('/orders', { outletId: 'o1', orderType: 'DINE_IN', tableId: 'tb1' })
    const tables = await api<{ status: string; orderId: string | null }[]>('/floor/tables?outletId=o1'); expect(tables[0].status).toBe('OCCUPIED'); expect(tables[0].orderId).toBeTruthy()
    await expect(post('/orders', { outletId: 'o1', orderType: 'DINE_IN', tableId: 'tb1' })).rejects.toMatchObject({ code: 'TABLE_OCCUPIED' })
  })
  it('says plainly what needs the internet', async () => {
    const id = ((await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })) as OrderDetail).order.id; await post(`/orders/${id}/items`, { menuItemId: 'a', quantity: '1' })
    const bill = await post(`/orders/${id}/bills`, {}) as Bill
    await expect(post(`/bills/${bill.id}/void`, { reason: 'x' })).rejects.toMatchObject({ code: 'NEEDS_INTERNET' })
    await expect(post(`/orders/${id}/cancel`, { reason: 'x' })).rejects.toMatchObject({ code: 'NEEDS_INTERNET' })
  })
  it('takes a UPI payment with the restaurant’s own QR and sends it with the account', async () => {
    await save(pack({ paymentAccounts: [{ id: 'ac1', label: 'Counter UPI', vpa: 'shop@okbank', payeeName: 'Spice Hut', isDefault: true }] }))
    const id = ((await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })) as OrderDetail).order.id; await post(`/orders/${id}/items`, { menuItemId: 'a', quantity: '2' })
    const bill = await post(`/orders/${id}/bills`, {}) as Bill
    const accounts = await api<{ id: string; label: string }[]>('/payment-accounts?outletId=o1'); expect(accounts).toMatchObject([{ id: 'ac1', label: 'Counter UPI' }]); expect(JSON.stringify(accounts)).not.toContain('okbank')
    const qr = await post(`/bills/${bill.id}/upi-qr`, {}) as { paymentId: string; qrPayload: string; amount: string }
    expect(qr.qrPayload).toContain('upi://pay?pa=shop%40okbank&pn=Spice%20Hut&am=210.00'); expect(qr.amount).toBe('210.00')
    await post(`/payments/${qr.paymentId}/confirm`, { reference: 'UTR1' })
    expect((await api<Bill>(`/bills/${bill.id}`)).payments[0]).toMatchObject({ method: 'UPI', reference: 'UTR1', paymentAccountId: 'ac1' })
    let sentDoc: { bills: { payments: Record<string, unknown>[] }[] } | undefined
    await syncNow(terminal, { send: async (_t, commands) => { sentDoc = commands[0].payload as typeof sentDoc; return { results: [{ commandId: commands[0].commandId, result: 'APPLIED' }] } } })
    expect(sentDoc?.bills[0].payments[0]).toMatchObject({ method: 'UPI', reference: 'UTR1', paymentAccountId: 'ac1', amount: '210.00' })
  })
  it('shows the server number next to the counter number once the order has been sent', async () => {
    const id = ((await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })) as OrderDetail).order.id; await post(`/orders/${id}/items`, { menuItemId: 'a', quantity: '1' })
    expect((await api<OrderDetail>(`/orders/${id}`)).order.orderNo).toBe(0)
    await syncNow(terminal, { send: async (_t, cs) => ({ results: cs.map((c) => ({ commandId: c.commandId, result: 'APPLIED' as const, serverOrderNo: 45 })) }) })
    expect((await api<OrderDetail>(`/orders/${id}`)).order).toMatchObject({ orderNo: 45, deviceOrderNo: 'C-1' })
    expect((await api<{ orderNo: number }[]>('/orders?outletId=o1&status=OPEN'))[0].orderNo).toBe(45)
  })
  it('a QR that was never made on this counter is left to the server', async () => {
    await expect(post('/payments/ghost/confirm', {})).rejects.toMatchObject({ code: 'NETWORK' })
  })
  it('does not take payments where a cash shift is required', async () => {
    await save(pack({ shiftsRequired: true }))
    const id = ((await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })) as OrderDetail).order.id; await post(`/orders/${id}/items`, { menuItemId: 'a', quantity: '1' })
    const bill = await post(`/orders/${id}/bills`, {}) as Bill
    await expect(post(`/bills/${bill.id}/payments`, { method: 'CASH', amount: '105.00' })).rejects.toMatchObject({ code: 'SHIFT_NEEDS_INTERNET' })
  })
  it('keeps a kitchen account out of billing and a captain out of bills', async () => {
    const id = ((await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })) as OrderDetail).order.id
    setOfflineUser({ tenantId: 't1', userId: 'u2', role: 'CAPTAIN' }); await expect(post(`/orders/${id}/bills`, {})).rejects.toMatchObject({ code: 'FORBIDDEN' })
    setOfflineUser({ tenantId: 't1', userId: 'u3', role: 'KITCHEN' }); await expect(post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })).rejects.toMatchObject({ code: 'FORBIDDEN' })
  })
  it('prints a bill and a ticket from the terminal, and marks a reprint as DUPLICATE', async () => {
    const id = ((await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })) as OrderDetail).order.id; await post(`/orders/${id}/items`, { menuItemId: 'a', quantity: '1' })
    const sent = await post(`/orders/${id}/kots`, {}) as OrderDetail; const bill = await post(`/orders/${id}/bills`, {}) as Bill
    const first = await post(`/bills/${bill.id}/print`, {}) as { mode: string; html: string }; const again = await post(`/bills/${bill.id}/print`, { duplicate: true }) as { html: string }
    expect(first.mode).toBe('HTML'); expect(first.html).toContain('C-2026-27-000001'); expect(first.html).not.toContain('DUPLICATE'); expect(again.html).toContain('** DUPLICATE **')
    expect(((await post(`/kots/${sent.kots[0].id}/print`, {})) as { html: string }).html).toContain('KOT C-1')
  })
  it('prints through the local print agent when one is set up, and falls back to the dialog when it does not answer', async () => {
    const id = ((await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })) as OrderDetail).order.id; await post(`/orders/${id}/items`, { menuItemId: 'a', quantity: '1' })
    const sent = await post(`/orders/${id}/kots`, {}) as OrderDetail; const bill = await post(`/orders/${id}/bills`, {}) as Bill
    localStorage.setItem('galla.localPrint', 'tok'); let agentUp = true; const agent: Record<string, unknown>[] = []
    vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) => { if (!String(url).startsWith('http://127.0.0.1:9171')) throw new TypeError('Failed to fetch'); if (!agentUp) throw new TypeError('no agent'); agent.push(JSON.parse(String(init?.body))); return new Response('{"ok":true}', { status: 200 }) }))
    expect(await post(`/bills/${bill.id}/print`, {})).toMatchObject({ mode: 'JOB' }); expect(await post(`/kots/${sent.kots[0].id}/print`, {})).toMatchObject({ mode: 'JOB' })
    expect(agent.map((d) => d.type)).toEqual(['BILL', 'KOT'])
    agentUp = false; expect(await post(`/bills/${bill.id}/print`, {})).toMatchObject({ mode: 'HTML' })
    localStorage.clear()
  })
  it('stops billing when the offline limit has passed, and tells the user why', async () => {
    await save(pack({ offlineMaxHours: 1 })); await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })
    localStorage.setItem('galla:offline-since', String(Date.now() - 2 * 3_600_000)); const locked = vi.fn(); window.addEventListener('galla:offline-locked', locked)
    await expect(post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })).rejects.toMatchObject({ code: 'OFFLINE_LOCKED', status: 423 }); expect(locked).toHaveBeenCalled()
  })
  it('behaves as before on a device that is not a paired terminal', async () => {
    await offlineDb.terminal.clear(); await expect(post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })).rejects.toMatchObject({ code: 'NETWORK' })
  })
})

describe('an order the server does not have yet, once the internet is back', () => {
  it('is still answered from this terminal, and goes to the server once it has been sent', async () => {
    const id = ((await post('/orders', { outletId: 'o1', orderType: 'TAKEAWAY' })) as OrderDetail).order.id
    const online = vi.fn(async () => json({ order: { id, status: 'SERVER' }, items: [], kots: [] })); vi.stubGlobal('fetch', online)
    expect((await api<OrderDetail>(`/orders/${id}`)).order.status).toBe('OPEN'); expect(online).not.toHaveBeenCalled()
    await syncNow(terminal, { send: async (_t, c) => ({ results: c.map((x) => ({ commandId: x.commandId, result: 'APPLIED' as const, serverOrderNo: 9 })) }) })
    expect((await api<OrderDetail>(`/orders/${id}`)).order.status).toBe('SERVER'); expect(online).toHaveBeenCalledTimes(1)
  })
  it('never touches orders of the server while online', async () => {
    const online = vi.fn(async () => json([])); vi.stubGlobal('fetch', online)
    await api('/orders?outletId=o1&status=OPEN'); expect(online).toHaveBeenCalledTimes(1)
  })
})

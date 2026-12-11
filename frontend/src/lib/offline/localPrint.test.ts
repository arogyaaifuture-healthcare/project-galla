import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { Bill } from '../../pages/pos/types'
import type { LocalOrder } from './db'
import { billDocument, checkLocalAgent, getLocalPrintToken, kotDocument, LOCAL_PRINT_URL, sendLocal, setLocalPrintToken } from './localPrint'

const bill = { billNumber: 'C-2026-27-000001', generatedAt: '2026-12-09T06:00:00Z', deviceOrderNo: 'C-1', customerName: null, subtotal: '200.00', discountTotal: '0.00', roundOff: '0.00', grandTotal: '210.00',
  lines: [{ name: 'Paneer', type: 'ITEM', quantity: '2', total: '200.00' }], taxSummary: [{ name: 'CGST', ratePercent: '2.5', amount: '5.00' }], payments: [{ method: 'CASH', amount: '210.00' }], header: null } as unknown as Bill
const order = { orderNo: 0, orderType: 'DINE_IN', tableName: 'T4', kots: [{ id: 'k1', kotNo: 'C-1', itemIds: ['i1'], sentAt: '2026-12-09T06:01:00Z', stationName: null }], items: [{ id: 'i1', quantity: '2', name: 'Tea', status: 'ACTIVE', modifiers: [{ name: 'Less sugar' }], notes: 'hot' }] } as unknown as LocalOrder
beforeEach(() => { localStorage.clear() })

describe('documents for the print agent', () => {
  it('a bill has the total, payments and a DUPLICATE mark on a reprint', () => {
    const d = billDocument(bill, { name: 'Spice Hut' }, true)
    expect(d.type).toBe('BILL'); expect(d.lines[0]).toMatchObject({ left: 'Spice Hut', align: 'center' }); expect(d.lines).toContainEqual({ left: '** DUPLICATE **', align: 'center', bold: true })
    expect(d.lines).toContainEqual({ left: 'Total', right: '210.00', bold: true }); expect(d.lines).toContainEqual({ left: 'Paneer x2', right: '200.00' }); expect(d.lines).toContainEqual({ left: 'CASH', right: '210.00' })
  })
  it('a kitchen ticket lists the active items with modifiers and notes, and is null for an unknown ticket', () => {
    const d = kotDocument(order, 'k1', false)!; expect(d.type).toBe('KOT'); expect(d.lines.map((l) => l.left)).toEqual(expect.arrayContaining(['2 x Tea', '  Less sugar', '  hot', 'Table T4 - Order 0']))
    expect(kotDocument(order, 'nope', false)).toBeNull()
  })
})
describe('sending to the agent', () => {
  it('does nothing without a token', async () => { const f = vi.fn(); expect(await sendLocal({ type: 'BILL', lines: [] }, null, f as never)).toBe(false); expect(f).not.toHaveBeenCalled() })
  it('posts to 127.0.0.1 with the token and is true only when the agent printed', async () => {
    const f = vi.fn().mockResolvedValueOnce({ ok: true }).mockResolvedValueOnce({ ok: false }).mockRejectedValueOnce(new TypeError('blocked'))
    expect(await sendLocal({ type: 'BILL', lines: [{ left: 'x' }] }, 'tok', f as never)).toBe(true)
    expect(f.mock.calls[0][0]).toBe(LOCAL_PRINT_URL + '/print'); expect(f.mock.calls[0][1].headers['X-Galla-Print-Token']).toBe('tok')
    expect(await sendLocal({ type: 'BILL', lines: [] }, 'tok', f as never)).toBe(false); expect(await sendLocal({ type: 'BILL', lines: [] }, 'tok', f as never)).toBe(false)
  })
  it('keeps the token on this device and removes it when emptied', () => { setLocalPrintToken(' abc '); expect(getLocalPrintToken()).toBe('abc'); setLocalPrintToken(''); expect(getLocalPrintToken()).toBeNull() })
})
describe('checking the agent', () => {
  const answer = (status: number, body?: unknown) => vi.fn().mockResolvedValue({ ok: status < 300, status, json: async () => body })
  it('reports each state in plain terms', async () => {
    expect(await checkLocalAgent(null)).toBe('NO_TOKEN'); expect(await checkLocalAgent('t', answer(401) as never)).toBe('TOKEN_REFUSED'); expect(await checkLocalAgent('t', vi.fn().mockRejectedValue(new Error('x')) as never)).toBe('NOT_REACHABLE')
    expect(await checkLocalAgent('t', answer(200, { ok: true, printers: { BILL: true, KOT: true } }) as never)).toBe('OK'); expect(await checkLocalAgent('t', answer(200, { ok: true, printers: { BILL: true, KOT: false } }) as never)).toEqual({ missing: ['KOT'] })
  })
})

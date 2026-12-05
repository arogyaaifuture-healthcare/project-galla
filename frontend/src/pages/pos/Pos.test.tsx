import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PosPage from './PosPage'
import ItemPicker from './ItemPicker'
import { equalShares, fromPaise, toPaise } from './money'
import type { Group, PosItem } from './types'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
type Call = { method: string; path: string; body: unknown; headers: Record<string, string> }

const order = (over: Record<string, unknown> = {}, items: unknown[] = [], kots: unknown[] = []) => ({ order: { id: 'ord1', orderNo: 7, orderType: 'DINE_IN', tableId: 't1', tableName: 'T1', status: 'OPEN', subtotal: '0.00', itemCount: items.length, ...over }, notes: null, items, kots })
const line = (id: string, over: Record<string, unknown> = {}) => ({ id, name: 'Butter Naan', quantity: '1', unitPrice: '40.00', lineTotal: '40.00', notes: null, status: 'ACTIVE', kotId: null, kotNo: null, modifiers: [], ...over })
const catalog = { etag: '"x"', categories: [{ id: 'c1', name: 'Breads' }], groups: [] as Group[], items: [{ id: 'i1', categoryId: 'c1', name: 'Butter Naan', shortCode: 'BN', basePrice: '40.00', foodType: 'VEG', available: true, variants: [], groupIds: [] }] }
const preview = { pricesIncludeTax: false, subtotal: '40.00', discountTotal: '0.00', serviceChargeTotal: '0.00', taxTotal: '2.00', totalBeforeRoundOff: '42.00', roundOff: '0.00', grandTotal: '42.00', lines: [], taxSummary: [{ name: 'CGST', ratePercent: '2.5', amount: '1.00' }, { name: 'SGST', ratePercent: '2.5', amount: '1.00' }] }
const bill = (over: Record<string, unknown> = {}) => ({ ...preview, id: 'b1', orderId: 'ord9', orderNo: 7, billNumber: 'B-2026-27-000001', status: 'GENERATED', generatedAt: '2026-11-30T10:00:00Z', discountReason: null, amountPaid: '0.00', remaining: '42.00', customerName: null,
  lines: [{ lineNo: 1, orderItemId: 'l1', type: 'ITEM', name: 'Butter Naan', quantity: '1', unitPrice: '40.00', gross: '40.00', discount: '0.00', tax: '2.00', total: '42.00', taxes: [] }], payments: [], ...over })

/** A tiny fake server: first matching rule wins; every call is recorded. */
function server(rules: [RegExp, (c: Call) => Response][]) {
  const calls: Call[] = []
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
    const path = String(url).replace(/^.*\/api\/v1/, ''); const method = init?.method ?? 'GET'
    const c: Call = { method, path, body: init?.body ? JSON.parse(String(init.body)) : undefined, headers: (init?.headers ?? {}) as Record<string, string> }
    calls.push(c)
    for (const [re, fn] of rules) if (re.test(method + ' ' + path)) return fn(c)
    return json({ code: 'NOT_MOCKED', message: method + ' ' + path }, 500)
  })
  return calls
}
const floor: [RegExp, () => Response][] = [
  [/^GET \/outlets$/, () => json([{ id: 'o1', name: 'Spice Hub', currencySymbol: '₹' }])],
  [/^GET \/floor\/areas/, () => json([{ id: 'a1', name: 'Hall', sortOrder: 0, active: true }])],
  [/^GET \/floor\/tables/, () => json([{ id: 't1', areaId: 'a1', name: 'T1', capacity: 4, active: true, status: 'FREE', orderId: null }, { id: 't2', areaId: 'a1', name: 'T2', capacity: 2, active: true, status: 'OCCUPIED', orderId: 'ord9' }])],
  [/^GET \/orders\?/, () => json([])],
]

describe('equalShares', () => {
  it('gives the extra paise to the last payer and always adds up', () => {
    expect(equalShares('100.00', 3)).toEqual(['33.33', '33.33', '33.34'])
    expect(equalShares('331.00', 2)).toEqual(['165.50', '165.50'])
    for (const [t, n] of [['0.01', 3], ['999.99', 7], ['1234.56', 11]] as const) expect(equalShares(t, n).reduce((a, s) => a + toPaise(s), 0)).toBe(toPaise(t))
    expect(equalShares('10.00', 0)).toEqual([]); expect(fromPaise(5)).toBe('0.05')
  })
})

describe('ItemPicker', () => {
  const item: PosItem = { id: 'i', categoryId: 'c', name: 'Curry', shortCode: null, basePrice: '220.00', foodType: 'VEG', available: true, groupIds: ['g1'], variants: [{ id: 'v1', name: 'Half', price: '130.00', active: true }, { id: 'v2', name: 'Full', price: '220.00', active: true }] }
  const groups: Group[] = [{ id: 'g1', name: 'Extras', minSelect: 1, maxSelect: 1, active: true, modifiers: [{ id: 'm1', name: 'Extra cheese', price: '25.00', active: true }, { id: 'm2', name: 'Spicy', price: '0.00', active: true }] }]
  it('needs a size and the required option before it can be added, and prices the choice', async () => {
    const onAdd = vi.fn()
    render(<ItemPicker item={item} groups={groups} onAdd={onAdd} onCancel={() => {}} />)
    const add = () => screen.getByRole('button', { name: /^Add/ })
    expect(add()).toBeDisabled(); expect(screen.getByText('Choose a size')).toBeInTheDocument()
    await userEvent.click(screen.getByLabelText(/Half/)); expect(add()).toBeDisabled(); expect(screen.getByText(/at least 1 in Extras/)).toBeInTheDocument()
    await userEvent.click(screen.getByLabelText(/Extra cheese/)); expect(add()).toBeEnabled(); expect(add()).toHaveTextContent('₹155.00')
    await userEvent.click(screen.getByLabelText(/Spicy/)); expect(add()).toHaveTextContent('₹130.00')     // single-choice group swaps the option
    await userEvent.click(add())
    expect(onAdd).toHaveBeenCalledWith({ variantId: 'v1', modifierIds: ['m2'], quantity: '1', notes: undefined })
  })
})

describe('PosPage', () => {
  it('switches to the order panel without leaving the ordering screen', async () => {
    server([...floor,
      [/^POST \/orders$/, () => json(order(), 201)],
      [/^GET \/orders\/ord1$/, () => json(order())],
      [/^GET \/catalog\/pos/, () => json(catalog)],
    ])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /Table T1, Free/ }))

    expect(screen.queryByRole('button', { name: 'Notifications' })).not.toBeInTheDocument()
    await userEvent.click(await screen.findByRole('button', { name: 'View order, 0 items' }))
    expect(screen.getByRole('button', { name: 'Return to menu' })).toBeInTheDocument()
    expect(screen.getByText('Select items from menu to add in order')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Proceed to Pay' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Return to menu' }))
    expect(screen.getByRole('button', { name: 'View order, 0 items' })).toBeInTheDocument()
  })

  it('paginates the ordering menu across pages', async () => {
    const manyCatalog = { ...catalog, items: Array.from({ length: 10 }, (_, index) => ({ id: `i${index + 1}`, categoryId: 'c1', name: `Item ${index + 1}`, shortCode: null, basePrice: '20.00', foodType: 'VEG', available: true, variants: [], groupIds: [] })) }
    server([...floor,
      [/^POST \/orders$/, () => json(order(), 201)],
      [/^GET \/orders\/ord1$/, () => json(order())],
      [/^GET \/catalog\/pos/, () => json(manyCatalog)],
    ])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /Table T1, Free/ }))
    await screen.findByRole('button', { name: /Item 9/ })
    expect(screen.queryByRole('button', { name: /Item 10/ })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(await screen.findByRole('button', { name: /Item 10/ })).toBeInTheDocument()
    expect(screen.getByText('Showing 10–10 of 10')).toBeInTheDocument()
  })

  it('opens a free table, adds an item, sends it to the kitchen with an idempotency key', async () => {
    let o = order()
    const calls = server([...floor,
      [/^POST \/orders$/, () => json(o, 201)],
      [/^GET \/orders\/ord1$/, () => json(o)],
      [/^GET \/catalog\/pos/, () => json(catalog)],
      [/^POST \/orders\/ord1\/items$/, () => { o = order({ subtotal: '40.00', itemCount: 1 }, [line('l1')]); return json(o, 201) }],
      [/^POST \/orders\/ord1\/kots$/, () => { o = order({ subtotal: '40.00', itemCount: 1 }, [line('l1', { kotId: 'k1', kotNo: 1 })], [{ id: 'k1', kotNo: 1, stationName: 'Tandoor', status: 'SENT', itemIds: ['l1'] }]); return json(o, 201) }],
    ])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /Table T1, Free/ }))
    expect(calls.find((c) => c.method === 'POST' && c.path === '/orders')?.body).toEqual({ outletId: 'o1', orderType: 'DINE_IN', tableId: 't1' })
    await userEvent.click(await screen.findByRole('button', { name: /Butter Naan/ }))
    expect(await screen.findByText('KOT', { exact: false }, { timeout: 100 }).catch(() => null)).toBeNull()
    const send = await screen.findByRole('button', { name: /Send to kitchen \(1\)/ })
    await userEvent.click(send)
    await screen.findByText(/KOT 1/)
    const kot = calls.find((c) => c.path === '/orders/ord1/kots')!
    expect(kot.headers['Idempotency-Key']).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Send to kitchen/ })).toBeNull()
  })

  it('bills, takes cash with change and shows the paid state', async () => {
    const o = order({ id: 'ord9', subtotal: '40.00', itemCount: 1 }, [line('l1', { kotId: 'k1', kotNo: 1 })])
    let b = bill()
    const calls = server([...floor,
      [/^GET \/orders\/ord9$/, () => json(o)], [/^GET \/catalog\/pos/, () => json(catalog)],
      [/^GET \/orders\/ord9\/bills$/, () => json(b.status === 'GENERATED' && b.amountPaid === '0.00' && calls.some((c) => c.path === '/orders/ord9/bills' && c.method === 'POST') ? [b] : [])],
      [/^POST \/orders\/ord9\/bills\/preview$/, () => json(preview)],
      [/^POST \/orders\/ord9\/bills$/, () => json(b, 201)],
      [/^GET \/bills\/b1$/, () => json(b)],
      [/^POST \/bills\/b1\/payments$/, () => { b = bill({ status: 'PAID', amountPaid: '42.00', remaining: '0.00', payments: [{ id: 'p1', method: 'CASH', amount: '42.00', tenderedAmount: '100.00', changeAmount: '58.00', status: 'SUCCESS', createdAt: '' }] }); return json(b, 201) }],
    ])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /Table T2, Running/ }))
    await userEvent.click(await screen.findByRole('button', { name: /Proceed to Pay/ }))
    const totals = await screen.findByLabelText('Bill totals')
    expect(within(totals).getByText('₹42.00')).toBeInTheDocument(); expect(within(totals).getByText('CGST 2.5%')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Generate bill' }))
    expect(calls.find((c) => c.method === 'POST' && c.path === '/orders/ord9/bills')!.headers['Idempotency-Key']).toBeTruthy()
    await screen.findByText(/Still to pay/)
    await userEvent.type(screen.getByLabelText('Cash given'), '100')
    expect(await screen.findByText(/Change to return/)).toHaveTextContent('₹58.00')
    await userEvent.click(screen.getByRole('button', { name: 'Record payment' }))
    expect(await screen.findByText(/Paid in full/)).toBeInTheDocument()
    expect(calls.find((c) => c.path === '/bills/b1/payments')!.body).toEqual({ method: 'CASH', amount: '42.00', tenderedAmount: '100' })
    const print = vi.spyOn(window, 'print').mockImplementation(() => {})
    await userEvent.click(screen.getByRole('button', { name: 'Print bill' }))
    expect(print).toHaveBeenCalledTimes(1)
    print.mockRestore()
  })

  it('asks a cashier for a manager PIN when cancelling a sent item, then retries with the token', async () => {
    const o = order({ id: 'ord9', subtotal: '40.00', itemCount: 1 }, [line('l1', { kotId: 'k1', kotNo: 1 })])
    const calls = server([...floor, [/^GET \/orders\/ord9$/, () => json(o)], [/^GET \/catalog\/pos/, () => json(catalog)],
      [/^POST \/auth\/override$/, () => json({ overrideToken: 'tok-123', expiresIn: 120 })],
      [/^POST \/orders\/ord9\/items\/l1\/cancel$/, (c) => (c.headers['X-Override-Token'] ? json(order({}, [line('l1', { status: 'CANCELLED' })])) : json({ code: 'OVERRIDE_REQUIRED', message: 'A manager approval is required for this action' }, 403))]])
    vi.spyOn(window, 'prompt').mockReturnValue('Guest changed mind')
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /Table T2, Running/ }))
    await userEvent.click(await screen.findByRole('button', { name: 'Cancel item' }))
    const dlg = await screen.findByRole('dialog'); expect(dlg).toHaveTextContent('A manager must approve')
    await userEvent.type(within(dlg).getByLabelText('Manager PIN'), '4821'); await userEvent.click(within(dlg).getByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(calls.filter((c) => c.path.endsWith('/cancel')).length).toBe(2))
    const retry = calls.filter((c) => c.path.endsWith('/cancel'))[1]
    expect(retry.headers['X-Override-Token']).toBe('tok-123'); expect(retry.body).toEqual({ reason: 'Guest changed mind' })
    expect(calls.find((c) => c.path === '/auth/override')!.body).toEqual({ outletId: 'o1', pin: '4821' })
  })

  it('shows the server message when a table is taken, and lists takeaway orders', async () => {
    server([...floor.filter(([r]) => !/orders/.test(String(r))), [/^GET \/orders\?.*status=OPEN/, () => json([{ id: 'ow', orderNo: 3, orderType: 'TAKEAWAY', tableId: null, tableName: null, status: 'OPEN', subtotal: '90.00', itemCount: 2 }])], [/^GET \/orders\?/, () => json([])],
      [/^POST \/orders$/, () => json({ code: 'TABLE_OCCUPIED', message: 'This table already has a running order' }, 409)]])
    render(<PosPage role="OWNER" restaurant="Spice Hub" />)
    expect(await screen.findByText(/#3 · Takeaway · 2 items/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /Table T1, Free/ }))
    expect(await screen.findByRole('alert')).toHaveTextContent('already has a running order')
  })
})

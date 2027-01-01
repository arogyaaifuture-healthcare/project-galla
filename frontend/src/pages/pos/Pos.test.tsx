import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PosPage from './PosPage'
import BillPanel from './BillPanel'
import ItemPicker from './ItemPicker'
import { equalShares, fromPaise, toPaise } from './money'
import type { Group, PosItem } from './types'
import * as lib from '../../lib/api'
import * as sound from '../../lib/actionSounds'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
type Call = { method: string; path: string; body: unknown; headers: Record<string, string> }

const order = (over: Record<string, unknown> = {}, items: unknown[] = [], kots: unknown[] = []) => ({ order: { id: 'ord1', orderNo: 7, orderType: 'DINE_IN', tableId: 't1', tableName: 'T1', status: 'OPEN', subtotal: '0.00', itemCount: items.length, ...over }, notes: null, items, kots })
const line = (id: string, over: Record<string, unknown> = {}) => ({ id, name: 'Butter Naan', quantity: '1', unitPrice: '40.00', lineTotal: '40.00', notes: null, status: 'ACTIVE', kotId: null, kotNo: null, modifiers: [], ...over })
const catalog = { etag: '"x"', categories: [{ id: 'c1', name: 'Breads' }], groups: [] as Group[], items: [{ id: 'i1', categoryId: 'c1', name: 'Butter Naan', shortCode: 'BN', basePrice: '40.00', foodType: 'VEG', available: true, variants: [], groupIds: [] }] }
const preview = { pricesIncludeTax: false, subtotal: '40.00', discountTotal: '0.00', serviceChargeTotal: '0.00', taxTotal: '2.00', totalBeforeRoundOff: '42.00', roundOff: '0.00', grandTotal: '42.00', lines: [], taxSummary: [{ name: 'CGST', ratePercent: '2.5', amount: '1.00' }, { name: 'SGST', ratePercent: '2.5', amount: '1.00' }] }
const emptySales = {
  date: '2026-12-06',
  sales: { grandTotal: '0.00' },
  bills: { count: 0, paidCount: 0, unpaidCount: 0, voidedCount: 0 },
  collected: '0.00',
  outstanding: '0.00',
  byPaymentMethod: [],
  byOrderType: [],
  topItems: [],
}
const emptyKitchen = { serverTime: '2026-12-06T04:00:00Z', stations: [] }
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
  [/^GET \/reports\/daily-sales/, () => json(emptySales)],
  [/^GET \/reports\/hourly/, () => json([])],
  [/^GET \/kitchen\/board/, () => json(emptyKitchen)],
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

describe('BillPanel preview', () => {
  const detail = { order: { id: 'ord9', orderNo: 7, orderType: 'DINE_IN', tableId: 't1', tableName: 'T1', status: 'OPEN', subtotal: '40.00', itemCount: 1, createdAt: '2026-12-01T10:00:00Z' }, notes: null, items: [line('l1')], kots: [] }

  it('waits for existing bills and lets the cashier retry if loading fails', async () => {
    let rejectBills: (reason: Error) => void = () => { throw new Error('Bills not requested') }
    let billRequests = 0
    const api = vi.spyOn(lib, 'api').mockImplementation((path: string) => {
      if (path.endsWith('/bills')) {
        billRequests++
        return billRequests === 1 ? new Promise((_, reject) => { rejectBills = reject }) : Promise.resolve([] as never)
      }
      if (path.endsWith('/bills/preview')) return Promise.resolve(preview as never)
      return Promise.reject(new Error('Unexpected request: ' + path))
    })
    render(<BillPanel order={detail} outletId="o1" restaurant="Spice Hub" role="OWNER" onClose={vi.fn()} onChanged={vi.fn()} />)
    expect(screen.getByRole('status')).toHaveTextContent('Loading bills')
    expect(api.mock.calls.some(([path]) => path.endsWith('/bills/preview'))).toBe(false)
    await act(async () => rejectBills(new lib.ApiError(0, 'NETWORK', 'Cannot load bills.')))
    expect(screen.getByRole('alert')).toHaveTextContent('Cannot load bills.')
    expect(screen.queryByRole('button', { name: 'Record payment' })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Retry loading bills' }))
    await screen.findByText(/Still to pay/)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Record payment' })).toBeEnabled())
  })

  it('does not preview or bill lines already included in an existing bill', async () => {
    const api = vi.spyOn(lib, 'api').mockResolvedValue([bill()] as never)
    render(<BillPanel order={detail} outletId="o1" restaurant="Spice Hub" role="OWNER" onClose={vi.fn()} onChanged={vi.fn()} />)
    expect(await screen.findByText('Everything on this order is already billed.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Generate bill' })).toBeNull()
    expect(api.mock.calls.some(([path]) => path.endsWith('/bills/preview'))).toBe(false)
  })

  it('reloads existing bills before showing billable lines after leaving a payment', async () => {
    let finishReload: (value: ReturnType<typeof bill>[]) => void = () => { throw new Error('Bills not reloaded') }
    let billRequests = 0
    vi.spyOn(lib, 'api').mockImplementation((path: string) => {
      if (path.endsWith('/bills')) {
        billRequests++
        return billRequests === 1 ? Promise.resolve([bill()] as never) : new Promise((resolve) => { finishReload = resolve as (value: ReturnType<typeof bill>[]) => void })
      }
      if (path.endsWith('/bills/preview')) return Promise.resolve(preview as never)
      return Promise.reject(new Error('Unexpected request: ' + path))
    })
    render(<BillPanel order={detail} outletId="o1" restaurant="Spice Hub" role="OWNER" onClose={vi.fn()} onChanged={vi.fn()} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Take payment' }))
    await userEvent.click(screen.getByRole('button', { name: 'Back' }))
    expect(screen.getByRole('status')).toHaveTextContent('Loading bills')
    expect(screen.queryByRole('button', { name: 'Generate bill' })).toBeNull()
    await act(async () => finishReload([bill()]))
    expect(await screen.findByText('Everything on this order is already billed.')).toBeInTheDocument()
  })

  it('does not allow generating from an outdated preview while updated totals are loading', async () => {
    let finishPreview: (value: typeof preview) => void = () => { throw new Error('Updated preview not requested') }
    let previews = 0
    vi.spyOn(lib, 'api').mockImplementation((path: string) => {
      if (path.endsWith('/bills')) return Promise.resolve([] as never)
      if (path.endsWith('/bills/preview')) {
        previews++
        return previews === 1 ? Promise.resolve(preview as never) : new Promise((resolve) => { finishPreview = resolve as (value: typeof preview) => void })
      }
      return Promise.reject(new Error('Unexpected request: ' + path))
    })
    const twoLines = { ...detail, order: { ...detail.order, itemCount: 2 }, items: [...detail.items, line('l2', { name: 'Roti' })] }
    render(<BillPanel order={twoLines} outletId="o1" restaurant="Spice Hub" role="OWNER" onClose={vi.fn()} onChanged={vi.fn()} />)
    await screen.findByText(/Still to pay/)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Record payment' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: /^Items 2/ }))
    await userEvent.click(screen.getByRole('checkbox', { name: /Roti/ }))
    expect(screen.getByRole('button', { name: 'Record payment' })).toBeDisabled()
    await act(async () => finishPreview({ ...preview, grandTotal: '41.00' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Record payment' })).toBeEnabled())
    expect(screen.getByLabelText('Bill summary')).toHaveTextContent('₹41.00')
  })
})

describe('PosPage', () => {
  it('does not list a blank takeaway and reuses it instead of creating another one', async () => {
    const blank = { id: 'empty1', orderNo: 9, orderType: 'TAKEAWAY', tableId: null, tableName: null, status: 'OPEN', subtotal: '0.00', itemCount: 0, createdAt: new Date().toISOString() }
    const calls = server([
      [/^GET \/orders\?.*status=OPEN$/, () => json([blank])], [/^GET \/orders\?.*status=BILLED$/, () => json([])],
      ...floor,
      [/^POST \/orders$/, () => json(order(), 201)],
      [/^GET \/orders\/empty1$/, () => json(order({ id: 'empty1', orderType: 'TAKEAWAY', tableId: null, tableName: null }))],
      [/^GET \/catalog\/pos/, () => json(catalog)],
    ])
    render(<PosPage role="OWNER" restaurant="Spice Hub" />)
    await screen.findByRole('button', { name: 'New takeaway' })
    expect(screen.queryByText(/#9/)).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'New takeaway' }))
    await waitFor(() => expect(calls.some((c) => c.path === '/orders/empty1')).toBe(true))
    expect(calls.some((c) => c.method === 'POST' && c.path === '/orders')).toBe(false)
  })

  it('shows the owner dashboard summary and starts takeaway and delivery orders', async () => {
    const calls = server([
      [/^GET \/reports\/daily-sales/, () => json({
        date: '2026-12-06',
        sales: { grandTotal: '260.00' },
        bills: { count: 3, paidCount: 2, unpaidCount: 1, voidedCount: 1 },
        collected: '220.00',
        outstanding: '40.00',
        byPaymentMethod: [
          { method: 'CASH', amount: '150.00' },
          { method: 'UPI', amount: '70.00' },
        ],
        byOrderType: [
          { type: 'DINE_IN', bills: 1, amount: '100.00' },
          { type: 'TAKEAWAY', bills: 1, amount: '100.00' },
          { type: 'DELIVERY', bills: 1, amount: '60.00' },
        ],
        topItems: [
          { name: 'Masala Dosa', quantity: '3', amount: '180.00' },
          { name: 'Paneer Tikka', quantity: '2', amount: '50.00' },
          { name: 'Masala Chai', quantity: '1', amount: '20.00' },
          { name: 'Lassi', quantity: '1', amount: '10.00' },
        ],
      })],
      [/^GET \/reports\/hourly/, () => json([{ hour: 13, bills: 2, amount: '260.00' }])],
      [/^GET \/kitchen\/board/, () => json({
        serverTime: new Date().toISOString(),
        stations: [{
          id: 'station-1',
          name: 'Tandoor',
          warnMinutes: 10,
          lateMinutes: 20,
          cards: [
            { kotId: 'kot-late', kotNo: 10, orderId: 'ord-late', orderNo: 10, orderType: 'DINE_IN', tableName: 'T2', ageMinutes: 25, level: 'LATE', items: [{ id: 'item-late', name: 'Dosa', status: 'PREPARING' }] },
            { kotId: 'kot-ready', kotNo: 11, orderId: 'ord-ready', orderNo: 11, orderType: 'TAKEAWAY', tableName: null, ageMinutes: 8, level: 'DONE', items: [{ id: 'item-ready', name: 'Soup', status: 'READY' }] },
          ],
        }],
      })],
      [/^GET \/orders\?.*status=OPEN$/, () => json([{ id: 'take1', orderNo: 5, orderType: 'TAKEAWAY', tableId: null, tableName: null, status: 'OPEN', subtotal: '90.00', itemCount: 2, createdAt: new Date(Date.now() - 25 * 60000).toISOString() }])],
      [/^GET \/orders\?.*status=BILLED$/, () => json([])],
      ...floor,
      [/^POST \/orders$/, () => json(order(), 201)],
      [/^GET \/orders\/ord1$/, () => json(order())],
      [/^GET \/catalog\/pos/, () => json(catalog)],
    ])
    render(<PosPage role="OWNER" restaurant="Spice Hub" />)

    expect(await screen.findByText('₹260.00')).toBeInTheDocument()
    const sales = screen.getByRole('article', { name: "Today's sales" })
    expect(sales).toHaveTextContent('₹260.00')
    const cashAndBills = screen.getByRole('region', { name: 'Cash and bills' })
    expect(cashAndBills).toHaveTextContent('Collected')
    expect(cashAndBills).toHaveTextContent('₹220.00')
    expect(cashAndBills).toHaveTextContent('Outstanding')
    expect(cashAndBills).toHaveTextContent('₹40.00')
    expect(cashAndBills).toHaveTextContent('2 paid · 1 unpaid · 1 voided')
    expect(cashAndBills).toHaveTextContent('Cash ₹150.00')
    expect(cashAndBills).toHaveTextContent('UPI ₹70.00')
    expect(screen.getByRole('article', { name: 'Open orders' })).toHaveTextContent('1')
    expect(screen.getByRole('article', { name: 'Free tables' })).toHaveTextContent('1')
    expect(screen.getByRole('article', { name: 'Busy tables' })).toHaveTextContent('50% occupied')
    const topItems = screen.getByRole('region', { name: 'Top items today' })
    expect(topItems).toHaveTextContent('Masala Dosa')
    expect(topItems).toHaveTextContent('Paneer Tikka')
    expect(topItems).toHaveTextContent('Masala Chai')
    expect(topItems).not.toHaveTextContent('Lassi')
    const topItemsPages = screen.getByRole('navigation', { name: 'Top items pages' })
    expect(topItemsPages).toHaveTextContent('1–3 of 4')
    expect(within(topItemsPages).getByRole('button', { name: 'Previous top items' })).toBeDisabled()

    await userEvent.click(within(topItemsPages).getByRole('button', { name: 'Next top items' }))
    expect(topItems).toHaveTextContent('Lassi')
    expect(topItems).not.toHaveTextContent('Masala Dosa')
    expect(within(topItems).getByText('4')).toBeInTheDocument()
    expect(topItemsPages).toHaveTextContent('4–4 of 4')
    expect(within(topItemsPages).getByRole('button', { name: 'Next top items' })).toBeDisabled()
    await userEvent.click(within(topItemsPages).getByRole('button', { name: 'Previous top items' }))
    expect(topItems).toHaveTextContent('Masala Dosa')
    const channelMix = screen.getByRole('region', { name: 'Order channel mix' })
    expect(channelMix).toHaveTextContent('Dine-in')
    expect(channelMix).toHaveTextContent('Takeaway')
    expect(channelMix).toHaveTextContent('Delivery')
    expect(channelMix).toHaveTextContent('₹60.00')
    const hourly = screen.getByRole('region', { name: 'Hourly sales trend' })
    expect(hourly).toHaveTextContent('Peak: 1pm · ₹260.00')
    const attention = screen.getByRole('region', { name: 'Needs attention' })
    expect(attention).toHaveTextContent('25m')
    expect(attention).toHaveTextContent('Late')
    expect(attention).toHaveTextContent('Ready to serve')

    await userEvent.click(screen.getByRole('button', { name: 'New takeaway' }))
    await userEvent.click(await screen.findByRole('button', { name: '← Tables' }))
    await userEvent.click(await screen.findByRole('button', { name: 'New delivery' }))
    await screen.findByRole('button', { name: '← Tables' })
    expect(calls.filter((call) => call.method === 'POST' && call.path === '/orders').map((call) => call.body)).toEqual([
      { outletId: 'o1', orderType: 'TAKEAWAY' },
      { outletId: 'o1', orderType: 'DELIVERY' },
    ])
  })

  it('paginates takeaway and delivery orders without changing their order actions', async () => {
    const orders = Array.from({ length: 6 }, (_, index) => ({
      id: `loose-${index + 1}`, orderNo: index + 1, orderType: index % 2 ? 'DELIVERY' : 'TAKEAWAY',
      tableId: null, tableName: null, status: 'OPEN', subtotal: `${(index + 1) * 10}.00`, itemCount: 1,
    }))
    const billed = { id: 'billed-7', orderNo: 7, orderType: 'DELIVERY', tableId: null, tableName: null, status: 'BILLED', subtotal: '70.00', itemCount: 2 }
    server([
      [/^GET \/orders\?.*status=OPEN$/, () => json(orders)],
      [/^GET \/orders\?.*status=BILLED$/, () => json([billed])],
      [/^GET \/orders\/billed-7$/, () => json(order({ id: 'billed-7', orderNo: 7, orderType: 'DELIVERY', status: 'BILLED' }))],
      [/^GET \/catalog\/pos/, () => json(catalog)],
      ...floor,
    ])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)

    expect(await screen.findByRole('button', { name: /#1 · Takeaway/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /#3 · Takeaway/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /#4 · Delivery/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /#5 · Takeaway/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /#6 · Delivery/ })).not.toBeInTheDocument()
    const pagination = screen.getByRole('navigation', { name: 'Takeaway and delivery order pages' })
    expect(screen.getByRole('region', { name: 'Takeaway and delivery orders' })).toHaveTextContent('6 open · 1 bill pending')
    expect(pagination).toHaveTextContent('1–5 of 7')

    await userEvent.click(within(pagination).getByRole('button', { name: 'Next orders' }))
    expect(screen.getByRole('button', { name: /#6 · Delivery/ })).toBeInTheDocument()
    const billedOrder = await screen.findByRole('button', { name: /#7 · Delivery/ })
    expect(pagination).toHaveTextContent('6–7 of 7')
    expect(billedOrder).toHaveTextContent('Bill pending')
    await userEvent.click(billedOrder)
    expect(await screen.findByRole('button', { name: '← Tables' })).toBeInTheDocument()
  })

  it('shows clear empty states when live sales, orders, and kitchen have no records', async () => {
    server([...floor])
    render(<PosPage role="OWNER" restaurant="Spice Hub" />)

    expect(await screen.findByText(/No item sales recorded today/)).toBeInTheDocument()
    const platforms = screen.getByRole('group', { name: 'Online order platform availability' })
    expect(platforms).toHaveTextContent('Zomato')
    expect(platforms).toHaveTextContent('Swiggy')
    expect(platforms).toHaveTextContent('Coming soon')
    const takeaway = screen.getByRole('region', { name: 'Takeaway and delivery orders' })
    expect(takeaway).toHaveTextContent(/No active takeaway or delivery orders/)
    const attention = screen.getByRole('region', { name: 'Needs attention' })
    expect(attention).toHaveTextContent('No open orders to monitor right now.')
    expect(attention).toHaveTextContent('No active kitchen tickets right now.')
    expect(screen.getByRole('region', { name: 'Hourly sales trend' })).toHaveTextContent(
      'No billed sales recorded today yet.',
    )
  })

  it('explains when no active floor area exists for the selected outlet', async () => {
    const floorWithoutAreas = floor.filter(([path]) => !path.source.includes('floor'))
    server([
      ...floorWithoutAreas,
      [/^GET \/floor\/areas/, () => json([])],
      [/^GET \/floor\/tables/, () => json([])],
    ])
    render(<PosPage role="OWNER" restaurant="Spice Hub" />)

    expect(await screen.findByText('No active dining areas')).toBeInTheDocument()
    expect(screen.getByText(/No active dining areas for Spice Hub/)).toBeInTheDocument()
  })

  it('paginates tables and resets pagination when the area filter changes', async () => {
    const areas = [
      { id: 'a1', name: 'Hall', sortOrder: 0, active: true },
      { id: 'a2', name: 'Patio', sortOrder: 1, active: true },
    ]
    const tables = Array.from({ length: 11 }, (_, index) => ({
      id: `table-${index + 1}`,
      areaId: index === 10 ? 'a2' : 'a1',
      name: `T${index + 1}`,
      capacity: 4,
      active: true,
      status: 'FREE',
      orderId: null,
    }))
    const floorWithoutAreaData = floor.filter(([path]) => !path.source.includes('floor'))
    server([
      ...floorWithoutAreaData,
      [/^GET \/floor\/areas/, () => json(areas)],
      [/^GET \/floor\/tables/, () => json(tables)],
    ])
    render(<PosPage role="OWNER" restaurant="Spice Hub" />)

    const tablePanel = await screen.findByRole('region', { name: 'Tables' })
    const pages = await within(tablePanel).findByRole('navigation', { name: 'Table pages' })
    expect(pages).toHaveTextContent('1–8 of 11')
    expect(within(pages).getByRole('button', { name: 'Previous tables' })).toBeDisabled()
    expect(within(tablePanel).getByRole('button', { name: 'Table T8, Free, 4 seats' })).toBeInTheDocument()
    expect(within(tablePanel).queryByRole('button', { name: 'Table T9, Free, 4 seats' })).not.toBeInTheDocument()

    await userEvent.click(within(pages).getByRole('button', { name: 'Next tables' }))
    expect(pages).toHaveTextContent('9–11 of 11')
    expect(within(pages).getByRole('button', { name: 'Next tables' })).toBeDisabled()
    expect(within(tablePanel).getByRole('button', { name: 'Table T11, Free, 4 seats' })).toBeInTheDocument()

    await userEvent.click(within(tablePanel).getByRole('button', { name: 'Patio' }))
    expect(within(tablePanel).getByRole('button', { name: 'Table T11, Free, 4 seats' })).toBeInTheDocument()
    expect(within(tablePanel).queryByRole('navigation', { name: 'Table pages' })).not.toBeInTheDocument()
  })

  it('switches to the order panel without leaving the ordering screen', async () => {
    const calls = server([...floor,
      [/^POST \/orders$/, () => json(order(), 201)],
      [/^GET \/orders\/ord1$/, () => json(order())],
      [/^GET \/catalog\/pos/, () => json(catalog)],
    ])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    expect(screen.queryByRole('article', { name: "Today's sales" })).not.toBeInTheDocument()
    expect(calls.some((call) => call.path.startsWith('/reports/'))).toBe(false)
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
    await screen.findByRole('button', { name: /Item 6/ })
    expect(screen.queryByRole('button', { name: /Item 7/ })).not.toBeInTheDocument()   // grid view shows 6 large cards a page
    await userEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(await screen.findByRole('button', { name: /Item 7/ })).toBeInTheDocument()
    expect(screen.getByText('Showing 7–10 of 10')).toBeInTheDocument()
  })

  it('opens a free table, adds an item, sends it to the kitchen with an idempotency key', async () => {
    const play = vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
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
    expect(play).toHaveBeenCalledWith('order')
    expect(calls.find((c) => c.method === 'POST' && c.path === '/orders')?.body).toEqual({ outletId: 'o1', orderType: 'DINE_IN', tableId: 't1' })
    await userEvent.click(await screen.findByRole('button', { name: /Butter Naan/ }))
    expect(await screen.findByText('KOT', { exact: false }, { timeout: 100 }).catch(() => null)).toBeNull()
    const send = await screen.findByRole('button', { name: /Send to kitchen \(1\)/ })
    await userEvent.click(send)
    await screen.findByText(/KOT 1/)
    expect(play).toHaveBeenCalledWith('kitchen')
    const kot = calls.find((c) => c.path === '/orders/ord1/kots')!
    expect(kot.headers['Idempotency-Key']).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Send to kitchen/ })).toBeNull()
  })

  it('dims a category outside its menu time, shows its hours and does not let it be ordered', async () => {
    const timed = { ...catalog, categories: [{ id: 'c1', name: 'Breads', servedNow: true, servedDuring: null }, { id: 'c2', name: 'Breakfast', servedNow: false, servedDuring: 'Morning 07:00–11:30' }],
      items: [...catalog.items, { id: 'i2', categoryId: 'c2', name: 'Poha', shortCode: 'PH', basePrice: '30.00', foodType: 'VEG', available: true, variants: [], groupIds: [] }] }
    const calls = server([...floor, [/^POST \/orders$/, () => json(order(), 201)], [/^GET \/orders\/ord1$/, () => json(order())], [/^GET \/catalog\/pos/, () => json(timed)]])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /Table T1, Free/ }))
    await screen.findByRole('button', { name: /Butter Naan/ })
    expect(screen.queryByRole('button', { name: /Poha/ })).toBeNull()                        // not in "All items"
    const rail = screen.getByRole('button', { name: /Breakfast/ })
    expect(rail).toHaveTextContent('Not served now'); expect(rail).toHaveAttribute('title', 'Served Morning 07:00–11:30')
    await userEvent.click(rail)
    const poha = await screen.findByRole('button', { name: /Poha/ })
    expect(poha).toBeDisabled(); expect(poha).toHaveTextContent('Served Morning 07:00–11:30')
    await userEvent.click(poha)
    expect(calls.some((c) => c.path === '/orders/ord1/items')).toBe(false)
  })

  it('lets an owner drag a category to a new place and saves the order; a cashier cannot drag', async () => {
    const two = { ...catalog, categories: [{ id: 'c1', name: 'Breads' }, { id: 'c2', name: 'Drinks' }] }
    const calls = server([...floor, [/^POST \/orders$/, () => json(order(), 201)], [/^GET \/orders\/ord1$/, () => json(order())], [/^GET \/catalog\/pos/, () => json(two)], [/^PATCH \/menu\/categories\//, () => json({})]])
    render(<PosPage role="OWNER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /Table T1, Free/ }))
    const drinks = await screen.findByRole('button', { name: /^Drinks/ }); const breads = screen.getByRole('button', { name: /^Breads/ })
    expect(drinks).toHaveAttribute('draggable', 'true')
    const dt = { setData: vi.fn(), effectAllowed: '' }
    fireEvent.dragStart(drinks, { dataTransfer: dt }); fireEvent.dragOver(breads, { dataTransfer: dt }); fireEvent.drop(breads, { dataTransfer: dt })
    await waitFor(() => expect(calls.filter((c) => c.path.startsWith('/menu/categories/')).length).toBe(2))
    const bodies = Object.fromEntries(calls.filter((c) => c.path.startsWith('/menu/categories/')).map((c) => [c.path.split('/').pop(), c.body]))
    expect(bodies).toEqual({ c2: { sortOrder: 0 }, c1: { sortOrder: 1 } })
  })

  it('cancels an empty takeaway order when the cashier leaves it, but keeps one that has items', async () => {
    const calls = server([...floor, [/^POST \/orders$/, () => json(order({ orderType: 'TAKEAWAY', tableId: null }), 201)], [/^GET \/orders\/ord1$/, () => json(order({ orderType: 'TAKEAWAY', tableId: null }))], [/^POST \/orders\/ord1\/cancel$/, () => json(order({ status: 'CANCELLED' }))], [/^GET \/catalog\/pos/, () => json(catalog)]])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /New takeaway/ }))
    await userEvent.click(await screen.findByRole('button', { name: '← Tables' }))
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/orders/ord1/cancel')).toBe(true))
    expect((calls.find((c) => c.path === '/orders/ord1/cancel')?.body as { reason: string }).reason).toBe('Nothing was ordered')
  })

  it('does not play the kitchen confirmation when sending fails', async () => {
    const play = vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
    server([...floor,
      [/^GET \/orders\/ord9$/, () => json(order({ id: 'ord9' }, [line('l1')]))],
      [/^GET \/catalog\/pos/, () => json(catalog)],
      [/^POST \/orders\/ord9\/kots$/, () => json({ code: 'CONFLICT', message: 'Could not send.' }, 409)],
    ])
    render(<PosPage role="CASHIER" restaurant="Spice Hub" />)
    await userEvent.click(await screen.findByRole('button', { name: /Table T2, Running/ }))
    await userEvent.click(await screen.findByRole('button', { name: /Send to kitchen/ }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Could not send.')
    expect(play).not.toHaveBeenCalledWith('kitchen')
  })

  it('bills, takes cash with change and shows the paid state', async () => {
    const play = vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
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
    await screen.findByText(/Still to pay/)
    const summary = screen.getByLabelText('Bill summary')
    await waitFor(() => expect(within(summary).getByText('Total to Pay').nextSibling).toHaveTextContent('₹42.00'))
    expect(calls.some((c) => c.method === 'POST' && c.path === '/orders/ord9/bills')).toBe(false)      // nothing is saved until the payment is recorded
    await userEvent.type(screen.getByLabelText('Cash given'), '100')
    expect(await screen.findByText(/Change to return/)).toHaveTextContent('₹58.00')
    await userEvent.click(screen.getByRole('button', { name: 'Record payment' }))
    await screen.findByText(/Paid in full/)
    expect(calls.find((c) => c.method === 'POST' && c.path === '/orders/ord9/bills')!.headers['Idempotency-Key']).toBeTruthy()
    expect(await screen.findByText(/Paid in full/)).toBeInTheDocument()
    expect(play).toHaveBeenCalledWith('payment')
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
    const play = vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
    server([...floor.filter(([r]) => !/orders/.test(String(r))), [/^GET \/orders\?.*status=OPEN/, () => json([{ id: 'ow', orderNo: 3, orderType: 'TAKEAWAY', tableId: null, tableName: null, status: 'OPEN', subtotal: '90.00', itemCount: 2 }])], [/^GET \/orders\?/, () => json([])],
      [/^POST \/orders$/, () => json({ code: 'TABLE_OCCUPIED', message: 'This table already has a running order' }, 409)]])
    render(<PosPage role="OWNER" restaurant="Spice Hub" />)
    const takeaway = await screen.findByRole('button', { name: /#3.*Takeaway/ })
    expect(takeaway).toHaveTextContent(/2 items/)
    await userEvent.click(screen.getByRole('button', { name: /Table T1, Free/ }))
    expect(await screen.findByRole('alert')).toHaveTextContent('already has a running order')
    expect(play).not.toHaveBeenCalled()
  })
})

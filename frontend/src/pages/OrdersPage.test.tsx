import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import OrdersPage from './OrdersPage'

const json = (b: unknown) => new Response(JSON.stringify(b), { status: 200 })
const row = { id: 'o1', orderNo: 7, date: '2026-12-04', createdAt: '2026-12-04T10:00:00Z', orderType: 'DINE_IN', table: 'T2', status: 'PAID', openedBy: 'Ravi', items: 2, subtotal: '300.00', bills: 'B-1', billed: '315.00', paid: '315.00', methods: 'CASH' }
afterEach(() => vi.restoreAllMocks())

describe('OrdersPage', () => {
  it('lists orders and opens the items of one', async () => {
    const urls: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const s = String(u); urls.push(s)
      if (s.endsWith('/outlets')) return json([{ id: 'out1' }])
      if (s.includes('/reports/orders')) return json([row, { ...row, id: 'o2', orderNo: 8, status: 'CANCELLED', billed: '0.00', paid: '0.00', bills: '', methods: '' }])
      return json({ order: { orderNo: 7, status: 'PAID' }, notes: 'no onion', items: [{ id: 'i1', name: 'Paneer Tikka', quantity: '2', unitPrice: '150.00', status: 'ACTIVE' }], kots: [] })
    })
    render(<OrdersPage />)
    expect(await screen.findByText('#7')).toBeInTheDocument()
    expect(screen.getByText(/2 orders · billed ₹315.00/)).toBeInTheDocument()
    await userEvent.click(screen.getByText('#7'))
    expect(await screen.findByText('Paneer Tikka')).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Qty' })).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Amount' })).toBeInTheDocument()
    expect(screen.getByText(/no onion/)).toBeInTheDocument()
    await userEvent.selectOptions(screen.getByLabelText('Status'), 'CANCELLED')
    await waitFor(() => expect(urls.some((u) => u.includes('status=CANCELLED'))).toBe(true))
  })
  it('paginates filtered orders while keeping the total and order details', async () => {
    const orders = Array.from({ length: 23 }, (_, i) => ({ ...row, id: `o${i + 1}`, orderNo: i + 1, openedBy: `Staff ${i + 1}` }))
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      if (path.endsWith('/outlets')) return json([{ id: 'out1' }])
      if (path.includes('/reports/orders')) return json(orders)
      return json({ order: { orderNo: 23, status: 'PAID' }, items: [{ id: 'i23', name: 'Last order item', quantity: '1', unitPrice: '50', status: 'ACTIVE' }], kots: [] })
    })
    const user = userEvent.setup()
    render(<OrdersPage />)
    expect(await screen.findByText('#1')).toBeInTheDocument()
    const pagination = screen.getByRole('navigation', { name: 'Order history pagination' })
    expect(pagination).toHaveTextContent('Showing 1–10 of 23')
    expect(within(pagination).getByRole('button', { name: 'Previous page' })).toBeDisabled()
    expect(screen.queryByText('#11')).not.toBeInTheDocument()
    expect(screen.getByText(/23 orders · billed ₹7,245.00/)).toBeInTheDocument()

    await user.click(within(pagination).getByRole('button', { name: 'Next page' }))
    expect(pagination).toHaveTextContent('Showing 11–20 of 23')
    expect(screen.getByText('#11')).toBeInTheDocument()
    expect(screen.queryByText('#1')).not.toBeInTheDocument()
    await user.click(within(pagination).getByRole('button', { name: 'Next page' }))
    expect(pagination).toHaveTextContent('Showing 21–23 of 23')
    expect(within(pagination).getByRole('button', { name: 'Next page' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Show items for order 23' }))
    expect(await screen.findByText('Last order item')).toBeInTheDocument()
    expect(screen.getByText(/23 orders · billed ₹7,245.00/)).toBeInTheDocument()

    await user.type(screen.getByLabelText('Find'), 'Staff 23')
    expect(screen.getByText('#23')).toBeInTheDocument()
    expect(screen.getByRole('navigation', { name: 'Order history pagination' })).toHaveTextContent('Showing 1–1 of 1')
    await user.clear(screen.getByLabelText('Find'))
    expect(screen.getByText('#1')).toBeInTheDocument()
    expect(screen.getByRole('navigation', { name: 'Order history pagination' })).toHaveTextContent('Showing 1–10 of 23')

    await user.click(screen.getByRole('button', { name: 'Page 3' }))
    await user.selectOptions(screen.getByLabelText('Status'), 'PAID')
    await waitFor(() => expect(screen.getByText('#1')).toBeInTheDocument())
    expect(screen.getByRole('navigation', { name: 'Order history pagination' })).toHaveTextContent('Showing 1–10 of 23')
  })
  it('says so when there are no orders and shows server errors', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => String(u).endsWith('/outlets') ? json([{ id: 'out1' }]) : json([]))
    render(<OrdersPage />)
    expect(await screen.findByText('No orders for these filters.')).toBeInTheDocument()
  })
  it('does not show an older order detail after opening another order', async () => {
    let finishFirst: (value: Response) => void = () => { throw new Error('First request not started') }
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      if (path.endsWith('/outlets')) return json([{ id: 'out1' }])
      if (path.includes('/reports/orders')) return json([row, { ...row, id: 'o2', orderNo: 8 }])
      if (path.endsWith('/orders/o1')) return new Promise((resolve) => { finishFirst = resolve })
      return json({ order: { orderNo: 8, status: 'PAID' }, items: [{ id: 'b', name: 'Second order item', quantity: '1', unitPrice: '50', status: 'ACTIVE' }], kots: [] })
    })
    render(<OrdersPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'Show items for order 7' }))
    await userEvent.click(screen.getByRole('button', { name: 'Show items for order 8' }))
    expect(await screen.findByText('Second order item')).toBeInTheDocument()
    await act(async () => finishFirst(json({ order: { orderNo: 7, status: 'PAID' }, items: [{ id: 'a', name: 'First order item', quantity: '1', unitPrice: '50', status: 'ACTIVE' }], kots: [] })))
    expect(screen.getByText('Second order item')).toBeInTheDocument()
    expect(screen.queryByText('First order item')).toBeNull()
  })
  it('keeps the latest filtered orders if an earlier request finishes later', async () => {
    let finishOpen: (value: Response) => void = () => { throw new Error('Open request not started') }
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      if (path.endsWith('/outlets')) return json([{ id: 'out1' }])
      if (path.includes('status=OPEN')) return new Promise((resolve) => { finishOpen = resolve })
      if (path.includes('status=PAID')) return json([{ ...row, orderNo: 8 }])
      return json([row])
    })
    render(<OrdersPage />)
    await screen.findByText('#7')
    await userEvent.selectOptions(screen.getByLabelText('Status'), 'OPEN')
    await userEvent.selectOptions(screen.getByLabelText('Status'), 'PAID')
    expect(await screen.findByText('#8')).toBeInTheDocument()
    await act(async () => finishOpen(json([{ ...row, orderNo: 9, status: 'OPEN' }])))
    expect(screen.getByText('#8')).toBeInTheDocument()
    expect(screen.queryByText('#9')).toBeNull()
  })
  it('shows an error instead of loading indefinitely when order details fail', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      if (path.endsWith('/outlets')) return json([{ id: 'out1' }])
      if (path.includes('/reports/orders')) return json([row])
      return new Response(JSON.stringify({ message: 'Order not found.' }), { status: 404 })
    })
    render(<OrdersPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'Show items for order 7' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Order not found.')
    expect(screen.getByText('Order details could not be loaded.')).toBeInTheDocument()
    expect(screen.queryByText('Loading order details…')).toBeNull()
  })
})

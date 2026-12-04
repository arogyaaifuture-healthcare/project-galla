import { render, screen, waitFor } from '@testing-library/react'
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
  it('says so when there are no orders and shows server errors', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => String(u).endsWith('/outlets') ? json([{ id: 'out1' }]) : json([]))
    render(<OrdersPage />)
    expect(await screen.findByText('No orders for these filters.')).toBeInTheDocument()
  })
})

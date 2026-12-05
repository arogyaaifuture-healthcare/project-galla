import { render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import ReportsPage from './ReportsPage'
import * as lib from '../lib/api'

const daily = {
  date: '2026-12-03', orders: 2, cancelledOrders: 1,
  bills: { count: 3, paidCount: 1, unpaidCount: 1, voidedCount: 1, voidedAmount: '50.00' },
  sales: { subtotal: '366.00', discounts: '35.00', serviceCharge: '0.00', tax: '0.00', roundOff: '0.00', grandTotal: '331.00' },
  collected: '331.00', outstanding: '100.00',
  byPaymentMethod: [{ method: 'CARD', amount: '331.00' }], byOrderType: [{ type: 'DINE_IN', bills: 2, amount: '431.00' }],
  topItems: [{ name: 'Item A', quantity: '4', amount: '400.00' }],
}

describe('ReportsPage', () => {
  it('shows collections per cashier with a total', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve(
      p === '/outlets' ? [{ id: 'o1' }] : p.startsWith('/reports/cashier-payments') ? [{ cashier: 'Asha', method: 'CASH', payments: 2, amount: '200.00' }, { cashier: 'Asha', method: 'UPI', payments: 1, amount: '131.00' }, { cashier: 'Ravi', method: 'CARD', payments: 1, amount: '50.00' }] : p.startsWith('/reports/hourly') ? [] : daily) as never)
    render(<ReportsPage />)
    expect(await screen.findByText('Asha total')).toBeInTheDocument()
    expect(screen.getByText('Asha total').closest('tr')).toHaveTextContent('₹331.00'); expect(screen.getByText('Ravi total').closest('tr')).toHaveTextContent('₹50.00')
  })
  it('shows the day summary, items and hourly sales', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => Promise.resolve(
      p === '/outlets' ? [{ id: 'o1' }] : p.startsWith('/reports/cashier-payments') ? [{ cashier: 'Asha', method: 'CASH', payments: 2, amount: '200.00' }, { cashier: 'Asha', method: 'UPI', payments: 1, amount: '131.00' }] : p.startsWith('/reports/hourly') ? [{ hour: 13, bills: 2, amount: '331.00' }] : daily) as never)
    render(<ReportsPage />)
    expect(await screen.findByText('Item A')).toBeInTheDocument()
    expect(screen.getByText('Card')).toBeInTheDocument()
    expect(screen.getByText('13:00')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Download Daily sales CSV/ })).toBeInTheDocument()
  })
  it('shows the server error', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => (p === '/outlets' ? Promise.resolve([{ id: 'o1' }] as never) : Promise.reject(new lib.ApiError(403, 'FORBIDDEN', 'Not allowed'))))
    render(<ReportsPage />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Not allowed')
  })
})

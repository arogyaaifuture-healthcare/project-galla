import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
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
afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })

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
  it('uses the selected day for hourly sales and single-day CSV exports', async () => {
    const calls: string[] = []
    vi.spyOn(lib, 'api').mockImplementation((p: string) => {
      calls.push(p)
      return Promise.resolve((p === '/outlets' ? [{ id: 'o1' }] : p.startsWith('/reports/hourly') || p.startsWith('/reports/cashier-payments') ? [] : daily) as never)
    })
    const exportReport = vi.spyOn(lib, 'apiBlob').mockResolvedValue(new Blob(['report']))
    vi.stubGlobal('URL', { createObjectURL: () => 'blob:report', revokeObjectURL: () => {} })
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    render(<ReportsPage />)
    await screen.findByText('Item A')
    fireEvent.change(screen.getByLabelText('Day'), { target: { value: '2026-01-15' } })
    await waitFor(() => expect(calls).toContain('/reports/hourly?outletId=o1&date=2026-01-15'))
    await userEvent.click(await screen.findByRole('button', { name: 'Download Daily sales CSV' }))
    await userEvent.click(screen.getByRole('button', { name: 'Download Hourly CSV' }))
    expect(exportReport).toHaveBeenCalledWith(expect.stringContaining('/reports/daily-sales/export?format=csv&outletId=o1&date=2026-01-15'))
    expect(exportReport).toHaveBeenCalledWith(expect.stringContaining('/reports/hourly/export?format=csv&outletId=o1&date=2026-01-15'))
  })
  it('keeps the most recently selected report when an older request finishes later', async () => {
    let finishOld: (value: typeof daily) => void = () => { throw new Error('Older request not started') }
    vi.spyOn(lib, 'api').mockImplementation((p: string) => {
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      if (p.startsWith('/reports/hourly') || p.startsWith('/reports/cashier-payments')) return Promise.resolve([] as never)
      if (p.includes('date=2026-01-14')) return new Promise((resolve) => { finishOld = resolve as (value: typeof daily) => void })
      if (p.includes('date=2026-01-15')) return Promise.resolve({ ...daily, orders: 15 } as never)
      return Promise.resolve(daily as never)
    })
    render(<ReportsPage />)
    await screen.findByText('Item A')
    fireEvent.change(screen.getByLabelText('Day'), { target: { value: '2026-01-14' } })
    fireEvent.change(screen.getByLabelText('Day'), { target: { value: '2026-01-15' } })
    expect(await screen.findByText('15')).toBeInTheDocument()
    await act(async () => finishOld({ ...daily, orders: 14 }))
    expect(screen.getByText('15')).toBeInTheDocument()
    expect(screen.queryByText('14')).toBeNull()
  })
})

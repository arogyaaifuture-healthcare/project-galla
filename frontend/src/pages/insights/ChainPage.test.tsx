import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import ChainPage from './ChainPage'

const api = vi.fn()
vi.mock('../../lib/api', async (orig) => ({ ...(await orig<typeof import('../../lib/api')>()), api: (...a: unknown[]) => api(...a) }))
const data = { from: '2026-12-23', to: '2026-12-23', outlets: 2, orders: 5, bills: 4, sales: '1500.00', collected: '1200.00', byOutlet: [
  { outletId: 'o1', name: 'Indiranagar', orders: 3, cancelledOrders: 0, bills: 3, unpaidBills: 1, voidedBills: 0, sales: '1000.00', collected: '700.00' },
  { outletId: 'o2', name: 'Koramangala', orders: 2, cancelledOrders: 1, bills: 1, unpaidBills: 0, voidedBills: 0, sales: '500.00', collected: '500.00' }] }

describe('ChainPage', () => {
  beforeEach(() => { api.mockReset(); api.mockResolvedValue(data) })
  it('shows the total and every outlet with its share', async () => {
    render(<ChainPage />)
    expect(await screen.findByRole('cell', { name: 'Indiranagar' })).toBeInTheDocument(); expect(screen.getByRole('cell', { name: 'Koramangala' })).toBeInTheDocument()
    expect(screen.getByText('67%')).toBeInTheDocument(); expect(screen.getByText('33%')).toBeInTheDocument()
    expect(api).toHaveBeenCalledWith(expect.stringMatching(/^\/reports\/outlets-overview\?from=\d{4}-\d\d-\d\d&to=\d{4}-\d\d-\d\d$/))
  })
  it('asks again for a preset range and shows a server error', async () => {
    render(<ChainPage />); await screen.findByRole('cell', { name: 'Indiranagar' })
    await userEvent.click(screen.getByRole('button', { name: 'Last 7 days' }))
    expect(api).toHaveBeenCalledTimes(2)
    const { ApiError } = await import('../../lib/api')
    api.mockRejectedValueOnce(new ApiError(422, 'BAD_RANGE', 'The end date is before the start date'))
    await userEvent.click(screen.getByRole('button', { name: 'Yesterday' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('end date is before')
  })
  it('shows one outlet when picked from the dropdown and finds outlets by name', async () => {
    render(<ChainPage />); await screen.findByRole('cell', { name: 'Indiranagar' })
    await userEvent.selectOptions(screen.getByLabelText('Outlet'), 'o2')
    expect(screen.queryByRole('cell', { name: 'Indiranagar' })).toBeNull(); expect(screen.getByRole('cell', { name: 'Koramangala' })).toBeInTheDocument()
    expect(screen.getByText('Unpaid bills', { selector: 'span' })).toBeInTheDocument()
    await userEvent.selectOptions(screen.getByLabelText('Outlet'), 'ALL'); expect(screen.getByRole('cell', { name: 'Indiranagar' })).toBeInTheDocument()
  })
  it('offers a name search once there are many outlets', async () => {
    const many = { ...data, byOutlet: Array.from({ length: 7 }, (_, i) => ({ ...data.byOutlet[0], outletId: 'x' + i, name: 'Outlet ' + i })) }
    api.mockResolvedValue(many); render(<ChainPage />)
    await userEvent.type(await screen.findByLabelText('Find an outlet'), 'outlet 3')
    expect(screen.getByRole('cell', { name: 'Outlet 3' })).toBeInTheDocument(); expect(screen.queryByRole('cell', { name: 'Outlet 4' })).toBeNull()
  })
})

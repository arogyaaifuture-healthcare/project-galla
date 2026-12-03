import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import DayClosePage from './DayClosePage'
import * as lib from '../lib/api'

const open = (over: object = {}) => ({ outletId: 'o1', businessDate: '2026-12-04', status: 'OPEN', closingId: null, openingCash: '2000.00', expectedCash: '2500.00', reopenCount: 0,
  readiness: { openOrders: 0, unpaidBills: 0, openShifts: 0 }, ...over })
const closed = { id: 'c1', businessDate: '2026-12-03', status: 'CLOSED', openingCash: '2000.00', expectedCash: '2500.00', countedCash: '2495.00', cashVariance: '-5.00', reopenCount: 0, emailQueued: true, summary: { sales: { grandTotal: '500.00' } } }

function mock(current: object, calls: string[] = [], recent: unknown[] = []) {
  return vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    calls.push((init?.method ?? 'GET') + ' ' + p + (init?.body ? ' ' + init.body : ''))
    if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
    if (p.startsWith('/day-closing/current')) return Promise.resolve(current as never)
    if (p.startsWith('/day-closing/recent')) return Promise.resolve(recent as never)
    return Promise.resolve({} as never)
  })
}
afterEach(() => vi.restoreAllMocks())

describe('DayClosePage', () => {
  it('shows the checks and the live cash difference, then closes the day', async () => {
    const calls: string[] = []; mock(open(), calls)
    render(<DayClosePage isOwner />)
    expect(await screen.findByText('No open orders.')).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText(/Counted cash/), '2495')
    expect(screen.getByText(/short/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /Close day & email summary/ }))
    await waitFor(() => expect(calls.some((c) => c.startsWith('POST /day-closing/close') && c.includes('"countedCash":"2495"') && c.includes('"businessDate":"2026-12-04"'))).toBe(true))
    expect(await screen.findByText(/Day closed/)).toBeInTheDocument()
  })

  it('blocks closing while orders are open, and only the owner can close anyway', async () => {
    mock(open({ readiness: { openOrders: 2, unpaidBills: 1, openShifts: 0 } }))
    const { unmount } = render(<DayClosePage isOwner={false} />)
    expect(await screen.findByText(/2 orders are still open/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Close day & email summary/ })).toBeDisabled()
    expect(screen.queryByLabelText(/Close anyway/)).toBeNull()
    unmount()
    render(<DayClosePage isOwner />)
    await userEvent.click(await screen.findByLabelText(/Close anyway/))
    await userEvent.type(screen.getByLabelText(/Counted cash/), '2500')
    expect(screen.getByRole('button', { name: /Close day & email summary/ })).toBeEnabled()
  })

  it('blocks closing while a cashier shift is open', async () => {
    mock(open({ readiness: { openOrders: 0, unpaidBills: 0, openShifts: 1 } }))
    render(<DayClosePage isOwner />)
    expect(await screen.findByText(/1 cashier shift is still open/)).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText(/Counted cash/), '2500')
    expect(screen.getByRole('button', { name: /Close day & email summary/ })).toBeDisabled()
  })

  it('shows a closed day with resend and, for the owner, reopen', async () => {
    const calls: string[] = []; mock(open({ status: 'CLOSED', closingId: 'c1' }), calls, [closed])
    vi.spyOn(window, 'prompt').mockReturnValue('Missed a bill')
    render(<DayClosePage isOwner />)
    expect(await screen.findByText(/This day is closed/)).toBeInTheDocument()
    expect(screen.getByText('₹500.00')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Resend summary email' }))
    await waitFor(() => expect(calls).toContain('POST /day-closing/c1/resend-email'))
    await userEvent.click(screen.getByRole('button', { name: 'Reopen this day' }))
    await waitFor(() => expect(calls.some((c) => c.startsWith('POST /day-closing/c1/reopen') && c.includes('Missed a bill'))).toBe(true))
  })

  it('a manager cannot reopen', async () => {
    mock(open({ status: 'CLOSED', closingId: 'c1' }), [], [closed])
    render(<DayClosePage isOwner={false} />)
    expect(await screen.findByRole('button', { name: 'Resend summary email' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reopen this day' })).toBeNull()
  })

  it('shows the server message when closing fails', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      if (p.startsWith('/day-closing/current')) return Promise.resolve(open() as never)
      if (p.startsWith('/day-closing/recent')) return Promise.resolve([] as never)
      if (init?.method === 'POST') return Promise.reject(new lib.ApiError(409, 'OPEN_ORDERS', '1 order is still open.'))
      return Promise.resolve({} as never)
    })
    render(<DayClosePage isOwner />)
    await userEvent.type(await screen.findByLabelText(/Counted cash/), '100')
    await userEvent.click(screen.getByRole('button', { name: /Close day & email summary/ }))
    expect(await screen.findByRole('alert')).toHaveTextContent('1 order is still open.')
  })
})

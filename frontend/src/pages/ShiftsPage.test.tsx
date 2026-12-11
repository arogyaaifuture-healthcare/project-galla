import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ShiftsPage from './ShiftsPage'
import * as lib from '../lib/api'

const totals = (over: object = {}) => ({ openingFloat: '2000.00', cashPayments: '340.00', cashTips: '0.00', cashSettlements: '0.00', payIns: '0.00', cashRefunds: '0.00', payOuts: '0.00', drops: '0.00', ...over })
const shift = (over: object = {}) => ({ id: 's1', cashierId: 'u1', cashierName: 'Asha', status: 'OPEN', openedAt: '2026-12-11T10:00:00Z', openingFloat: '2000.00', totals: totals(), byMethod: [{ method: 'CASH', count: 1, amount: '340.00' }], movements: [], ...over })
afterEach(() => vi.restoreAllMocks())

function mock(routes: Record<string, unknown | ((init?: RequestInit) => unknown)>, calls: string[] = []) {
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    calls.push((init?.method ?? 'GET') + ' ' + p + (init?.body ? ' ' + init.body : ''))
    const key = Object.keys(routes).find((k) => p.startsWith(k))
    if (!key) return Promise.reject(new lib.ApiError(404, 'NOT_FOUND', 'no route ' + p))
    const v = routes[key]; const out = typeof v === 'function' ? (v as (i?: RequestInit) => unknown)(init) : v
    return out instanceof Error ? Promise.reject(out) : Promise.resolve(out as never)
  })
  return calls
}

describe('ShiftsPage', () => {
  it('with no shift it offers to open one and sends the opening cash', async () => {
    let opened = false
    const calls = mock({ '/outlets': [{ id: 'o1' }], '/shifts/current': () => (opened ? shift() : undefined), '/shifts?': [], '/shifts': () => { opened = true; return shift() } })
    render(<ShiftsPage userId="u1" canSeeAll={false} />)
    await userEvent.type(await screen.findByLabelText(/Cash in the drawer now/), '2000')
    await userEvent.click(screen.getByRole('button', { name: 'Open shift' }))
    await waitFor(() => expect(calls).toContain('POST /shifts {"outletId":"o1","openingFloat":"2000"}'))
    expect(await screen.findByRole('article', { name: /Shift of Asha/ })).toBeInTheDocument()
  })

  it('shows the live shift without an expected figure for the cashier and records cash out', async () => {
    const calls = mock({ '/outlets': [{ id: 'o1' }], '/shifts/current': shift(), '/shifts?': [], '/shifts/s1/movements': {}, '/shifts/s1': shift(), '/reason-codes': [{ code: 'PETTY_CASH', label: 'Petty cash', active: true }] })
    render(<ShiftsPage userId="u1" canSeeAll={false} />)
    expect(await screen.findByText('Cash payments')).toBeInTheDocument()
    expect(screen.queryByText('Should be in the drawer')).not.toBeInTheDocument()
    await userEvent.type(screen.getByLabelText(/Amount/), '100')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(calls.find((c) => c.startsWith('POST /shifts/s1/movements'))).toContain('"kind":"PAY_OUT","amount":"100","reasonCode":"PETTY_CASH"'))
  })

  it('asks for a note when the count is different, then shows the difference after closing', async () => {
    let n = 0
    const calls = mock({ '/outlets': [{ id: 'o1' }], '/shifts/current': () => (n >= 2 ? undefined : shift()), '/shifts?': [], '/reason-codes': [],
      '/shifts/s1/close': () => (++n === 1 ? new lib.ApiError(422, 'SHIFT_NOTE_REQUIRED', 'The count is short by 10.00. Write a short note saying why.') : {}),
      '/shifts/s1': shift({ status: 'CLOSED', closedAt: '2026-12-11T18:00:00Z', countedCash: '2330.00', expectedCash: '2340.00', variance: '-10.00', note: 'wrong change' }) })
    render(<ShiftsPage userId="u1" canSeeAll={false} />)
    await userEvent.type(await screen.findByLabelText(/Cash counted/), '2330')
    await userEvent.click(screen.getByRole('button', { name: 'Close shift' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('short by 10.00')
    await userEvent.type(screen.getByLabelText(/Why is the count different/), 'wrong change')
    await userEvent.click(screen.getByRole('button', { name: 'Close shift' }))
    expect(await screen.findByRole('status')).toHaveTextContent('Counted ₹2,330.00. Short by ₹10.00.')
    expect(calls.filter((c) => c.startsWith('POST /shifts/s1/close'))[1]).toContain('"note":"wrong change"')
  })

  it("a manager sees the expected figure and everyone's shifts", async () => {
    mock({ '/outlets': [{ id: 'o1' }], '/shifts/current': undefined, '/shifts?': [{ id: 's9', cashierName: 'Ravi', status: 'CLOSED', openedAt: '2026-12-11T08:00:00Z', closedAt: '2026-12-11T16:00:00Z', openingFloat: '500.00', variance: '0.00', countedCash: '900.00', expectedCash: '900.00' }],
      '/shifts/s9': shift({ id: 's9', cashierId: 'u9', cashierName: 'Ravi', status: 'CLOSED', closedAt: '2026-12-11T16:00:00Z', countedCash: '900.00', expectedCash: '900.00', variance: '0.00' }) })
    render(<ShiftsPage userId="m1" canSeeAll />)
    expect(await screen.findByText("Today's shifts")).toBeInTheDocument()
    expect(screen.getByText('No difference')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Details' }))
    expect(await screen.findByText('Should be in the drawer')).toBeInTheDocument()
  })
})

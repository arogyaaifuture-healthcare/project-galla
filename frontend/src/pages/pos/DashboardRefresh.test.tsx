import { act, render, screen, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PosPage from './PosPage'

afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks() })
const json = (b: unknown) => new Response(JSON.stringify(b), { status: 200 })
const sales = (total: string) => ({ date: '2027-01-02', sales: { grandTotal: total }, bills: { count: 1, paidCount: 1, unpaidCount: 0, voidedCount: 0 }, collected: total, outstanding: '0.00', byPaymentMethod: [], byOrderType: [], topItems: [{ name: 'Naan', quantity: '2', amount: '80.00' }] })

describe('Dashboard refresh', () => {
  it('keeps today\'s sales on screen while the numbers refresh in the background', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    let n = 0; let release: (r: Response) => void = () => {}
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const p = String(u).replace(/^.*\/api\/v1/, '')
      if (p.startsWith('/reports/daily-sales')) { n++; return n === 1 ? json(sales('100.00')) : new Promise<Response>((r) => { release = r }) }
      if (p.startsWith('/outlets/')) return json({ id: 'o1', name: 'Main' })
      if (p.startsWith('/outlets')) return json([{ id: 'o1', name: 'Main' }])
      if (p.startsWith('/kitchen/board')) return json({ serverTime: new Date().toISOString(), stations: [] })
      return json([])
    })
    render(<PosPage role="OWNER" restaurant="Main" />)
    await screen.findByText('Business date 2027-01-02')
    expect(within(screen.getByLabelText("Today's sales")).getByText('₹100.00')).toBeInTheDocument()
    await act(async () => { await vi.advanceTimersByTimeAsync(61000) })
    expect(n).toBeGreaterThanOrEqual(2)
    expect(within(screen.getByLabelText("Today's sales")).getByText('₹100.00')).toBeInTheDocument()     // still there while the refresh is in flight
    expect(screen.queryByText('Loading sales insights…')).toBeNull()
    await act(async () => { release(json(sales('180.00'))) })
    expect(await within(screen.getByLabelText("Today's sales")).findByText('₹180.00')).toBeInTheDocument()
  })
})

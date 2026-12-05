import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import DayClosedBanner from './DayClosedBanner'

const json = (b: unknown) => new Response(JSON.stringify(b), { status: 200 })
afterEach(() => vi.restoreAllMocks())
const mock = (status: string) => vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => String(u).endsWith('/outlets') ? json([{ id: 'o1' }]) : json({ status, businessDate: '2026-12-04' }))

describe('DayClosedBanner', () => {
  it('warns when the day is closed and lets the owner jump to Day close', async () => {
    mock('CLOSED'); const go = vi.fn()
    render(<DayClosedBanner page="pos" canReopen goDayClose={go} />)
    expect(await screen.findByText(/business day 2026-12-04 is closed/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Open Day close' })); expect(go).toHaveBeenCalled()
  })
  it('tells a cashier to ask the owner', async () => {
    mock('CLOSED'); render(<DayClosedBanner page="pos" canReopen={false} goDayClose={() => {}} />)
    expect(await screen.findByText(/Ask the owner to reopen the day/)).toBeInTheDocument()
  })
  it('stays silent when the day is open or the check fails', async () => {
    mock('OPEN'); const { container, rerender } = render(<DayClosedBanner page="pos" canReopen goDayClose={() => {}} />)
    await waitFor(() => expect(globalThis.fetch).toHaveBeenCalled()); expect(container).toBeEmptyDOMElement()
    vi.restoreAllMocks(); vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('down'))
    rerender(<DayClosedBanner page="menu" canReopen goDayClose={() => {}} />); await waitFor(() => expect(globalThis.fetch).toHaveBeenCalled()); expect(container).toBeEmptyDOMElement()
  })
})

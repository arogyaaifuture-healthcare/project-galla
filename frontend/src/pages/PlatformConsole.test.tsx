import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PlatformConsole from './PlatformConsole'

afterEach(() => vi.restoreAllMocks())
describe('PlatformConsole', () => {
  it('lists waiting payments and confirms one only after the admin agrees', async () => {
    const claim = { id: 'c1', status: 'PENDING', utr: '412345678901', createdAt: '2026-11-28T05:00:00Z', restaurant: 'Spice Hub', invoiceNumber: 'GL-INV-000001', amount: '500.00', cycle: 'MONTHLY' }
    let confirmed = false
    const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => {
      if (String(url).endsWith('/confirm')) { confirmed = true; return new Response('', { status: 200 }) }
      return new Response(JSON.stringify(confirmed ? [] : [claim]), { status: 200 })
    })
    vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    render(<PlatformConsole onLogout={() => {}} />)
    expect(await screen.findByText('Spice Hub')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Confirm' }))   // admin says no
    expect(confirmed).toBe(false)
    await userEvent.click(screen.getByRole('button', { name: 'Confirm' }))   // admin says yes
    await waitFor(() => expect(confirmed).toBe(true))
    expect(await screen.findByText('No payments waiting.')).toBeInTheDocument()
    expect(spy).toHaveBeenCalled()
  })

  it('keeps overview data visible while refreshing after switching tabs', async () => {
    const dashboard = {
      restaurantsByStatus: { TRIALING: 1 }, suspendedByAdmin: 0, pendingApproval: 0,
      pendingPayments: 0, collectedThisMonth: '0',
    }
    let dashboardCalls = 0
    let resolveRefresh: ((response: Response) => void) | undefined
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input)
      if (url.endsWith('/platform/me')) return new Response(JSON.stringify({ role: 'SUPER_ADMIN' }), { status: 200 })
      if (url.endsWith('/platform/claims?status=PENDING')) return new Response('[]', { status: 200 })
      if (url.endsWith('/platform/dashboard')) {
        dashboardCalls += 1
        if (dashboardCalls === 2) return new Promise<Response>((resolve) => { resolveRefresh = resolve })
        return new Response(JSON.stringify(dashboard), { status: 200 })
      }
      return new Response('[]', { status: 200 })
    })
    render(<PlatformConsole onLogout={() => {}} />)
    await screen.findByText('No payments waiting.')
    await userEvent.click(screen.getByRole('button', { name: 'Overview' }))
    expect(await screen.findByText('On free trial')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Payments' }))
    await userEvent.click(screen.getByRole('button', { name: 'Overview' }))

    expect(screen.getByText('On free trial')).toBeInTheDocument()
    expect(screen.queryByText('Loading…')).not.toBeInTheDocument()
    expect(dashboardCalls).toBe(2)
    resolveRefresh?.(new Response(JSON.stringify(dashboard), { status: 200 }))
  })
})

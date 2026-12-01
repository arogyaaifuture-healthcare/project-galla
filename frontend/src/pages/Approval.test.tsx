import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import Login from '../ui/Login'
import PlatformConsole from './PlatformConsole'
import SubscriptionPage from './SubscriptionPage'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })

describe('registration waits for approval', () => {
  it('shows a "request received" message instead of signing in', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ status: 'PENDING_APPROVAL', message: 'Thank you. We will email a@b.io as soon as your account is approved.' }, 202))
    const onSession = vi.fn(); render(<Login onSession={onSession} />)
    await userEvent.click(screen.getByRole('button', { name: /create an account/i }))
    await userEvent.type(screen.getByLabelText('Restaurant name'), 'Spice'); await userEvent.type(screen.getByLabelText('Your name'), 'Om')
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.io'); await userEvent.type(screen.getByLabelText('Password'), 'longenough-1')
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByText(/as soon as your account is approved/)).toBeInTheDocument()
    expect(onSession).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Back to sign in' }))
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeInTheDocument()
  })
  it('tells a pending restaurant why sign-in is refused', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ code: 'ACCOUNT_PENDING_APPROVAL', message: 'Your restaurant request is waiting for approval.', details: [] }, 403))
    render(<Login onSession={() => {}} />)
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.io'); await userEvent.type(screen.getByLabelText('Password'), 'longenough-1')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('waiting for approval')
  })
})

describe('super admin decides on requests', () => {
  const pending = { tenantId: 't1', tenantStatus: 'PENDING_APPROVAL', name: 'Spice Hub', email: 'o@spice.io', plan: null, trialEndsAt: null, periodEnd: null }
  function setup() {
    const calls: { url: string; body: unknown }[] = []; let handled = false
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      const u = String(url)
      if (init?.method === 'POST') { calls.push({ url: u, body: JSON.parse(String(init.body)) }); handled = true; return new Response('', { status: 200 }) }
      if (u.includes('/platform/tenants')) return json(handled ? [] : [pending])
      if (u.includes('/platform/me')) return json({ role: 'SUPER_ADMIN' })
      if (u.includes('/platform/dashboard')) return json({ restaurantsByStatus: {}, suspendedByAdmin: 0, pendingApproval: 2, pendingPayments: 0, collectedThisMonth: '0' })
      return json([])
    })
    return calls
  }
  it('approves with the free trial by default', async () => {
    const calls = setup(); render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Overview' }))
    expect(await screen.findByText(/restaurants are waiting for your approval/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Restaurants' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Approve Spice Hub' }))
    expect(screen.getByRole('checkbox', { name: /Give the free trial/ })).toBeChecked()
    await userEvent.click(screen.getByRole('button', { name: 'Approve and email them' }))
    await waitFor(() => expect(calls).toHaveLength(1))
    expect(calls[0].url).toContain('/platform/tenants/t1/approve'); expect(calls[0].body).toMatchObject({ startTrial: true })
  })
  it('approves without a trial when the box is cleared', async () => {
    const calls = setup(); render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Restaurants' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Approve Spice Hub' }))
    await userEvent.click(screen.getByRole('checkbox', { name: /Give the free trial/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Approve and email them' }))
    await waitFor(() => expect(calls).toHaveLength(1))
    expect(calls[0].body).toMatchObject({ startTrial: false })
  })
  it('rejects only with a reason', async () => {
    const calls = setup(); render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Restaurants' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Reject Spice Hub' }))
    await userEvent.type(screen.getByLabelText(/Reason/), 'Could not verify the restaurant')
    await userEvent.click(screen.getByRole('button', { name: 'Reject and email them' }))
    await waitFor(() => expect(calls).toHaveLength(1))
    expect(calls[0].url).toContain('/platform/tenants/t1/reject'); expect(calls[0].body).toEqual({ reason: 'Could not verify the restaurant' })
  })
})

describe('subscription periods', () => {
  it('offers monthly, quarterly and yearly and asks for the one chosen', async () => {
    const sub = { status: 'SUSPENDED', planName: 'Standard', cycle: 'MONTHLY', trialEndsAt: null, periodEnd: null, daysLeft: 0, pricingSet: true, priceMonthly: '1000.00', priceQuarterly: '2500.00', priceYearly: '4999.00', currency: 'INR', accessMode: 'LOCKED', upiConfigured: true, openInvoice: null, pendingClaim: null, cancelAtPeriodEnd: false, pendingPlanName: null }
    let asked: unknown = null
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      const u = String(url)
      if (init?.method === 'POST' && u.endsWith('/subscription/invoices')) { asked = JSON.parse(String(init.body)); return json({ id: 'i1', number: 'GL-INV-000001', amount: '2625.00', currency: 'INR', cycle: 'QUARTERLY', periodStart: '2026-12-01T00:00:00Z', periodEnd: '2027-03-01T00:00:00Z', status: 'DUE', upiUri: null }) }
      if (u.endsWith('/subscription')) return json(sub)
      return json([])
    })
    render(<SubscriptionPage isOwner />)
    await userEvent.click(await screen.findByRole('radio', { name: /Quarterly/ }))
    expect(screen.getByRole('radio', { name: /Monthly/ })).toHaveAttribute('aria-checked', 'false')
    await userEvent.click(screen.getByRole('button', { name: 'Pay now' }))
    await waitFor(() => expect(asked).toEqual({ cycle: 'QUARTERLY' }))
  })
})

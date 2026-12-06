import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor, cleanup, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import PlatformConsole from './PlatformConsole'
import HelpPage from './HelpPage'
import FeedbackPrompt from './FeedbackPrompt'
import ChangePassword, { AccountPassword } from './ChangePassword'
import Invoices from './platform/Invoices'
import Tickets from './platform/Tickets'
import Onboard from './platform/Onboard'
import Feedback from './platform/Feedback'

const ok = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { 'Content-Type': 'application/json' } })
type Call = { method: string; url: string; body?: unknown; headers: Record<string, string> }
function mock(handler: (c: Call) => Response | undefined) {
  const calls: Call[] = []
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
    const c: Call = { method: init?.method ?? 'GET', url: String(u), body: init?.body ? JSON.parse(String(init.body)) : undefined, headers: (init?.headers ?? {}) as Record<string, string> }
    calls.push(c); return handler(c) ?? ok([])
  })
  return calls
}
beforeEach(() => { try { localStorage.clear() } catch { /* ignore */ } })
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('forced password change', () => {
  it('rejects mismatching passwords without calling the server', async () => {
    const calls = mock(() => ok({}))
    render(<ChangePassword onDone={() => {}} onLogout={() => {}} />)
    await userEvent.type(screen.getByLabelText('Temporary password'), 'temp-password-1'); await userEvent.type(screen.getByLabelText(/^New password/), 'brand-new-password-1'); await userEvent.type(screen.getByLabelText('Repeat new password'), 'different-password-1')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('do not match'); expect(calls).toHaveLength(0)
  })

  describe('account password change', () => {
    it('preserves entered values on mismatch and on a server rejection', async () => {
      const calls = mock(() => ok({ code: 'INVALID_CURRENT_PASSWORD', message: 'Your current password is not correct' }, 422))
      render(<AccountPassword onDone={() => {}} />)
      await userEvent.type(screen.getByLabelText('Current password'), 'wrong-password')
      await userEvent.type(screen.getByLabelText(/^New password/), 'new-password')
      await userEvent.type(screen.getByLabelText('Repeat new password'), 'other-password')
      await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
      expect(screen.getByRole('alert')).toHaveTextContent('do not match')
      expect(calls).toHaveLength(0)
      await userEvent.clear(screen.getByLabelText('Repeat new password'))
      await userEvent.type(screen.getByLabelText('Repeat new password'), 'new-password')
      await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
      expect(await screen.findByRole('alert')).toHaveTextContent('Your current password is not correct')
      expect(screen.getByLabelText(/^New password/)).toHaveValue('new-password')
      expect(calls).toHaveLength(1)
    })
    it('clears the form and applies the returned session after a successful change', async () => {
      const session = { accessToken: 'new-token', expiresInSeconds: 900, user: { id: 'u', tenantId: 't', name: 'A', email: 'a@x.io', role: 'CASHIER', mustChangePassword: false } }
      const done = vi.fn()
      const calls = mock(() => ok(session))
      render(<AccountPassword onDone={done} />)
      await userEvent.type(screen.getByLabelText('Current password'), 'old-password')
      await userEvent.type(screen.getByLabelText(/^New password/), 'abcdefghij')
      await userEvent.type(screen.getByLabelText('Repeat new password'), 'abcdefghij')
      await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
      expect(await screen.findByRole('status')).toHaveTextContent('password has been changed')
      expect(done).toHaveBeenCalledWith(session)
      expect(calls[0].body).toEqual({ currentPassword: 'old-password', newPassword: 'abcdefghij' })
      expect(screen.getByLabelText('Current password')).toHaveValue('')
      expect(screen.getByLabelText(/^New password/)).toHaveValue('')
      expect(screen.getByLabelText('Repeat new password')).toHaveValue('')
    })
  })
  it('sends the passwords and hands over the new session', async () => {
    const done = vi.fn()
    const calls = mock(() => ok({ accessToken: 'tok', expiresInSeconds: 900, user: { id: 'u', tenantId: 't', name: 'A', email: 'a@x.io', role: 'OWNER', mustChangePassword: false } }))
    render(<ChangePassword onDone={done} onLogout={() => {}} />)
    await userEvent.type(screen.getByLabelText('Temporary password'), 'temp-password-1'); await userEvent.type(screen.getByLabelText(/^New password/), 'brand-new-password-1'); await userEvent.type(screen.getByLabelText('Repeat new password'), 'brand-new-password-1')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    await waitFor(() => expect(done).toHaveBeenCalled())
    expect(calls[0].url).toContain('/auth/change-password'); expect(calls[0].body).toEqual({ currentPassword: 'temp-password-1', newPassword: 'brand-new-password-1' })
    expect(done.mock.calls[0][0].user.mustChangePassword).toBe(false)
  })
  it('shows the server message when the current password is wrong', async () => {
    mock(() => ok({ code: 'INVALID_CREDENTIALS', detail: 'Current password is wrong' }, 401))
    render(<ChangePassword onDone={() => {}} onLogout={() => {}} />)
    await userEvent.type(screen.getByLabelText('Temporary password'), 'x'); await userEvent.type(screen.getByLabelText(/^New password/), 'brand-new-password-1'); await userEvent.type(screen.getByLabelText('Repeat new password'), 'brand-new-password-1')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Current password is wrong')
  })
})

describe('restaurant help page', () => {
  const ticket = { id: 'k1', number: 'T-0001', subject: 'Printer off', category: 'PRINTING', priority: 'HIGH', status: 'WAITING_CUSTOMER', description: 'It is dead', createdAt: '2026-11-29T05:00:00Z', updatedAt: '2026-11-29T06:00:00Z' }
  it('raises a ticket and lists it', async () => {
    const calls = mock((c) => (c.method === 'GET' && c.url.endsWith('/tickets') ? ok([ticket]) : c.method === 'POST' ? ok(ticket, 201) : undefined))
    render(<HelpPage />)
    expect(await screen.findByText('T-0001')).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Subject'), 'Cannot print'); await userEvent.type(screen.getByLabelText('What happened?'), 'Nothing comes out')
    await userEvent.click(screen.getByRole('button', { name: 'Send to Galla support' }))
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.url.endsWith('/tickets'))).toBe(true))
    expect(calls.find((c) => c.method === 'POST')!.body).toMatchObject({ subject: 'Cannot print', category: 'GENERAL', priority: 'NORMAL', description: 'Nothing comes out' })
  })
  it('opens a ticket, shows support replies, sends a reply and closes it', async () => {
    const calls = mock((c) => {
      if (c.url.endsWith('/tickets')) return ok([ticket])
      if (c.method === 'GET' && c.url.endsWith('/tickets/k1')) return ok({ ticket, messages: [{ id: 'm1', authorType: 'PLATFORM_USER', authorName: 'Ravi', body: 'Try restarting', internal: false, createdAt: '2026-11-29T06:00:00Z' }] })
      return undefined
    })
    render(<HelpPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'Open' }))
    expect(await screen.findByText('Try restarting')).toBeInTheDocument(); expect(screen.getByText('Galla support')).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Your reply'), 'Done, thanks'); await userEvent.click(screen.getByRole('button', { name: 'Send reply' }))
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/tickets/k1/messages'))).toBe(true))
    await userEvent.click(screen.getByRole('button', { name: 'Close this ticket' }))
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/tickets/k1/close'))).toBe(true))
  })
})

describe('feedback prompt', () => {
  it('stays hidden when the server says not yet', async () => { mock(() => ok({ show: false, context: 'MANUAL' })); render(<FeedbackPrompt />); await waitFor(() => expect(globalThis.fetch).toHaveBeenCalled()); expect(screen.queryByRole('dialog')).toBeNull() })
  it('requires a rating, then submits it', async () => {
    const calls = mock((c) => (c.url.endsWith('/feedback/prompt') ? ok({ show: true, context: 'TRIAL_ENDING' }) : ok({}, 201)))
    render(<FeedbackPrompt />)
    await userEvent.click(await screen.findByRole('button', { name: 'Send feedback' }))
    expect(screen.getByRole('alert')).toHaveTextContent('choose a rating')
    await userEvent.click(screen.getByRole('radio', { name: '4 out of 5' })); await userEvent.click(screen.getByRole('button', { name: 'Send feedback' }))
    expect(await screen.findByText(/Thank you/)).toBeInTheDocument()
    expect(calls.find((c) => c.method === 'POST')!.body).toMatchObject({ rating: 4, category: 'GENERAL', context: 'TRIAL_ENDING' })
  })
  it('"Not now" hides it and remembers for the next visit (3-day snooze)', async () => {
    mock(() => ok({ show: true, context: 'MANUAL' }))
    const { unmount } = render(<FeedbackPrompt />)
    await userEvent.click(await screen.findByRole('button', { name: 'Not now' }))
    expect(screen.queryByRole('dialog')).toBeNull()
    const until = Number(localStorage.getItem('galla_feedback_snooze_until')); expect(until - Date.now()).toBeGreaterThan(2.9 * 86400000)
    unmount(); const spy = vi.mocked(globalThis.fetch); spy.mockClear(); render(<FeedbackPrompt />)
    expect(spy).not.toHaveBeenCalled(); expect(screen.queryByRole('dialog')).toBeNull()
  })
})

describe('platform invoices', () => {
  const inv = { id: 'i1', number: 'INV-001', tenantId: 't1', restaurant: 'Spice Hub', planName: 'Standard', cycle: 'MONTHLY', status: 'DUE', total: '1500.00', dueAt: '2026-12-01T00:00:00Z', periodStart: '2026-11-01T00:00:00Z', periodEnd: '2026-12-01T00:00:00Z' }
  it('records a payment with an Idempotency-Key and the full invoice amount', async () => {
    const calls = mock((c) => (c.method === 'GET' ? ok([inv]) : ok({}, 201)))
    render(<Invoices />)
    await userEvent.click(await screen.findByRole('button', { name: 'Record payment' }))
    await userEvent.type(screen.getByLabelText(/^Reference/), 'UTR123456789')
    await userEvent.click(within(screen.getByRole('form', { name: 'Record a payment' })).getByRole('button', { name: 'Record payment' }))
    await waitFor(() => expect(calls.some((c) => c.method === 'POST')).toBe(true))
    const post = calls.find((c) => c.method === 'POST')!
    expect(post.url).toContain('/platform/invoices/i1/payments'); expect(post.headers['Idempotency-Key']).toMatch(/.{8,}/)
    expect(post.body).toMatchObject({ amount: '1500.00', method: 'BANK_TRANSFER', reference: 'UTR123456789' })
  })
  it('voids with a reason', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue('issued twice')
    const calls = mock((c) => (c.method === 'GET' ? ok([inv]) : ok({})))
    render(<Invoices />)
    await userEvent.click(await screen.findByRole('button', { name: 'Void' }))
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/invoices/i1/void'))).toBe(true))
    expect(calls.find((c) => c.method === 'POST')!.body).toEqual({ reason: 'issued twice' })
  })
  it('shows the server error when recording fails', async () => {
    mock((c) => (c.method === 'GET' ? ok([inv]) : ok({ code: 'INVOICE_NOT_DUE', detail: 'This invoice is no longer due' }, 409)))
    render(<Invoices />)
    await userEvent.click(await screen.findByRole('button', { name: 'Record payment' })); await userEvent.click(within(screen.getByRole('form', { name: 'Record a payment' })).getByRole('button', { name: 'Record payment' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('no longer due')
  })
})

describe('platform tickets and feedback', () => {
  const t = { id: 'k1', number: 'T-0001', restaurant: 'Spice Hub', createdByName: 'Asha', subject: 'Printer off', category: 'PRINTING', priority: 'HIGH', status: 'OPEN', description: 'dead', createdAt: '2026-11-29T05:00:00Z', updatedAt: '2026-11-29T06:00:00Z' }
  it('filters the inbox by status', async () => {
    const calls = mock((c) => (c.url.includes('/platform/tickets') ? ok([t]) : undefined))
    render(<Tickets />); await screen.findByText('T-0001')
    await userEvent.selectOptions(screen.getByLabelText('Status'), 'RESOLVED')
    await waitFor(() => expect(calls.some((c) => c.url.includes('status=RESOLVED'))).toBe(true))
  })
  it('sends an internal note and changes status', async () => {
    const calls = mock((c) => {
      if (c.method === 'GET' && c.url.endsWith('/platform/tickets')) return ok([t])
      if (c.method === 'GET' && c.url.endsWith('/platform/tickets/k1')) return ok({ ticket: t, messages: [{ id: 'm', authorType: 'PLATFORM_USER', authorName: 'Ravi', body: 'checking', internal: true, createdAt: '2026-11-29T06:00:00Z' }] })
      return undefined
    })
    render(<Tickets />)
    await userEvent.click(await screen.findByRole('button', { name: 'Open' }))
    expect(await screen.findByText('internal note')).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Message'), 'Ask for a photo'); await userEvent.click(screen.getByLabelText(/Internal note/)); await userEvent.click(screen.getByRole('button', { name: 'Send' }))
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/reply'))).toBe(true))
    expect(calls.find((c) => c.url.endsWith('/reply'))!.body).toMatchObject({ body: 'Ask for a photo', internal: true })
    await userEvent.selectOptions(screen.getByLabelText('Status'), 'RESOLVED')
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/status'))).toBe(true))
    expect(calls.find((c) => c.url.endsWith('/status'))!.body).toEqual({ status: 'RESOLVED' })
  })
  it('summarises feedback', async () => {
    mock(() => ok({ average30d: 4.5, count30d: 2, byCategory: { BILLING: 2 }, recent: [{ id: 'f', restaurant: 'Spice Hub', rating: 5, category: 'BILLING', message: 'Loved it', createdAt: '2026-11-29T06:00:00Z' }] }))
    render(<Feedback />)
    expect(await screen.findByText('Loved it')).toBeInTheDocument(); expect(screen.getByText(/4\.5/)).toBeInTheDocument()
  })
})

describe('platform onboarding and plans', () => {
  it('shows the temporary password once after creating a restaurant', async () => {
    const calls = mock((c) => (c.method === 'POST' ? ok({ tenantId: 't9', ownerId: 'o', ownerEmail: 'new@x.io', temporaryPassword: 'Tmp-Pass-12345', trialEndsAt: '2026-12-29T00:00:00Z' }, 201) : ok([{ id: 'p1', name: 'Standard', active: true }])))
    const done = vi.fn(); render(<Onboard onDone={done} onCancel={() => {}} />)
    await userEvent.type(screen.getByLabelText('Restaurant name'), 'New Place'); await userEvent.type(screen.getByLabelText('Owner name'), 'Neha'); await userEvent.type(screen.getByLabelText('Owner email'), 'new@x.io')
    await userEvent.click(screen.getByRole('button', { name: 'Create restaurant' }))
    expect(await screen.findByLabelText('Temporary password')).toHaveTextContent('Tmp-Pass-12345')
    expect(calls.find((c) => c.method === 'POST')!.body).toMatchObject({ restaurantName: 'New Place', ownerName: 'Neha', ownerEmail: 'new@x.io' })
    await userEvent.click(screen.getByRole('button', { name: 'Done' })); expect(done).toHaveBeenCalled()
  })
  it('saves plan features and per-role limits', async () => {
    const plan = { id: 'p1', name: 'Standard', priceMonthly: '1500.00', priceYearly: '15000.00', trialDays: 30, maxUsers: 10, maxOutlets: 1, active: true, features: { inventory: true, delivery: false }, roleLimits: { CASHIER: 2 } }
    const calls = mock((c) => (c.method === 'PATCH' ? ok(plan) : c.url.endsWith('/platform/me') ? ok({ role: 'SUPER_ADMIN' }) : c.url.endsWith('/platform/plans') ? ok([plan]) : undefined))
    render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Plans' }))
    const form = await screen.findByRole('form', { name: 'Edit plan Standard' })
    const delivery = form.querySelector<HTMLInputElement>('input[name="f_delivery"]')!; await userEvent.click(delivery)
    const captain = form.querySelector<HTMLInputElement>('input[name="r_CAPTAIN"]')!; await userEvent.type(captain, '3')
    await userEvent.click(form.querySelector('button')!)
    await waitFor(() => expect(calls.some((c) => c.method === 'PATCH')).toBe(true))
    const body = calls.find((c) => c.method === 'PATCH')!.body as { features: Record<string, boolean>; roleLimits: Record<string, number> }
    expect(body.features.inventory).toBe(true); expect(body.features.delivery).toBe(true); expect(body.features.exports).toBe(false)
    expect(body.roleLimits).toEqual({ CASHIER: 2, CAPTAIN: 3 })
  })
  it('lists restaurants with search and opens onboarding', async () => {
    const calls = mock((c) => (c.url.includes('/platform/tenants') ? ok([{ tenantId: 't1', tenantStatus: 'ACTIVE', name: 'Spice Hub', email: 'a@x.io', plan: 'Standard', effectiveStatus: 'ACTIVE', trialEndsAt: null, periodEnd: '2026-12-20T00:00:00Z' }]) : undefined))
    render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Restaurants' }))
    await userEvent.type(await screen.findByLabelText('Search'), 'spice')
    await waitFor(() => expect(calls.some((c) => c.url.includes('q=spice'))).toBe(true))
    await userEvent.click(screen.getByRole('button', { name: 'Onboard restaurant' }))
    expect(await screen.findByRole('form', { name: 'Onboard a restaurant' })).toBeInTheDocument()
  })
})

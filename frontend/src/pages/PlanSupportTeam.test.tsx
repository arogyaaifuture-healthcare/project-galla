import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import SubscriptionPage from './SubscriptionPage'
import SupportAccessCard from './SupportAccessCard'
import PlatformConsole from './PlatformConsole'

afterEach(() => vi.restoreAllMocks())
const ok = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
const active = { status: 'ACTIVE', planName: 'Standard', cycle: 'MONTHLY', trialEndsAt: null, periodEnd: '2027-01-01T00:00:00Z', daysLeft: 30, pricingSet: true, priceMonthly: '500.00', priceYearly: '5000.00', accessMode: 'LOCKED', upiConfigured: true, openInvoice: null, pendingClaim: null, cancelAtPeriodEnd: false }
const two = [{ id: 'p1', name: 'Standard', priceMonthly: '500.00', priceYearly: '5000.00', maxUsers: 10, maxOutlets: 1, current: true, pending: false }, { id: 'p2', name: 'Pro', priceMonthly: '1500.00', priceYearly: '15000.00', maxUsers: 30, maxOutlets: 3, current: false, pending: false }]

describe('plan chooser', () => {
  it('lets the owner switch and sends the chosen plan', async () => {
    const posted: unknown[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u)
      if (url.endsWith('/subscription/plan') && init?.method === 'POST') { posted.push(JSON.parse(String(init.body))); return new Response(null, { status: 200 }) }
      return ok(url.endsWith('/plans') ? two : url.endsWith('/invoices') ? [] : active)
    })
    render(<SubscriptionPage isOwner />)
    await userEvent.click(await screen.findByRole('button', { name: 'Switch to Pro' }))
    await waitFor(() => expect(posted).toEqual([{ planId: 'p2' }]))
  })
  it('shows the server reason when the plan is too small', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u)
      if (url.endsWith('/subscription/plan') && init?.method === 'POST') return ok({ code: 'PLAN_TOO_SMALL', message: 'Pro allows 1 outlet.', details: [] }, 409)
      return ok(url.endsWith('/plans') ? two : url.endsWith('/invoices') ? [] : active)
    })
    render(<SubscriptionPage isOwner />)
    await userEvent.click(await screen.findByRole('button', { name: 'Switch to Pro' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Pro allows 1 outlet.')
  })
  it('is hidden with a single plan and for non-owners', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => ok(String(u).endsWith('/plans') ? [two[0]] : String(u).endsWith('/invoices') ? [] : active))
    const { unmount } = render(<SubscriptionPage isOwner />)
    await screen.findByText(/Active/); expect(screen.queryByRole('button', { name: /Switch to/ })).toBeNull(); unmount()
    vi.restoreAllMocks(); vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => ok(String(u).endsWith('/plans') ? two : String(u).endsWith('/invoices') ? [] : active))
    render(<SubscriptionPage isOwner={false} />)
    await screen.findByText(/Only the restaurant owner can pay/); expect(screen.queryByRole('button', { name: /Switch to/ })).toBeNull()
  })
})

describe('support access card', () => {
  it('allows for the chosen time and can stop an active grant', async () => {
    const calls: string[] = []; let grants = [{ id: 'g1', expiresAt: '2026-12-01T10:00:00Z', createdAt: '2026-11-30T10:00:00Z', grantedByName: 'Asha' }]
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      calls.push((init?.method ?? 'GET') + ' ' + String(u) + (init?.body ? ' ' + String(init.body) : ''))
      if (init?.method === 'DELETE') { grants = []; return new Response(null, { status: 200 }) }
      return ok(init?.method === 'POST' ? {} : grants, init?.method === 'POST' ? 201 : 200)
    })
    render(<SupportAccessCard />)
    await userEvent.click(await screen.findByRole('button', { name: 'Stop now' }))
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Stop now' })).toBeNull())
    await userEvent.selectOptions(screen.getByLabelText('Allow for'), '4')
    await userEvent.click(screen.getByRole('button', { name: 'Allow support access' }))
    await waitFor(() => expect(calls).toContain('POST /api/v1/support-access {"hours":4}'))
    expect(calls.some((c) => c.startsWith('DELETE') && c.endsWith('/support-access/g1'))).toBe(true)
  })
})

describe('platform console: roles, plans, support and team', () => {
  it('shows a support user only Tickets, Feedback, Support and Security', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => ok(String(u).endsWith('/platform/me') ? { id: 'x', role: 'SUPPORT' } : []))
    render(<PlatformConsole onLogout={() => {}} />)
    await screen.findByRole('heading', { name: 'Tickets' })
    for (const n of ['Tickets', 'Feedback', 'Support', 'Security']) expect(screen.getByRole('button', { name: n })).toBeInTheDocument()
    for (const n of ['Invoices', 'Restaurants', 'Plans', 'Settings']) expect(screen.queryByRole('button', { name: n })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Payments' })).toBeNull(); expect(screen.queryByRole('button', { name: 'Team' })).toBeNull(); expect(screen.getByRole('button', { name: 'Security' })).toBeInTheDocument()
  })
  it('opens the support view of a restaurant that allowed it', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const url = String(u)
      if (url.endsWith('/platform/support/tenants')) return ok([{ tenantId: 't1', restaurant: 'Spice Hub', expiresAt: '2026-12-01T10:00:00Z' }])
      if (url.endsWith('/platform/support/tenants/t1')) return ok({ subscription: { status: 'ACTIVE', planName: 'Standard' }, outlets: [{ name: 'Main' }], staff: [{ id: 'u', name: 'Asha', email: 'a@x.io', role: 'OWNER', status: 'ACTIVE' }], activity: [{ action: 'LOGIN' }] })
      return ok([])
    })
    render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Support' }))
    await userEvent.click(await screen.findByRole('button', { name: 'View' }))
    expect(await screen.findByRole('article', { name: 'Support view of Spice Hub' })).toHaveTextContent('Asha')
  })
  it('creates a plan from the form', async () => {
    const posted: unknown[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      if (init?.method === 'POST') { posted.push(JSON.parse(String(init.body))); return ok({ id: 'n', name: 'Pro', priceMonthly: '1500.00', priceYearly: '15000.00', trialDays: 30, maxUsers: 10, maxOutlets: 1, active: true }, 201) }
      return ok(String(u).endsWith('/platform/plans') ? [] : [])
    })
    render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Plans' }))
    const form = await screen.findByRole('form', { name: 'Add a plan' })
    const q = (l: string) => form.querySelector(`input[name="${l}"]`) as HTMLInputElement
    await userEvent.type(q('code'), 'PRO'); await userEvent.type(q('name'), 'Pro'); await userEvent.type(q('m'), '1500'); await userEvent.type(q('y'), '15000')
    await userEvent.click(screen.getByRole('button', { name: 'Add plan' }))
    await waitFor(() => expect(posted[0]).toMatchObject({ code: 'PRO', name: 'Pro', priceMonthly: '1500', priceYearly: '15000', maxUsers: 10 }))
    expect(await screen.findByText('Pro added.')).toBeInTheDocument()
  })
  it('deletes a plan the admin made, but not the built-in one', async () => {
    const calls: string[] = []
    const plan = (id: string, code: string, name: string) => ({ id, code, name, priceMonthly: '500.00', priceQuarterly: '0.00', priceYearly: '5000.00', trialDays: 30, maxUsers: 10, maxOutlets: 1, active: true })
    let rows = [plan('p1', 'STANDARD', 'Standard'), plan('p2', 'SIVA', 'Siva Dhaba')]
    vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      if (init?.method === 'DELETE') { calls.push(String(u)); rows = rows.filter((r) => !String(u).endsWith(r.id)); return new Response(null, { status: 200 }) }
      return ok(String(u).endsWith('/platform/plans') ? rows : [])
    })
    render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Plans' }))
    expect(await screen.findByRole('form', { name: 'Edit plan Siva Dhaba' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Delete plan Standard' })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Delete plan Siva Dhaba' }))   // says no
    expect(calls).toEqual([])
    await userEvent.click(screen.getByRole('button', { name: 'Delete plan Siva Dhaba' }))   // says yes
    await waitFor(() => expect(calls).toEqual(['/api/v1/platform/plans/p2']))
    expect(await screen.findByText('Siva Dhaba deleted.')).toBeInTheDocument()
    expect(screen.queryByRole('form', { name: 'Edit plan Siva Dhaba' })).toBeNull()
  })
  it('adds and disables a team member', async () => {
    const calls: string[] = []; const rows = [{ id: 'r', email: 'root@galla.test', name: 'Root', role: 'SUPER_ADMIN', status: 'ACTIVE', twoFactor: true }, { id: 's', email: 's@galla.test', name: 'Sam', role: 'SUPPORT', status: 'ACTIVE', twoFactor: false }]
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => { calls.push((init?.method ?? 'GET') + ' ' + String(u)); return String(u).endsWith('/platform/users') && !init?.method ? ok(rows) : ok(init?.method ? { id: 'z' } : []) })
    render(<PlatformConsole onLogout={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Team' }))
    await screen.findByText('Sam')
    await userEvent.click(screen.getAllByRole('button', { name: 'Disable' })[1])
    await waitFor(() => expect(calls.some((c) => c.startsWith('PATCH') && c.endsWith('/platform/users/s'))).toBe(true))
  })
})

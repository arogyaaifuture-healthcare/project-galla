import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { api, setSessionHint, setToken } from './lib/api'

afterEach(() => { vi.restoreAllMocks(); setSessionHint(false); setToken(null) })
describe('App', () => {
  it('holds an account with a temporary password on the change-password screen, not the app', async () => {
    const calls: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      calls.push(String(u))
      return new Response(JSON.stringify({ accessToken: 't', expiresInSeconds: 900, user: { id: '1', tenantId: '2', name: 'Neha', email: 'n@x.io', role: 'OWNER', mustChangePassword: true } }), { status: 200 })
    })
    render(<App />)
    await userEvent.click((await screen.findAllByRole('button', { name: /Sign in →/ }))[0])
    await userEvent.type(await screen.findByLabelText('Email'), 'n@x.io'); await userEvent.type(screen.getByLabelText('Password'), 'temp-password-1')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { name: 'Choose a new password' })).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Sections' })).toBeNull()
    expect(calls.some((c) => c.endsWith('/subscription') || c.endsWith('/tickets'))).toBe(false)
  })
  it('keeps the top navigation short, with pages grouped into menus, and opens order history for owners', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      const data = path.endsWith('/auth/login')
        ? { accessToken: 't', expiresInSeconds: 900, user: { id: '1', tenantId: '2', name: 'Neha', email: 'n@x.io', role: 'OWNER', mustChangePassword: false } }
        : []
      return new Response(JSON.stringify(data), { status: 200 })
    })
    render(<App />)
    await userEvent.click((await screen.findAllByRole('button', { name: /Sign in →/ }))[0])
    await userEvent.type(await screen.findByLabelText('Email'), 'n@x.io')
    await userEvent.type(screen.getByLabelText('Password'), 'password-123')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    const primary = await screen.findByRole('navigation', { name: 'Primary' })
    expect(screen.queryByRole('navigation', { name: 'Workspace' })).toBeNull()
    expect(within(primary).getAllByRole('button').map((b) => b.textContent)).toEqual(['Tables', 'Online orders', 'Guests', 'Delivery', 'Orders', 'Menu', 'Insights', 'Accounting', 'Settings'])
    expect(within(primary).queryByRole('button', { name: 'Order history' })).toBeNull()
    await userEvent.click(within(primary).getByRole('button', { name: 'Orders' }))
    const menu = screen.getByRole('menu', { name: 'Orders' })
    expect(within(menu).getAllByRole('menuitem').map((b) => b.textContent)).toEqual(['Kitchen', 'Token display', 'Shifts & cash', 'Order history', 'Reports', 'Day close'])
    await userEvent.click(within(menu).getByRole('menuitem', { name: 'Order history' }))
    expect(await screen.findByRole('heading', { name: 'Orders' })).toBeInTheDocument()
    expect(screen.queryByRole('menu')).toBeNull()
  })
  it('opens an accountant on Accounting, with no billing screens and no menu editor', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      const data = path.endsWith('/auth/login')
        ? { accessToken: 't', expiresInSeconds: 900, user: { id: '1', tenantId: '2', name: 'Meera', email: 'm@x.io', role: 'ACCOUNTANT', mustChangePassword: false } }
        : path.endsWith('/outlets') ? [{ id: 'o1', name: 'Cafe' }] : path.endsWith('/accounting/settings') ? { companyName: '', ledgers: {}, defaults: { cash: 'Cash' } } : path.includes('/accounting/') ? { b2cByRate: [], b2b: [], creditNotes: { count: 0, taxable: '0', tax: '0', total: '0' }, totalTaxable: '0', totalTax: '0', gstin: '', methods: [], totalCollected: '0', totalTips: '0', totalRefunded: '0' } : []
      return new Response(JSON.stringify(data), { status: 200 })
    })
    render(<App />)
    await userEvent.click((await screen.findAllByRole('button', { name: /Sign in →/ }))[0])
    await userEvent.type(await screen.findByLabelText('Email'), 'm@x.io')
    await userEvent.type(screen.getByLabelText('Password'), 'password-123')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { name: 'Accounting' })).toBeInTheDocument()
    const primary = await screen.findByRole('navigation', { name: 'Primary' })
    expect(within(primary).queryByRole('button', { name: 'Tables' })).toBeNull()
    expect(within(primary).queryByRole('button', { name: 'Menu' })).toBeNull()
  })
  it('shows a kitchen user only the pages they can use, without empty or single-page menus', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      const data = path.endsWith('/auth/login')
        ? { accessToken: 't', expiresInSeconds: 900, user: { id: '1', tenantId: '2', name: 'Kiran', email: 'k@x.io', role: 'KITCHEN', mustChangePassword: false } }
        : []
      return new Response(JSON.stringify(data), { status: 200 })
    })
    render(<App />)
    await userEvent.click((await screen.findAllByRole('button', { name: /Sign in →/ }))[0])
    await userEvent.type(await screen.findByLabelText('Email'), 'k@x.io')
    await userEvent.type(screen.getByLabelText('Password'), 'password-123')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    const primary = await screen.findByRole('navigation', { name: 'Primary' })
    expect(within(primary).getAllByRole('button').map((b) => b.textContent)).toEqual(['Kitchen', 'Menu', 'Food safety', 'Settings'])
    await userEvent.click(within(primary).getByRole('button', { name: 'Settings' }))
    expect(within(screen.getByRole('menu', { name: 'Settings' })).getAllByRole('menuitem').map((b) => b.textContent)).toEqual(['Settings', 'Help'])
  })
  it('lets a signed-in staff member change their password even when the subscription is inactive', async () => {
    const user = { id: '1', tenantId: '2', name: 'Neha', email: 'n@x.io', role: 'CASHIER', mustChangePassword: false }
    const requests: { path: string; authorization?: string }[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const path = String(u)
      requests.push({ path, authorization: (init?.headers as Record<string, string> | undefined)?.Authorization })
      const data = path.endsWith('/auth/login') ? { accessToken: 'old-token', expiresInSeconds: 900, user }
        : path.endsWith('/auth/change-password') ? { accessToken: 'new-token', expiresInSeconds: 900, user }
          : []
      return new Response(JSON.stringify(data), { status: 200 })
    })
    render(<App />)
    await userEvent.click((await screen.findAllByRole('button', { name: /Sign in →/ }))[0])
    await userEvent.type(await screen.findByLabelText('Email'), 'n@x.io')
    await userEvent.type(screen.getByLabelText('Password'), 'password-123')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await screen.findByRole('button', { name: 'Profile and account information' })
    act(() => window.dispatchEvent(new CustomEvent('galla:inactive')))
    await userEvent.click(screen.getByRole('button', { name: 'Profile and account information' }))
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    await userEvent.type(screen.getByLabelText('Current password'), 'password-123')
    await userEvent.type(screen.getByLabelText(/^New password/), 'new-password-123')
    await userEvent.type(screen.getByLabelText('Repeat new password'), 'new-password-123')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    expect(await screen.findByText('Your password has been changed.')).toBeInTheDocument()
    await api('/session-check')
    await waitFor(() => expect(requests.some((r) => r.path.endsWith('/session-check') && r.authorization === 'Bearer new-token')).toBe(true))
  })
  it('does not restore the app if a password change finishes after sign out', async () => {
    const user = { id: '1', tenantId: '2', name: 'Neha', email: 'n@x.io', role: 'CASHIER', mustChangePassword: false }
    let finishChange: (response: Response) => void = () => { throw new Error('Password change not started') }
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      if (path.endsWith('/auth/change-password')) return new Promise<Response>((resolve) => { finishChange = resolve })
      const data = path.endsWith('/auth/login') ? { accessToken: 'old-token', expiresInSeconds: 900, user } : []
      return new Response(JSON.stringify(data), { status: 200 })
    })
    render(<App />)
    await userEvent.click((await screen.findAllByRole('button', { name: /Sign in →/ }))[0])
    await userEvent.type(await screen.findByLabelText('Email'), 'n@x.io')
    await userEvent.type(screen.getByLabelText('Password'), 'password-123')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Profile and account information' }))
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    await userEvent.type(screen.getByLabelText('Current password'), 'password-123')
    await userEvent.type(screen.getByLabelText(/^New password/), 'new-password-123')
    await userEvent.type(screen.getByLabelText('Repeat new password'), 'new-password-123')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    await userEvent.click(screen.getByRole('button', { name: 'Profile and account information' }))
    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }))
    await act(async () => finishChange(new Response(JSON.stringify({ accessToken: 'new-token', expiresInSeconds: 900, user }), { status: 200 })))
    expect(await screen.findByRole('heading', { level: 1, name: /Restaurant POS & KOT Billing Software/ })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Change password' })).toBeNull()
  })
})

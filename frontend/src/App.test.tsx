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
    await userEvent.type(await screen.findByLabelText('Email'), 'n@x.io'); await userEvent.type(screen.getByLabelText('Password'), 'temp-password-1')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { name: 'Choose a new password' })).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Sections' })).toBeNull()
    expect(calls.some((c) => c.endsWith('/subscription') || c.endsWith('/tickets'))).toBe(false)
  })
  it('shows Menu once in the top navigation and opens order history for owners', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const path = String(u)
      const data = path.endsWith('/auth/login')
        ? { accessToken: 't', expiresInSeconds: 900, user: { id: '1', tenantId: '2', name: 'Neha', email: 'n@x.io', role: 'OWNER', mustChangePassword: false } }
        : []
      return new Response(JSON.stringify(data), { status: 200 })
    })
    render(<App />)
    await userEvent.type(await screen.findByLabelText('Email'), 'n@x.io')
    await userEvent.type(screen.getByLabelText('Password'), 'password-123')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    const primary = await screen.findByRole('navigation', { name: 'Primary' })
    const workspace = screen.getByRole('navigation', { name: 'Workspace' })
    expect(within(primary).getAllByRole('button', { name: 'Menu' })).toHaveLength(1)
    expect(within(workspace).queryByRole('button', { name: 'Menu' })).toBeNull()
    await userEvent.click(within(workspace).getByRole('button', { name: 'Order history' }))
    expect(await screen.findByRole('heading', { name: 'Orders' })).toBeInTheDocument()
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
    expect(await screen.findByRole('form', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Change password' })).toBeNull()
  })
})

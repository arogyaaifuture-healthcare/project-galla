import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { setSessionHint, setToken } from './lib/api'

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
})

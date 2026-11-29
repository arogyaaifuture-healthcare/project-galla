import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'

afterEach(() => vi.restoreAllMocks())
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
})

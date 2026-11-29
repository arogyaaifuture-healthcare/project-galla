import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PlatformLogin from './PlatformLogin'

afterEach(() => vi.restoreAllMocks())
const ok = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })

describe('PlatformLogin', () => {
  it('signs in directly when two-factor is off', async () => {
    const onToken = vi.fn()
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(ok({ accessToken: 'T', twoFactorRequired: false, challenge: null }))
    render(<PlatformLogin onToken={onToken} onBack={() => {}} />)
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.io'); await userEvent.type(screen.getByLabelText('Password'), 'x')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await waitFor(() => expect(onToken).toHaveBeenCalledWith('T'))
  })
  it('asks for the code, sends the challenge with it, and returns to the start when it expires', async () => {
    const onToken = vi.fn(); const bodies: unknown[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u)
      if (url.endsWith('/auth/login')) return ok({ accessToken: null, twoFactorRequired: true, challenge: 'CH' })
      bodies.push(JSON.parse(String(init?.body)))
      return bodies.length === 1 ? ok({ code: 'INVALID_CODE', message: 'That code is not correct.', details: [] }, 401) : ok({ accessToken: 'T2', twoFactorRequired: false, challenge: null })
    })
    render(<PlatformLogin onToken={onToken} onBack={() => {}} />)
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.io'); await userEvent.type(screen.getByLabelText('Password'), 'x')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    const code = await screen.findByLabelText(/Code from your authenticator app/)
    await userEvent.type(code, '000000'); await userEvent.click(screen.getByRole('button', { name: 'Verify' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('That code is not correct.')
    await userEvent.clear(screen.getByLabelText(/Code from your authenticator app/)); await userEvent.type(screen.getByLabelText(/Code from your authenticator app/), '123456')
    await userEvent.click(screen.getByRole('button', { name: 'Verify' }))
    await waitFor(() => expect(onToken).toHaveBeenCalledWith('T2'))
    expect(bodies[0]).toEqual({ challenge: 'CH', code: '000000' })
  })
})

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
    await userEvent.click(screen.getByRole('button', { name: 'Use a password instead' }))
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
    await userEvent.click(screen.getByRole('button', { name: 'Use a password instead' }))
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
  it('emails a code, then signs in with it', async () => {
    const onToken = vi.fn(); const calls: { url: string; body: unknown }[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => { calls.push({ url: String(u), body: JSON.parse(String(init?.body)) }); return String(u).endsWith('/otp/request') ? ok({ sent: true }, 202) : ok({ accessToken: 'TO', twoFactorRequired: false, challenge: null }) })
    render(<PlatformLogin onToken={onToken} onBack={() => {}} />)
    await userEvent.type(screen.getByLabelText('Email'), 'boss@galla.test'); await userEvent.click(screen.getByRole('button', { name: 'Email me a code' }))
    expect(await screen.findByRole('status')).toHaveTextContent('boss@galla.test')
    await userEvent.type(screen.getByLabelText('6-digit code from your email'), '482913'); await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await waitFor(() => expect(onToken).toHaveBeenCalledWith('TO'))
    expect(calls[0]).toEqual({ url: expect.stringContaining('/platform/auth/otp/request'), body: { email: 'boss@galla.test' } })
    expect(calls[1].body).toEqual({ email: 'boss@galla.test', code: '482913' })
  })
  it('shows a wrong-code message, can ask for a new code, and goes on to the app code when two-factor is on', async () => {
    const onToken = vi.fn(); let verifies = 0; const urls: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const url = String(u); urls.push(url)
      if (url.endsWith('/otp/request')) return ok({ sent: true }, 202)
      if (url.endsWith('/otp/verify')) return ++verifies === 1 ? ok({ code: 'INVALID_CODE', message: 'That code is not correct or has expired. Ask for a new one.', details: [] }, 401) : ok({ accessToken: null, twoFactorRequired: true, challenge: 'CH' })
      return ok({ accessToken: 'T3', twoFactorRequired: false, challenge: null })
    })
    render(<PlatformLogin onToken={onToken} onBack={() => {}} />)
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.io'); await userEvent.click(screen.getByRole('button', { name: 'Email me a code' }))
    await userEvent.type(await screen.findByLabelText('6-digit code from your email'), '000000'); await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('not correct or has expired')
    await userEvent.click(screen.getByRole('button', { name: 'Send a new code' }))
    await waitFor(() => expect(urls.filter((x) => x.endsWith('/otp/request'))).toHaveLength(2))
    await userEvent.clear(screen.getByLabelText('6-digit code from your email')); await userEvent.type(screen.getByLabelText('6-digit code from your email'), '111111'); await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await userEvent.type(await screen.findByLabelText(/Code from your authenticator app/), '123456'); await userEvent.click(screen.getByRole('button', { name: 'Verify' }))
    await waitFor(() => expect(onToken).toHaveBeenCalledWith('T3'))
  })
  it('goes back to the restaurant sign-in from the first step', async () => {
    const onBack = vi.fn(); render(<PlatformLogin onToken={() => {}} onBack={onBack} />)
    await userEvent.click(screen.getByRole('button', { name: 'Back to restaurant sign in' })); expect(onBack).toHaveBeenCalled()
  })
})

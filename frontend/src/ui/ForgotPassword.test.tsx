import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import Login from './Login'

afterEach(() => vi.restoreAllMocks())
const ok = () => new Response(null, { status: 202 })
const bad = (code: string, message: string, details: unknown[] = []) => new Response(JSON.stringify({ code, message, details }), { status: code === 'INVALID_CODE' ? 401 : 422 })

describe('Forgot password', () => {
  it('is offered on the sign-in screen only', async () => {
    render(<Login onSession={() => {}} />)
    expect(screen.getByRole('button', { name: 'Forgot password?' })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /create an account/i }))
    expect(screen.queryByRole('button', { name: 'Forgot password?' })).toBeNull()
  })
  it('asks for a code, then sets the new password and returns to sign in with a notice', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(ok()).mockResolvedValueOnce(new Response(null, { status: 200 }))
    render(<Login onSession={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Forgot password?' }))
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.io')
    await userEvent.click(screen.getByRole('button', { name: 'Send code' }))
    expect(await screen.findByRole('status')).toHaveTextContent('If a@b.io has a Galla account')
    await userEvent.type(screen.getByLabelText('6-digit code'), '123456')
    await userEvent.type(screen.getByLabelText('New password'), 'brand-new-pass-9'); await userEvent.type(screen.getByLabelText('New password again'), 'brand-new-pass-9')
    await userEvent.click(screen.getByRole('button', { name: 'Set new password' }))
    await waitFor(() => expect(screen.getByRole('form', { name: 'Sign in' })).toBeInTheDocument())
    expect(screen.getByRole('status')).toHaveTextContent('Password changed for a@b.io')
    expect(JSON.parse(String((spy.mock.calls[1][1] as RequestInit).body))).toEqual({ email: 'a@b.io', code: '123456', newPassword: 'brand-new-pass-9' })
    expect(String(spy.mock.calls[0][0])).toContain('/auth/password-reset/request')
  })
  it('does not send when the two passwords differ', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(ok())
    render(<Login onSession={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Forgot password?' }))
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.io'); await userEvent.click(screen.getByRole('button', { name: 'Send code' }))
    await screen.findByLabelText('6-digit code')
    await userEvent.type(screen.getByLabelText('6-digit code'), '123456')
    await userEvent.type(screen.getByLabelText('New password'), 'brand-new-pass-9'); await userEvent.type(screen.getByLabelText('New password again'), 'different-pass-9')
    await userEvent.click(screen.getByRole('button', { name: 'Set new password' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('not the same')
    expect(spy).toHaveBeenCalledTimes(1)
  })
  it('shows the server message for a wrong code and can send a new one', async () => {
    const spy = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(ok()).mockResolvedValueOnce(bad('INVALID_CODE', 'That code is not correct or has expired. Ask for a new one.')).mockResolvedValueOnce(ok())
    render(<Login onSession={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Forgot password?' }))
    await userEvent.type(screen.getByLabelText('Email'), 'a@b.io'); await userEvent.click(screen.getByRole('button', { name: 'Send code' }))
    await screen.findByLabelText('6-digit code')
    await userEvent.type(screen.getByLabelText('6-digit code'), '000000')
    await userEvent.type(screen.getByLabelText('New password'), 'brand-new-pass-9'); await userEvent.type(screen.getByLabelText('New password again'), 'brand-new-pass-9')
    await userEvent.click(screen.getByRole('button', { name: 'Set new password' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('not correct or has expired')
    await userEvent.click(screen.getByRole('button', { name: 'Send a new code' }))
    await waitFor(() => expect(spy).toHaveBeenCalledTimes(3))
  })
  it('goes back to sign in', async () => {
    render(<Login onSession={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Forgot password?' }))
    await userEvent.click(screen.getByRole('button', { name: 'Back to sign in' }))
    expect(screen.getByRole('form', { name: 'Sign in' })).toBeInTheDocument()
  })
})

import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { PasswordInput } from './PasswordInput'

describe('PasswordInput', () => {
  it('hides the password by default and shows it when the eye is pressed, then hides it again', async () => {
    render(<label>Password<PasswordInput name="password" /></label>)
    const field = screen.getByLabelText('Password')
    expect(field).toHaveAttribute('type', 'password')
    const eye = screen.getByRole('button', { name: 'Show password' })
    expect(eye).toHaveAttribute('aria-pressed', 'false')
    await userEvent.click(eye)
    expect(field).toHaveAttribute('type', 'text')
    expect(screen.getByRole('button', { name: 'Hide password' })).toHaveAttribute('aria-pressed', 'true')
    await userEvent.click(screen.getByRole('button', { name: 'Hide password' }))
    expect(field).toHaveAttribute('type', 'password')
  })
  it('passes the normal input attributes through and never submits the form from the eye', async () => {
    render(<form onSubmit={(e) => { e.preventDefault(); throw new Error('submitted') }}><PasswordInput name="p" minLength={10} required aria-label="pw" /></form>)
    expect(screen.getByLabelText('pw')).toBeRequired(); expect(screen.getByLabelText('pw')).toHaveAttribute('minlength', '10')
    await userEvent.click(screen.getByRole('button', { name: 'Show password' }))
  })
})

import { fireEvent, render, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import Shell, { type NavItem } from './Shell'

const main: NavItem[] = [{ id: 'pos', label: 'Dashboard', icon: '' }]

function renderShell(trial: { days: number; onPlan: () => void } | null = null) {
  const onPage = vi.fn()
  const onLogout = vi.fn()
  render(
    <Shell main={main} topNav={[]} secondaryNav={[]} page="pos" onPage={onPage}
      userName="Samira Khan" role="OWNER" restaurant="Shiv's Restaurant" ready={0}
      trial={trial} onLogout={onLogout}>
      <p>Page content</p>
    </Shell>,
  )
  return { onPage, onLogout }
}

describe('Shell profile menu', () => {
  it('shows user and restaurant information and opens account settings', () => {
    const { onPage, onLogout } = renderShell()

    fireEvent.click(screen.getByRole('button', { name: 'Profile and account information' }))

    const profile = screen.getByRole('dialog', { name: 'Profile information' })
    expect(profile).toBeTruthy()
    expect(screen.getByText('Samira Khan')).toBeTruthy()
    expect(screen.getByText('OWNER')).toBeTruthy()
    expect(within(profile).getByText("Shiv's Restaurant")).toBeTruthy()
    expect(onLogout).not.toHaveBeenCalled()

    fireEvent.click(screen.getByRole('button', { name: 'Account settings' }))

    expect(onPage).toHaveBeenCalledWith('settings')
    expect(screen.queryByRole('dialog', { name: 'Profile information' })).toBeNull()
  })

  it('keeps sign out available from the profile menu', () => {
    const { onLogout } = renderShell()

    fireEvent.click(screen.getByRole('button', { name: 'Profile and account information' }))
    fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))

    expect(onLogout).toHaveBeenCalledTimes(1)
  })

  it('opens the password page from the profile menu', () => {
    const { onPage } = renderShell()
    fireEvent.click(screen.getByRole('button', { name: 'Profile and account information' }))
    fireEvent.click(screen.getByRole('button', { name: 'Change password' }))
    expect(onPage).toHaveBeenCalledWith('password')
    expect(screen.queryByRole('dialog', { name: 'Profile information' })).toBeNull()
  })
})

describe('Shell trial status', () => {
  it('uses the established trial text and opens plan selection', () => {
    const onPlan = vi.fn()

    renderShell({ days: 30, onPlan })

    expect(screen.getByRole('status').textContent).toContain('Free trial: 30 days left')
    fireEvent.click(screen.getByRole('button', { name: 'Choose a plan' }))
    expect(onPlan).toHaveBeenCalledTimes(1)
  })
})

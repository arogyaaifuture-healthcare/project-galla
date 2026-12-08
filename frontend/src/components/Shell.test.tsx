import { act, fireEvent, render, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import Shell, { type NavItem } from './Shell'

const main: NavItem[] = [{ id: 'pos', label: 'Dashboard', icon: '' }]

function renderShell(trial: { days: number; onPlan: () => void } | null = null) {
  const onPage = vi.fn()
  const onLogout = vi.fn()
  render(
    <Shell main={main} topNav={[]} page="pos" onPage={onPage}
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

describe('Shell navigation groups', () => {
  const groups: NavItem[] = [
    { id: 'pos', label: 'Tables', icon: '' },
    { id: 'g-orders', label: 'Orders', icon: '', glyph: 'orders', children: [{ id: 'kitchen', label: 'Kitchen', icon: '', badge: 3 }, { id: 'orders', label: 'Order history', icon: '' }] },
  ]
  function renderGroups(page = 'pos') {
    const onPage = vi.fn()
    render(<Shell main={main} topNav={groups} page={page} onPage={onPage} userName="A" role="OWNER" restaurant="R" ready={0} onLogout={vi.fn()}><p>x</p></Shell>)
    return onPage
  }

  it('opens a menu of pages, goes to the chosen page and closes', () => {
    const onPage = renderGroups()
    const btn = screen.getByRole('button', { name: /^Orders/ })
    expect(btn.getAttribute('aria-expanded')).toBe('false')
    fireEvent.click(btn)
    expect(btn.getAttribute('aria-expanded')).toBe('true')
    fireEvent.click(screen.getByRole('menuitem', { name: /Order history/ }))
    expect(onPage).toHaveBeenCalledWith('orders')
    expect(screen.queryByRole('menu')).toBeNull()
  })

  it('shows the total waiting count on the group and marks the group when the current page is inside it', () => {
    renderGroups('kitchen')
    const btn = screen.getByRole('button', { name: /^Orders/ })
    expect(btn.textContent).toContain('3')
    expect(btn.className).toContain('on')
    expect(screen.getByRole('button', { name: 'Tables' }).className).not.toContain('on')
  })

  it('closes with Escape (focus returns to the button) and when clicking elsewhere', () => {
    renderGroups()
    const btn = screen.getByRole('button', { name: /^Orders/ })
    fireEvent.click(btn)
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(screen.queryByRole('menu')).toBeNull(); expect(document.activeElement).toBe(btn)
    fireEvent.click(btn)
    fireEvent.pointerDown(document.body)
    expect(screen.queryByRole('menu')).toBeNull()
  })

  it('moves between pages with the arrow keys, wrapping around', () => {
    renderGroups()
    fireEvent.keyDown(screen.getByRole('button', { name: /^Orders/ }), { key: 'ArrowDown' })
    const items = screen.getAllByRole('menuitem')
    expect(document.activeElement).toBe(items[0])
    fireEvent.keyDown(screen.getByRole('menu'), { key: 'ArrowDown' }); expect(document.activeElement).toBe(items[1])
    fireEvent.keyDown(screen.getByRole('menu'), { key: 'ArrowDown' }); expect(document.activeElement).toBe(items[0])
    fireEvent.keyDown(screen.getByRole('menu'), { key: 'ArrowUp' }); expect(document.activeElement).toBe(items[1])
  })
})

describe('Shell saved-copy notice', () => {
  it('tells the cashier when the screen is using the saved menu, and goes away when the internet is back', () => {
    renderShell()
    expect(screen.queryByText('No internet.')).toBeNull()
    act(() => { window.dispatchEvent(new CustomEvent('galla:saved-copy', { detail: { savedAt: new Date(2026, 11, 8, 14, 5).getTime() } })) })
    const note = screen.getByText('No internet.').closest('[role=status]') as HTMLElement
    expect(note).toHaveTextContent('No internet.'); expect(note).toHaveTextContent('Showing the menu and tables saved at'); expect(note).toHaveTextContent('New orders and bills need the internet for now.')
    act(() => { window.dispatchEvent(new CustomEvent('galla:live')) })
    expect(screen.queryByText('No internet.')).toBeNull()
  })
})

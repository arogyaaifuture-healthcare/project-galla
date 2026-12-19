import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import Landing from './Landing'
import Logo from '../../components/brand/Logo'
import Login from '../../ui/Login'

describe('Landing', () => {
  it('shows the story and opens the supplied account form only on request', async () => {
    render(<Landing>{() => <form aria-label="Sign in"><button>Go</button></form>}</Landing>)
    expect(screen.getByRole('heading', { name: /last smile/ })).toBeInTheDocument()
    expect(screen.getAllByRole('img', { name: 'Galla' }).length).toBeGreaterThan(0)
    expect(screen.queryByRole('form', { name: 'Sign in' })).toBeNull()
    await userEvent.click(screen.getAllByRole('button', { name: /Sign in →/ })[0])
    expect(screen.getByRole('dialog', { name: 'Your Galla account' })).toContainElement(screen.getByRole('form', { name: 'Sign in' }))
    expect(screen.getByRole('region', { name: 'How a table goes with Galla' }).querySelectorAll('article')).toHaveLength(4)
    expect(screen.getByRole('list', { name: 'Galla highlights' }).querySelectorAll('button')).toHaveLength(8)
  })
  it('opens a feature pop-up from a step, steps through features and closes on Escape', async () => {
    const user = userEvent.setup()
    render(<Landing>{() => <span />}</Landing>)
    expect(screen.queryByRole('dialog')).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Kitchen Sync' }))
    const dlg = screen.getByRole('dialog', { name: 'About Galla' })
    expect(within(dlg).getByRole('article', { name: 'Kitchen board' })).toBeInTheDocument()
    await user.click(within(dlg).getByRole('button', { name: /Next/ }))
    expect(within(dlg).queryByRole('article', { name: 'Kitchen board' })).toBeNull()
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).toBeNull()
  })
  it('explore-all opens the features tab and the tabs switch panels', async () => {
    const user = userEvent.setup()
    render(<Landing>{() => <span />}</Landing>)
    await user.click(screen.getByRole('button', { name: /Explore All Features/ }))
    const dlg = screen.getByRole('dialog', { name: 'About Galla' })
    expect(within(dlg).getByRole('list', { name: 'All features' }).querySelectorAll('button')).toHaveLength(15)
    await user.click(within(dlg).getByRole('tab', { name: /Pricing/ }))
    expect(within(dlg).getByText('Free trial')).toBeInTheDocument()
    await user.click(within(dlg).getByRole('tab', { name: /Reviews/ }))
    expect(within(dlg).getByText(/will appear here/)).toBeInTheDocument()
    await user.click(within(dlg).getByRole('tab', { name: /Contact/ }))
    expect(within(dlg).getByRole('link', { name: /Chat on WhatsApp|WhatsApp/ })).toBeInTheDocument()
  })
  it('is honest about offline billing and shows no invented reviews', async () => {
    const user = userEvent.setup()
    render(<Landing>{() => <span />}</Landing>)
    expect(screen.getByText(/Made for busy restaurants/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /Explore All Features/ }))
    await user.click(screen.getByRole('button', { name: 'Works offline' }))
    expect(screen.getByText(/switched on per counter/)).toBeInTheDocument()
  })
  it('keeps the decorative hero artwork out of the accessibility tree', () => {
    const { container } = render(<Landing>{() => <span />}</Landing>)
    expect(container.querySelector('.land-art')?.getAttribute('aria-hidden')).toBe('true')
  })
  it('keeps one set of contact details in the header and footer', () => {
    render(<Landing>{() => <span />}</Landing>)
    expect(screen.getByRole('link', { name: 'Call us on +91 92582 26632' })).toHaveAttribute('href', 'tel:+919258226632')
    expect(screen.getAllByRole('link', { name: 'support@galla.org.in' }).length).toBeGreaterThan(0)
  })
  it('opens registration directly, closes on Escape and restores focus', async () => {
    const user = userEvent.setup()
    render(<Landing>{(mode) => <Login onSession={() => {}} initialMode={mode} />}</Landing>)
    const trigger = screen.getByRole('button', { name: /Get Started Free/ })
    await user.click(trigger)
    expect(screen.getByRole('dialog', { name: 'Your Galla account' })).toContainElement(screen.getByRole('form', { name: 'Create account' }))
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(trigger).toHaveFocus()
    await user.click(screen.getAllByRole('button', { name: /Sign in →/ })[0])
    expect(screen.getByRole('form', { name: 'Sign in' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Close account dialog' }))
    expect(screen.queryByRole('dialog')).toBeNull()
  })
  it('can render the mark without the name', () => {
    render(<Logo size={20} name={false} />)
    expect(screen.queryByText('Galla')).toBeNull(); expect(screen.getByRole('img', { name: 'Galla' })).toBeInTheDocument()
  })
})

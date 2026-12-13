import { fireEvent, render, screen } from '@testing-library/react'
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
    expect(screen.getByRole('region', { name: 'What you get' }).querySelectorAll('article')).toHaveLength(14)
    expect(screen.getByRole('region', { name: 'How a table goes with Galla' }).querySelectorAll('article')).toHaveLength(4)
  })
  it('marks the not-yet-built features as Soon and lights the card under the pointer', () => {
    render(<Landing>{() => <span />}</Landing>)
    const cards = screen.getByRole('region', { name: 'What you get' }).querySelectorAll('article')
    expect(screen.getAllByText('Soon')).toHaveLength(4)
    expect(cards[0].querySelector('.feat-soon')).toBeNull()
    fireEvent.pointerMove(cards[0], { clientX: 10, clientY: 10, pointerType: 'mouse' })
    expect((cards[0] as HTMLElement).style.getPropertyValue('--mx')).not.toBe('')
    fireEvent.pointerLeave(cards[0])
    expect((cards[0] as HTMLElement).style.getPropertyValue('--mx')).toBe('')
  })
  it('keeps the decorative hero artwork out of the accessibility tree', () => {
    const { container } = render(<Landing>{() => <span />}</Landing>)
    expect(container.querySelector('.land-art')?.getAttribute('aria-hidden')).toBe('true')
  })
  it('lets a visitor call, WhatsApp or email us, from one set of contact details', () => {
    render(<Landing>{() => <span />}</Landing>)
    const contact = screen.getByRole('region', { name: 'Contact us' })
    expect(contact).toHaveTextContent('+91 92582 26632'); expect(contact).toHaveTextContent('support@galla.org.in')
    expect(screen.getByRole('link', { name: 'Call now' })).toHaveAttribute('href', 'tel:+919258226632')
    const wa = screen.getByRole('link', { name: /Chat on WhatsApp/ })
    expect(wa.getAttribute('href')).toMatch(/^https:\/\/wa\.me\/919258226632\?text=/); expect(wa).toHaveAttribute('rel', expect.stringContaining('noopener'))
    expect(screen.getByRole('link', { name: 'Write to us' }).getAttribute('href')).toMatch(/^mailto:support@galla\.org\.in/)
    expect(screen.getByRole('link', { name: 'Call us on +91 92582 26632' })).toBeInTheDocument()   // header shortcut
    expect(screen.getAllByRole('link', { name: 'support@galla.org.in' }).length).toBeGreaterThan(0) // footer
  })
  it('links the header to its sections and explains how to start', () => {
    render(<Landing>{() => <span />}</Landing>)
    const nav = screen.getByRole('navigation', { name: 'Page sections' })
    expect(nav.querySelector('a[href="#features"]')).not.toBeNull(); expect(nav.querySelector('a[href="#contact"]')).not.toBeNull(); expect(nav.querySelector('a[href="#journey"]')).not.toBeNull()
    expect(screen.getByRole('link', { name: 'How to start' })).toHaveAttribute('href', '#start')
    expect(document.getElementById('contact')).not.toBeNull(); expect(document.getElementById('features')).not.toBeNull()
    expect(screen.getByRole('region', { name: 'How to get started' }).querySelectorAll('li')).toHaveLength(3)
  })
  it('opens registration directly, closes on Escape and restores focus', async () => {
    const user = userEvent.setup()
    render(<Landing>{(mode) => <Login onSession={() => {}} initialMode={mode} />}</Landing>)
    const trigger = screen.getByRole('button', { name: /Get started free/ })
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

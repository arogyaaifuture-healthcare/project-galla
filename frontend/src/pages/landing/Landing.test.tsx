import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import Landing from './Landing'
import Logo from '../../components/brand/Logo'

describe('Landing', () => {
  it('shows the story, the logo and whatever sign-in form it is given', () => {
    render(<Landing><form aria-label="Sign in"><button>Go</button></form></Landing>)
    expect(screen.getByRole('heading', { name: /last smile/ })).toBeInTheDocument()
    expect(screen.getAllByRole('img', { name: 'Galla' }).length).toBeGreaterThan(0)
    expect(screen.getByRole('form', { name: 'Sign in' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'What you get' }).querySelectorAll('article')).toHaveLength(14)
    expect(screen.getByRole('region', { name: 'How a table goes with Galla' }).querySelectorAll('article')).toHaveLength(4)
  })
  it('marks the not-yet-built features as Soon and lights the card under the pointer', () => {
    render(<Landing><span /></Landing>)
    const cards = screen.getByRole('region', { name: 'What you get' }).querySelectorAll('article')
    expect(screen.getAllByText('Soon')).toHaveLength(4)
    expect(cards[0].querySelector('.feat-soon')).toBeNull()
    fireEvent.pointerMove(cards[0], { clientX: 10, clientY: 10, pointerType: 'mouse' })
    expect((cards[0] as HTMLElement).style.getPropertyValue('--mx')).not.toBe('')
    fireEvent.pointerLeave(cards[0])
    expect((cards[0] as HTMLElement).style.getPropertyValue('--mx')).toBe('')
  })
  it('keeps the decorative scene out of the accessibility tree', () => {
    const { container } = render(<Landing><span /></Landing>)
    expect(container.querySelector('svg.scene-art')?.getAttribute('aria-hidden')).toBe('true')
  })
  it('lets a visitor call, WhatsApp or email us, from one set of contact details', () => {
    render(<Landing><span /></Landing>)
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
    render(<Landing><span /></Landing>)
    const nav = screen.getByRole('navigation', { name: 'Page sections' })
    expect(nav.querySelector('a[href="#features"]')).not.toBeNull(); expect(nav.querySelector('a[href="#contact"]')).not.toBeNull(); expect(nav.querySelector('a[href="#start"]')).not.toBeNull()
    expect(document.getElementById('contact')).not.toBeNull(); expect(document.getElementById('features')).not.toBeNull()
    expect(screen.getByRole('region', { name: 'How to get started' }).querySelectorAll('li')).toHaveLength(3)
  })
  it('can render the mark without the name', () => {
    render(<Logo size={20} name={false} />)
    expect(screen.queryByText('Galla')).toBeNull(); expect(screen.getByRole('img', { name: 'Galla' })).toBeInTheDocument()
  })
})

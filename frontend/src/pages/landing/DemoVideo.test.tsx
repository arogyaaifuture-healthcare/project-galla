import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import InfoDialog from './InfoDialog'
import Landing from './Landing'

const ok = (b: unknown) => new Response(JSON.stringify(b), { status: 200, headers: { 'Content-Type': 'application/json' } })
const calls = () => vi.spyOn(globalThis, 'fetch').mockImplementation(async () => ok([]))
const dialog = () => render(<InfoDialog open={{ tab: 'how' }} onClose={() => {}} onAccount={() => {}} />)
const src = () => document.querySelector('video')?.getAttribute('src')

beforeEach(() => { try { localStorage.clear() } catch { /* ignore */ } vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue(undefined) })
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('demo video language', () => {
  it('asks the visitor first and shows no video until they choose, whatever their place or browser language', async () => {
    vi.spyOn(navigator, 'languages', 'get').mockReturnValue(['hi-IN'])
    const f = calls(); dialog()
    expect(src()).toBeUndefined()
    expect(screen.getByText(/Watch the demo in/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'हिंदी' })).not.toHaveAttribute('aria-pressed')
    expect(f.mock.calls.some(([u]) => String(u).includes('demo-language'))).toBe(false)
  })
  it('plays the language the visitor picks and remembers it', async () => {
    const user = userEvent.setup(); calls(); dialog()
    await user.click(screen.getByRole('button', { name: 'English' }))
    expect(src()).toBe('/demo/galla-demo-en.mp4')
    expect(screen.getByRole('button', { name: 'English' })).toHaveAttribute('aria-pressed', 'true')
    expect(localStorage.getItem('galla_demo_lang')).toBe('en')
    expect(HTMLMediaElement.prototype.play).toHaveBeenCalled()
  })
  it('lets the visitor switch language, and opens in the remembered one next time', async () => {
    const user = userEvent.setup(); calls(); dialog()
    await user.click(screen.getByRole('button', { name: 'English' }))
    await user.click(screen.getByRole('button', { name: 'हिंदी' }))
    expect(src()).toBe('/demo/galla-demo-hi.mp4')
    cleanup(); dialog()
    expect(src()).toBe('/demo/galla-demo-hi.mp4')
  })
  it('plays at once from the Watch Demo button once a language is remembered, but not from the menu', async () => {
    const user = userEvent.setup(); calls(); localStorage.setItem('galla_demo_lang', 'en')
    render(<Landing>{() => <span />}</Landing>)
    await user.click(screen.getByRole('button', { name: /Watch Demo/ }))
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    expect(document.querySelector('video')).toHaveAttribute('poster', '/demo/galla-demo-en.jpg')
    await vi.waitFor(() => expect(HTMLMediaElement.prototype.play).toHaveBeenCalled())
    vi.mocked(HTMLMediaElement.prototype.play).mockClear()
    cleanup(); dialog()
    expect(HTMLMediaElement.prototype.play).not.toHaveBeenCalled()
  })
})

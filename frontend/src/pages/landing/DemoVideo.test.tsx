import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import InfoDialog from './InfoDialog'
import Landing from './Landing'
import { resetDemoLanguage } from './useDemoLanguage'

const ok = (b: unknown) => new Response(JSON.stringify(b), { status: 200, headers: { 'Content-Type': 'application/json' } })
const serverSays = (language: string | null) => vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => ok(String(u).endsWith('/public/demo-language') ? { language } : []))
const browser = (...langs: string[]) => vi.spyOn(navigator, 'languages', 'get').mockReturnValue(langs)
const dialog = () => render(<InfoDialog open={{ tab: 'how' }} onClose={() => {}} onAccount={() => {}} />)
const src = () => document.querySelector('video')?.getAttribute('src')

beforeEach(() => { try { localStorage.clear() } catch { /* ignore */ } resetDemoLanguage(); vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue(undefined) })
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('demo video language', () => {
  it('starts in Hindi for a visitor the server places in a Hindi-speaking state', async () => {
    serverSays('hi'); browser('en-IN'); dialog()
    await waitFor(() => expect(src()).toBe('/demo/galla-demo-hi.mp4'))
    expect(screen.getByRole('button', { name: 'हिंदी' })).toHaveAttribute('aria-pressed', 'true')
  })
  it('starts in English for a visitor the server places in the south', async () => {
    serverSays('en'); browser('hi-IN'); dialog()
    await waitFor(() => expect(screen.getByRole('button', { name: 'English' })).toHaveAttribute('aria-pressed', 'true'))
    expect(src()).toBe('/demo/galla-demo-en.mp4')
  })
  it('falls back to the browser language when the server cannot tell', async () => {
    serverSays(null); browser('hi-IN', 'en-US'); dialog()
    expect(src()).toBe('/demo/galla-demo-hi.mp4')
    cleanup(); resetDemoLanguage(); browser('ta-IN', 'en'); dialog()
    expect(src()).toBe('/demo/galla-demo-en.mp4')
  })
  it('falls back to English when the server cannot be reached', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('offline')); browser('en-US'); dialog()
    expect(src()).toBe('/demo/galla-demo-en.mp4')
  })
  it('lets the visitor switch language and remembers the choice over the server', async () => {
    const user = userEvent.setup(); serverSays('en'); browser('en-US'); dialog()
    await user.click(screen.getByRole('button', { name: 'हिंदी' }))
    expect(src()).toBe('/demo/galla-demo-hi.mp4')
    expect(localStorage.getItem('galla_demo_lang')).toBe('hi')
    cleanup(); resetDemoLanguage(); serverSays('en'); dialog()
    expect(src()).toBe('/demo/galla-demo-hi.mp4')
  })
  it('plays at once from the Watch Demo button, but not when "How it works" is opened from the menu', async () => {
    const user = userEvent.setup(); serverSays('en'); browser('en-US')
    render(<Landing>{() => <span />}</Landing>)
    await user.click(screen.getByRole('button', { name: /Watch Demo/ }))
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    await waitFor(() => expect(HTMLMediaElement.prototype.play).toHaveBeenCalled())
    expect(document.querySelector('video')).toHaveAttribute('poster', '/demo/galla-demo-en.jpg')
    vi.mocked(HTMLMediaElement.prototype.play).mockClear()
    cleanup(); dialog()
    expect(HTMLMediaElement.prototype.play).not.toHaveBeenCalled()
  })
})

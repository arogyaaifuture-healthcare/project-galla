import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import AskGallaPage from './AskGallaPage'
import * as lib from '../../lib/api'

afterEach(() => { vi.restoreAllMocks(); delete (window as unknown as Record<string, unknown>).webkitSpeechRecognition })
const quick = [{ id: 'today', label: "Today's sales" }, { id: 'week', label: 'Last 7 days' }]
const table = { tool: 'daily_summary', title: 'Day summary', rows: [{ what: 'Sales total', value: '600.00' }, { what: 'Bills', value: '1' }] }
function mock(aiReady: boolean, calls: [string, unknown][] = [], ask?: () => unknown) {
  return vi.spyOn(lib, 'api').mockImplementation(async (path: string, init?: RequestInit) => {
    calls.push([path, init?.body ? JSON.parse(String(init.body)) : undefined])
    if (path === '/outlets') return [{ id: 'o1' }] as never
    if (path.startsWith('/insights/status')) return { aiReady, askedToday: 3, dailyLimit: 60, quick } as never
    if (path.startsWith('/insights/quick/')) return { ai: false, text: "Today's sales: the figures from your bills.", steps: [table], note: null } as never
    if (path === '/insights/ask') { const r = ask ? ask() : { ai: true, text: 'Aaj ki sale ₹600.00 rahi.', steps: [{ tool: 'sales_summary', title: 'Sales by day', rows: [{ date: '2026-12-20', bills: '1', sales: '600.00' }] }], note: null }; if (r instanceof Error) throw r; return r as never }
    return {} as never
  })
}

describe('AskGallaPage', () => {
  it('answers a quick question with its table and works without AI', async () => {
    mock(false)
    render(<AskGallaPage />)
    expect(await screen.findByText(/need.* the assistant to be switched on/)).toBeInTheDocument()
    expect(screen.queryByLabelText('Your question')).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: "Today's sales" }))
    expect(await screen.findByText("Today's sales: the figures from your bills.")).toBeInTheDocument()
    expect(screen.getByText('600.00')).toBeInTheDocument()
    expect(screen.getByText('How this was worked out')).toBeInTheDocument()
  })
  it('sends a typed question and shows the answer, the table with rupee signs, and the usage', async () => {
    const calls: [string, unknown][] = []; mock(true, calls)
    render(<AskGallaPage />)
    expect(await screen.findByText(/3 of 60 questions used/)).toBeInTheDocument()
    const ask = screen.getByRole('button', { name: 'Ask' }); expect(ask).toBeDisabled()
    await userEvent.type(screen.getByLabelText('Your question'), 'Aaj ki sale kitni thi?')
    await userEvent.click(ask)
    expect(await screen.findByText('Aaj ki sale ₹600.00 rahi.')).toBeInTheDocument()
    expect(calls.find(([p]) => p === '/insights/ask')![1]).toEqual({ outletId: 'o1', question: 'Aaj ki sale kitni thi?' })
    expect(screen.getByText('₹600.00', { selector: 'td' })).toBeInTheDocument()
  })
  it('says what happened when the assistant is busy or the limit is reached', async () => {
    mock(true, [], () => new lib.ApiError(429, 'DAILY_LIMIT', 'You have used today\'s 60 questions.'))
    render(<AskGallaPage />)
    await userEvent.type(await screen.findByLabelText('Your question'), 'sale?')
    await userEvent.click(screen.getByRole('button', { name: 'Ask' }))
    expect(await screen.findByRole('alert')).toHaveTextContent("You have used today's 60 questions.")
    expect(screen.getByRole('button', { name: "Today's sales" })).toBeEnabled()
  })
  it('shows a held-back note and copies the answer', async () => {
    mock(true, [], () => ({ ai: true, text: 'Here are the figures from your bills.', steps: [table], note: 'The written answer was held back.' }))
    const write = vi.fn().mockResolvedValue(undefined); Object.defineProperty(navigator, 'clipboard', { value: { writeText: write }, configurable: true })
    render(<AskGallaPage />)
    await userEvent.type(await screen.findByLabelText('Your question'), 'sale?')
    await userEvent.click(screen.getByRole('button', { name: 'Ask' }))
    expect(await screen.findByText('The written answer was held back.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Copy' }))
    expect(write.mock.calls[0][0]).toContain('Sales total | 600.00')
    expect(await screen.findByRole('button', { name: 'Copied' })).toBeInTheDocument()
  })
  it('offers the microphone only when the browser has speech recognition', async () => {
    mock(true)
    const { unmount } = render(<AskGallaPage />)
    await screen.findByLabelText('Your question')
    expect(screen.queryByRole('button', { name: /Speak/ })).toBeNull()
    unmount()
    let started = false
    class Rec { lang = ''; interimResults = false; onresult: ((e: unknown) => void) | null = null; onend: (() => void) | null = null; onerror: (() => void) | null = null; start() { started = true; this.onresult?.({ results: [[{ transcript: 'kal ki sale' }]] }) } stop() { /* nothing */ } }
    ;(window as unknown as Record<string, unknown>).webkitSpeechRecognition = Rec
    render(<AskGallaPage />)
    await userEvent.click(await screen.findByRole('button', { name: /Speak/ }))
    expect(started).toBe(true)
    expect(screen.getByLabelText('Your question')).toHaveValue('kal ki sale')
  })
})

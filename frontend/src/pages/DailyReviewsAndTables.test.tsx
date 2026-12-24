import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor, cleanup, renderHook } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import FeedbackPrompt from './FeedbackPrompt'
import RidersTab from './delivery/RidersTab'
import CustomersTab from './guests/CustomersTab'
import { Pager, usePaged } from '../components/ui/Pager'
import { usePublicReviews } from './landing/usePublicReviews'

const ok = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { 'Content-Type': 'application/json' } })
type Call = { method: string; url: string; body?: unknown }
function mock(h: (c: Call) => unknown) {
  const calls: Call[] = []
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
    const c: Call = { method: init?.method ?? 'GET', url: String(u), body: init?.body ? JSON.parse(String(init.body)) : undefined }
    calls.push(c); return ok(h(c) ?? [])
  })
  return calls
}
beforeEach(() => { try { localStorage.clear() } catch { /* ignore */ } })
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('daily review pop-up', () => {
  const route = (given: boolean) => (c: Call) => (c.url.endsWith('/feedback/prompt') ? { show: false, context: 'MANUAL' } : c.url.endsWith('/feedback/status') ? { given, ask: !given } : {})
  it('asks once a day until the restaurant has given feedback, and closing brings it back tomorrow', async () => {
    mock(route(false))
    const first = render(<FeedbackPrompt />)
    expect(await screen.findByRole('dialog', { name: /How is Galla working/ })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Remind me tomorrow' }))
    expect(screen.queryByRole('dialog')).toBeNull()
    first.unmount(); cleanup()
    const spy = mock(route(false)); render(<FeedbackPrompt />)
    await waitFor(() => expect(spy.some((c) => c.url.endsWith('/feedback/prompt'))).toBe(true))
    expect(screen.queryByRole('dialog')).toBeNull()                         // already asked today
    localStorage.setItem('galla_review_asked_on', '2000-01-01')             // "tomorrow"
    cleanup(); mock(route(false)); render(<FeedbackPrompt />)
    expect(await screen.findByRole('dialog')).toBeInTheDocument()
  })
  it('does not ask a new restaurant, even if it has not given feedback', async () => {
    const calls = mock((c) => (c.url.endsWith('/feedback/prompt') ? { show: false } : c.url.endsWith('/feedback/status') ? { given: false, ask: false } : {})); render(<FeedbackPrompt />)
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/feedback/status'))).toBe(true))
    expect(screen.queryByRole('dialog')).toBeNull()
  })
  it('does not ask a restaurant that has already given feedback', async () => {
    const calls = mock(route(true)); render(<FeedbackPrompt />)
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/feedback/status'))).toBe(true))
    expect(screen.queryByRole('dialog')).toBeNull()
  })
  it('sends whether the words may be shown on the home page', async () => {
    const calls = mock(route(false)); render(<FeedbackPrompt />)
    await userEvent.click(await screen.findByRole('radio', { name: '5 out of 5' }))
    await userEvent.click(screen.getByRole('checkbox')); await userEvent.click(screen.getByRole('button', { name: 'Send feedback' }))
    await waitFor(() => expect(calls.find((c) => c.method === 'POST')?.body).toMatchObject({ rating: 5, allowPublic: true }))
  })
})

describe('home page reviews', () => {
  it('uses approved real reviews when there are some, and the labelled samples otherwise', async () => {
    mock(() => [{ restaurant: 'Spice Hub', rating: 5, message: 'Counter is calm now' }])
    const { result } = renderHook(() => usePublicReviews())
    await waitFor(() => expect(result.current[0]?.name).toBe('Spice Hub'))
    expect(result.current[0].sample).toBeUndefined()
    cleanup(); vi.restoreAllMocks(); mock(() => [])
    const none = renderHook(() => usePublicReviews())
    await waitFor(() => expect(globalThis.fetch).toHaveBeenCalled())
    expect(none.result.current.every((r) => r.sample)).toBe(true)
  })
})

describe('riders table', () => {
  it('shows each rider with type, login and status', async () => {
    mock((c) => (c.url.includes('/riders') ? [
      { id: 'r1', outletId: 'o', name: 'Ravi', phone: '9000000001', vehicle: 'Splendor', riderType: 'OWN', partnerName: null, userId: 'u1', active: true, status: 'AVAILABLE' },
      { id: 'r2', outletId: 'o', name: 'Dinesh', phone: '9000000002', vehicle: null, riderType: 'PARTNER', partnerName: 'Dunzo', userId: null, active: true, status: 'BUSY' }] : []))
    render(<RidersTab outletId="o" />)
    expect(await screen.findByRole('cell', { name: 'Splendor' })).toBeInTheDocument()
    expect(screen.getByText('Has login')).toBeInTheDocument(); expect(screen.getByText('Partner: Dunzo')).toBeInTheDocument(); expect(screen.getByText('On a delivery')).toBeInTheDocument()
    expect(screen.getByText(/1 free · 1 on a delivery/)).toBeInTheDocument()
  })
})

describe('customers CSV', () => {
  it('offers an export once there are customers', async () => {
    mock((c) => (c.url.includes('/customers') ? [{ id: 'c1', name: 'Asha', phone: '9111111111', balance: '0.00', points: 12 }] : []))
    render(<CustomersTab outletId="o" canManage />)
    await screen.findByText('Asha')
    expect(screen.getByRole('button', { name: 'Export CSV' })).toBeEnabled()
  })
})

describe('Pager', () => {
  const Demo = ({ n }: { n: number }) => { const p = usePaged(Array.from({ length: n }, (_, i) => i), 25); return <div><ul>{p.slice.map((x) => <li key={x}>{x}</li>)}</ul><Pager p={p} /></div> }
  it('draws nothing for a short list and pages a long one', async () => {
    const { rerender } = render(<Demo n={10} />)
    expect(screen.queryByRole('navigation', { name: 'Pages' })).toBeNull()
    rerender(<Demo n={60} />)
    expect(screen.getAllByRole('listitem')).toHaveLength(25)
    await userEvent.click(screen.getByRole('button', { name: 'Next' }))
    expect(screen.getByText('Page 2 of 3 · 60 rows')).toBeInTheDocument(); expect(screen.getByText('25')).toBeInTheDocument()
  })
})

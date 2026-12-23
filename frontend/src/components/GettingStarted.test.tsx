import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import GettingStarted from './GettingStarted'

const api = vi.fn()
vi.mock('../lib/api', async (orig) => ({ ...(await orig<typeof import('../lib/api')>()), api: (...a: unknown[]) => api(...a) }))
const answer = (c: { items?: number; tax?: number; tables?: number; users?: number; orders?: number }) => (p: string) => {
  const n = p === '/outlets' ? 1 : p.startsWith('/menu/items') ? c.items : p === '/tax-profiles' ? c.tax : p.startsWith('/floor/tables') ? c.tables : p === '/users' ? c.users : c.orders
  return Promise.resolve(p === '/outlets' ? [{ id: 'o1' }] : Array.from({ length: n ?? 0 }, () => ({})))
}

describe('GettingStarted', () => {
  beforeEach(() => { api.mockReset(); localStorage.clear() })
  it('ticks what is really saved and offers the next steps', async () => {
    api.mockImplementation(answer({ items: 3, tax: 1, users: 1 })); const go = vi.fn()
    render(<GettingStarted onGo={go} />)
    expect(await screen.findByText(/2 of 5 done/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Open Staff' })); expect(go).toHaveBeenCalledWith('staff')
    expect(screen.queryByRole('button', { name: 'Open Menu' })).toBeNull()
  })
  it('hides when everything is done, can be hidden, and shows nothing if it cannot check', async () => {
    api.mockImplementation(answer({ items: 1, tax: 1, tables: 1, users: 2, orders: 1 }))
    const a = render(<GettingStarted />); await new Promise((r) => setTimeout(r, 20)); expect(a.container).toBeEmptyDOMElement(); a.unmount()
    api.mockImplementation(answer({})); const b = render(<GettingStarted />)
    await userEvent.click(await screen.findByRole('button', { name: 'Hide' })); expect(b.container).toBeEmptyDOMElement(); b.unmount()
    const c = render(<GettingStarted />); await new Promise((r) => setTimeout(r, 20)); expect(c.container).toBeEmptyDOMElement(); c.unmount()
    localStorage.clear(); api.mockRejectedValue(new Error('x')); const d = render(<GettingStarted />); await new Promise((r) => setTimeout(r, 20)); expect(d.container).toBeEmptyDOMElement()
  })
})

import { afterEach, describe, expect, it, vi } from 'vitest'
import { render, screen, cleanup } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import ExpiryTab from './ExpiryTab'

const ok = (b: unknown) => new Response(JSON.stringify(b), { status: 200, headers: { 'Content-Type': 'application/json' } })
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('expiry tab', () => {
  it('warns about expired batches and closes one as thrown', async () => {
    const calls: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      calls.push((init?.method ?? 'GET') + ' ' + String(u))
      return ok({ lots: [{ id: 'l1', stockItemId: 'i1', itemName: 'Milk', unit: 'ml', quantity: '2000', expiresOn: '2026-12-26', daysLeft: -3, status: 'EXPIRED', note: null }], expired: 1, soon: 0 })
    })
    render(<ExpiryTab outlet="o1" items={[{ id: 'i1', name: 'Milk' }]} />)
    expect(await screen.findByText('Expired')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('1 expired')
    await userEvent.click(screen.getByRole('button', { name: 'Thrown' }))
    expect(calls.some((c) => c.startsWith('POST') && c.endsWith('/inventory/expiry/l1/close'))).toBe(true)
  })
})

import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import OwnLinkTab from './OwnLinkTab'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const order = { id: 'p1', type: 'DELIVERY', name: 'Ravi', phone: '9876543210', address: '12 MG Road', note: 'Ring twice', estimate: '300.00', createdAt: '2026-12-20T05:00:00Z', lines: [{ name: 'Thali', quantity: '2', variant: null, notes: null }] }
const settings = { slug: 'spice-hub', enabled: false, acceptsTakeaway: true, acceptsDelivery: false, minOrder: '0.00', prepMinutes: 30, openFrom: null, openTo: null, paused: false, message: null }
function mock(calls: [string, unknown][] = [], list: unknown[] = [order]) {
  return vi.spyOn(lib, 'api').mockImplementation(async (path: string, init?: RequestInit) => {
    calls.push([path, init?.body ? JSON.parse(String(init.body)) : undefined])
    if (path === '/outlets') return [{ id: 'o1' }] as never
    if (path.startsWith('/own-orders?')) return list as never
    if (path === '/outlets/o1/ordering-page') return (init?.method === 'PUT' ? { ...settings, ...JSON.parse(String(init.body)) } : settings) as never
    return {} as never
  })
}

describe('OwnLinkTab', () => {
  it('lists what the customer sent and accepts it', async () => {
    const calls: [string, unknown][] = []; mock(calls)
    render(<OwnLinkTab canAct canManage={false} />)
    expect(await screen.findByText(/Delivery · Ravi/)).toBeInTheDocument(); expect(screen.getByText(/12 MG Road/)).toBeInTheDocument(); expect(screen.getByText('2 × Thali')).toBeInTheDocument()
    expect(screen.queryByText('Your ordering link')).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Accept and send to kitchen' }))
    expect(await screen.findByText('Accepted and sent to the kitchen.')).toBeInTheDocument()
    expect(calls.some(([p]) => p === '/own-orders/p1/accept')).toBe(true)
  })
  it('turns an order down only with a reason', async () => {
    const calls: [string, unknown][] = []; mock(calls)
    render(<OwnLinkTab canAct canManage={false} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Turn down' }))
    const go = screen.getByRole('button', { name: 'Turn down' }); expect(go).toBeDisabled()
    await userEvent.type(screen.getByLabelText(/Reason/), 'Out of stock'); await userEvent.click(screen.getByRole('button', { name: 'Turn down' }))
    expect(await screen.findByText('Turned down.')).toBeInTheDocument()
    expect(calls.find(([p]) => p === '/own-orders/p1/reject')![1]).toEqual({ reason: 'Out of stock' })
  })
  it('lets an owner switch the link on and saves the settings', async () => {
    const calls: [string, unknown][] = []; mock(calls, [])
    render(<OwnLinkTab canAct canManage />)
    expect(await screen.findByText('No orders waiting.')).toBeInTheDocument()
    await userEvent.click(await screen.findByLabelText('Online ordering is on')); await userEvent.click(screen.getByLabelText('Home delivery'))
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Saved.')).toBeInTheDocument()
    expect(calls.find(([p, b]) => p === '/outlets/o1/ordering-page' && b)![1]).toMatchObject({ slug: 'spice-hub', enabled: true, acceptsDelivery: true, acceptsTakeaway: true })
    expect(screen.getByRole('link', { name: /\/order\/spice-hub$/ })).toBeInTheDocument()
  })
  it('shows a readable message when the server refuses', async () => {
    vi.spyOn(lib, 'api').mockImplementation(async (path: string) => { if (path === '/outlets') return [{ id: 'o1' }] as never; throw new lib.ApiError(403, 'FORBIDDEN', 'Not allowed') })
    render(<OwnLinkTab canAct canManage={false} />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Not allowed')
  })
})

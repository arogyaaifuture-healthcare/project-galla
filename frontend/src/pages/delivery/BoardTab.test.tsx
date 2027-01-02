import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import BoardTab from './BoardTab'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s })
const path = (u: unknown) => String(u).replace(/^.*\/api\/v1/, '')
const mk = (id: string, no: number, status: string, name: string) => ({ id, orderId: 'o' + no, orderNo: no, status, customerName: name, customerPhone: '9811122233', addressText: 'Sector 62', destLat: null, destLng: null, distanceKm: null, chargeOverride: null, riderId: null, riderName: null, riderType: null, etaMinutes: null, trackingToken: 'abcdefghijklmnop1234', partnerOrder: false, partnerName: null, externalRef: null, createdAt: new Date().toISOString(), timeline: [] })

function mock() {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
    const p = path(u)
    if (p.startsWith('/deliveries?') && p.includes('scope=active')) return json([mk('d1', 101, 'PLACED', 'Ravi'), mk('d2', 102, 'PICKED_UP', 'Priya')])
    if (p.startsWith('/deliveries?')) return json([mk('d3', 103, 'DELIVERED', 'Amit')])
    if (p.startsWith('/riders')) return json([])
    if (/^\/orders\/o\d+$/.test(p)) return json({ order: { subtotal: '320.00' }, items: [{ status: 'ACTIVE', quantity: '2' }] })
    if (p.endsWith('/bills') || p.endsWith('/delivery-slabs') || p === '/tax-profiles') return json([])
    if (p.endsWith('/delivery-settings')) return json({ enabled: true, mode: 'SLAB', pinLat: null, pinLng: null })
    return json({})
  })
}

describe('BoardTab', () => {
  it('shows counts and filters by status', async () => {
    mock()
    render(<BoardTab outletId="out1" canOverride boss isOwner />)
    expect(await screen.findByRole('button', { name: /All Orders \(3\)/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Pending \(1\)/ })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /Delivered \(1\)/ }))
    await waitFor(() => expect(screen.queryByText(/Ravi/)).not.toBeInTheDocument())
    expect(screen.getByText(/Amit/)).toBeInTheDocument()
  })
  it('searches by customer and opens the Riders pop-up', async () => {
    mock()
    render(<BoardTab outletId="out1" canOverride boss isOwner />)
    await screen.findByText(/Ravi/)
    await userEvent.type(screen.getByLabelText('Search deliveries'), 'priya')
    await waitFor(() => expect(screen.queryByText(/Ravi/)).not.toBeInTheDocument())
    await userEvent.click(screen.getByRole('button', { name: /Riders & charges/ }))
    await userEvent.click(screen.getByRole('menuitem', { name: /Riders/ }))
    expect(within(await screen.findByRole('dialog')).getByText('Riders')).toBeInTheDocument()
  })
  it('opens Delivery charges from the same drop-down', async () => {
    mock()
    render(<BoardTab outletId="out1" canOverride boss isOwner />)
    await screen.findByText(/Ravi/)
    await userEvent.click(screen.getByRole('button', { name: /Riders & charges/ }))
    await userEvent.click(screen.getByRole('menuitem', { name: /Delivery charges/ }))
    expect(within(await screen.findByRole('dialog')).getByText('Delivery charges')).toBeInTheDocument()
    expect(screen.queryByRole('menu')).not.toBeInTheDocument()
  })
})

describe('auto-assign', () => {
  it('hands a ready delivery to the free rider', async () => {
    const calls: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const p = path(u)
      if ((init?.method ?? 'GET') === 'POST') { calls.push(p); return json({}) }
      if (p.startsWith('/deliveries?') && p.includes('scope=active')) return json([mk('d1', 101, 'PREPARING', 'Ravi')])
      if (p.startsWith('/deliveries?')) return json([])
      if (p.startsWith('/riders')) return json([{ id: 'r1', name: 'Sonu', phone: '9', vehicle: null, riderType: 'OWN', partnerName: null, userId: null, active: true, status: 'AVAILABLE' }])
      if (/^\/orders\/o\d+$/.test(p)) return json({ order: { subtotal: '320.00' }, items: [] })
      return json([])
    })
    render(<BoardTab outletId="out1" canOverride boss isOwner />)
    await screen.findByText(/Ravi/)
    await userEvent.click(screen.getByRole('button', { name: /More actions for order 101/ }))
    await userEvent.click(screen.getByRole('menuitem', { name: /Update Status/ }))
    await userEvent.click(await screen.findByRole('button', { name: 'Ready' }))
    await waitFor(() => expect(calls).toEqual(['/deliveries/d1/status', '/deliveries/d1/assign']))
  })
})

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import BoardTab from './BoardTab'
import OfferSettingsCard from './OfferSettings'
import RiderPage from './RiderPage'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s })
const path = (u: unknown) => String(u).replace(/^.*\/api\/v1/, '')
const summary = { name: 'Asha', status: 'AVAILABLE', deliveredToday: 4, failedToday: 0, activeNow: 1, deliveredTotal: 40, avgMinutesToday: '22', rating: '4.6', ratingCount: 12 }
const offer = { deliveryId: 'd9', orderNo: 55, customerName: 'Karan', addressText: '12 MG Road', distanceKm: '2.2', cashToCollect: '230.00', expiresAt: new Date(Date.now() + 60000).toISOString(), secondsLeft: 58 }

describe('Rider page: offers and numbers', () => {
  it('shows today\'s numbers, rating and the current order', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const p = path(u)
      if (p === '/rider/summary') return json(summary); if (p === '/rider/offers') return json([])
      if (p === '/rider/deliveries') return json([{ id: 'd1', orderNo: 7, status: 'ASSIGNED', customerName: 'Priya', customerPhone: '98', addressText: 'Sec 18', destLat: null, destLng: null, cashToCollect: '0.00', distanceKm: null }])
      return json({}, 404)
    })
    render(<RiderPage />)
    expect(await screen.findByText('★ 4.6')).toBeInTheDocument()
    expect(screen.getByText('12 ratings')).toBeInTheDocument(); expect(screen.getByText('22 min')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Current order' })).toBeInTheDocument()
    expect(await screen.findByText('Order #7')).toBeInTheDocument()
  })
  it('lets the rider accept an offer', async () => {
    const posted: string[] = []; let offers = [offer]
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const p = path(u)
      if (p === '/rider/summary') return json(summary); if (p === '/rider/offers') return json(offers); if (p === '/rider/deliveries') return json([])
      if (p === '/rider/offers/d9/accept') { posted.push(p + ' ' + init?.method); offers = []; return json({}) }
      return json({}, 404)
    })
    render(<RiderPage />)
    expect(await screen.findByText(/Order #55/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Accept' }))
    await waitFor(() => expect(posted).toEqual(['/rider/offers/d9/accept POST']))
    await waitFor(() => expect(screen.queryByText(/Order #55/)).not.toBeInTheDocument())
  })
  it('lets the rider decline an offer and shows an error when it is gone', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const p = path(u)
      if (p === '/rider/summary') return json(summary); if (p === '/rider/offers') return json([offer]); if (p === '/rider/deliveries') return json([])
      if (p === '/rider/offers/d9/decline') return json({ code: 'OFFER_GONE', message: 'This delivery is no longer offered to you' }, 409)
      return json({}, 404)
    })
    render(<RiderPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'Decline' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('no longer offered to you')
  })
})

describe('Offer settings', () => {
  it('saves the switch and the seconds', async () => {
    const bodies: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_u, init) => {
      if (init?.method === 'PUT') { bodies.push(String(init.body)); return json({ enabled: true, seconds: 45 }) }
      return json({ enabled: false, seconds: 60 })
    })
    render(<OfferSettingsCard outletId="o1" canEdit />)
    await userEvent.click(await screen.findByRole('checkbox', { name: /Offer deliveries to riders/ }))
    const secs = screen.getByLabelText('Seconds to answer'); await userEvent.clear(secs); await userEvent.type(secs, '45')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(bodies).toEqual(['{"enabled":true,"seconds":45}']))
  })
  it('is read-only for a manager', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ enabled: true, seconds: 60 }))
    render(<OfferSettingsCard outletId="o1" canEdit={false} />)
    expect(await screen.findByRole('checkbox')).toBeDisabled(); expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
  })
})

describe('Board with offers', () => {
  const mk = (status: string) => ({ id: 'd1', orderId: 'o1', orderNo: 101, status, customerName: 'Ravi', customerPhone: '9', addressText: 'Sec 62', destLat: null, destLng: null, distanceKm: null, chargeOverride: null, riderId: null, riderName: null, riderType: null, etaMinutes: null, trackingToken: 'abcdefghijklmnop1234', partnerOrder: false, partnerName: null, externalRef: null, createdAt: new Date().toISOString(), timeline: [] })
  it('says who a ready delivery is waiting on and does not also hand it over itself', async () => {
    const posts: string[] = []; let status = 'PREPARING'
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const p = path(u)
      if (init?.method === 'POST') { posts.push(p); if (p.endsWith('/status')) status = 'READY'; return json({}) }
      if (p.startsWith('/deliveries?') && p.includes('scope=active')) return json([mk(status)]); if (p.startsWith('/deliveries?')) return json([])
      if (p.startsWith('/delivery-offers')) return json(status === 'READY' ? [{ deliveryId: 'd1', riderId: 'r1', riderName: 'Sonu', expiresAt: new Date().toISOString() }] : [])
      if (p.startsWith('/riders')) return json([{ id: 'r1', name: 'Sonu', phone: '9', vehicle: null, riderType: 'OWN', partnerName: null, userId: 'u1', active: true, status: 'AVAILABLE' }])
      if (/^\/orders\/o\d+$/.test(p)) return json({ order: { subtotal: '10' }, items: [] })
      return json([])
    })
    render(<BoardTab outletId="out1" canOverride boss isOwner />)
    await screen.findByText(/Ravi/)
    await userEvent.click(screen.getByRole('button', { name: /More actions for order 101/ }))
    await userEvent.click(screen.getByRole('menuitem', { name: /Update Status/ }))
    await userEvent.click(await screen.findByRole('button', { name: 'Ready' }))
    await waitFor(() => expect(posts).toEqual(['/deliveries/d1/status']))
    expect(await screen.findAllByText(/Asking Sonu/)).not.toHaveLength(0)
  })
})

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import DeliveryBar from './DeliveryBar'
import RiderPage from './RiderPage'
import TrackPage from '../Track'
import { parseMapPoint, trackTokenFromPath } from './types'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s })
const path = (u: unknown) => String(u).replace(/^.*\/api\/v1/, '')

describe('map pin helpers', () => {
  it('reads coordinates from plain text and map links', () => {
    expect(parseMapPoint('12.9716, 77.5946')).toEqual({ lat: 12.9716, lng: 77.5946 })
    expect(parseMapPoint('https://www.google.com/maps/place/X/@12.97,77.59,17z')).toEqual({ lat: 12.97, lng: 77.59 })
    expect(parseMapPoint('https://maps.google.com/?q=12.97,77.59')).toEqual({ lat: 12.97, lng: 77.59 })
    expect(parseMapPoint('99,200')).toBeNull(); expect(parseMapPoint('no pin here')).toBeNull()
  })
  it('only treats /track/<long token> as a tracking page', () => {
    expect(trackTokenFromPath('/track/abcdefghijklmnop1234')).toBe('abcdefghijklmnop1234')
    expect(trackTokenFromPath('/track/short')).toBeNull(); expect(trackTokenFromPath('/b/abcdefghijklmnop1234')).toBeNull()
  })
})

describe('DeliveryBar', () => {
  it('saves an address with a pin and shows the charge', async () => {
    const sent: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const p = path(u)
      if (p === '/orders/o1/delivery' && (init?.method ?? 'GET') === 'GET') return new Response('', { status: 200 })
      if (p === '/orders/o1/delivery') { sent.push(String(init?.body)); return json({ id: 'd1', customerName: 'Karan', customerPhone: '9811122233', addressText: '12 MG Road', destLat: 12.99, destLng: 77.59, distanceKm: '2.22', chargeOverride: null, timeline: [] }) }
      if (p === '/delivery-charge/quote') return json({ distanceKm: '2.22', charge: '30.00', reason: 'Slab 0 to 3 km' })
      return json({}, 404)
    })
    render(<DeliveryBar orderId="o1" outletId="out1" />)
    await userEvent.click(await screen.findByRole('button', { name: 'Add delivery address' }))
    await userEvent.type(screen.getByLabelText('Customer name'), 'Karan'); await userEvent.type(screen.getByLabelText('Phone'), '9811122233'); await userEvent.type(screen.getByLabelText('Address'), '12 MG Road')
    await userEvent.type(screen.getByLabelText(/map pin/i), '12.99, 77.59')
    await userEvent.click(screen.getByRole('button', { name: 'Save address' }))
    expect(await screen.findByText(/charge about ₹30.00/)).toBeInTheDocument()
    expect(JSON.parse(sent[0])).toMatchObject({ customerName: 'Karan', destLat: 12.99, destLng: 77.59 })
  })
  it('refuses a pin it cannot read', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => new Response('', { status: 200 }))
    render(<DeliveryBar orderId="o1" outletId="out1" />)
    await userEvent.click(await screen.findByRole('button', { name: 'Add delivery address' }))
    await userEvent.type(screen.getByLabelText('Customer name'), 'K'); await userEvent.type(screen.getByLabelText('Phone'), '9811122233'); await userEvent.type(screen.getByLabelText('Address'), 'x'); await userEvent.type(screen.getByLabelText(/map pin/i), 'somewhere')
    await userEvent.click(screen.getByRole('button', { name: 'Save address' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/could not be read/)
  })
})

describe('RiderPage', () => {
  it('lists the rider\'s deliveries and moves one to picked up', async () => {
    let status = 'ASSIGNED'; const posted: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const p = path(u)
      if (p === '/rider/deliveries') return json([{ id: 'd1', orderNo: 7, status, customerName: 'Karan', customerPhone: '9811122233', addressText: '12 MG Road', destLat: null, destLng: null, cashToCollect: '230.00', distanceKm: '2.22' }])
      if (p === '/rider/deliveries/d1/status') { posted.push(String(init?.body)); status = 'PICKED_UP'; return json({}) }
      return json({}, 404)
    })
    render(<RiderPage />)
    expect(await screen.findByText(/Collect ₹230.00/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'I picked it up' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Delivered' })).toBeInTheDocument())
    expect(JSON.parse(posted[0])).toEqual({ to: 'PICKED_UP' })
  })
})

describe('TrackPage', () => {
  it('shows status, rider first name and the restaurant phone, and no customer details', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ status: 'PICKED_UP', timeline: [{ status: 'PLACED', at: '2026-12-16T10:00:00Z', note: null }, { status: 'PICKED_UP', at: '2026-12-16T10:20:00Z', note: null }], outletName: 'Spice Hut', outletPhone: '+919258226632', riderFirstName: 'Ravi', destLat: null, destLng: null, riderLocation: null, etaMinutes: 9, arriving: false }))
    render(<TrackPage token="abcdefghijklmnop1234" />)
    expect(await screen.findByText('Out for delivery')).toBeInTheDocument()
    expect(screen.getByText(/About 9 minutes away/)).toBeInTheDocument(); expect(screen.getByText(/Your rider: Ravi/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Call \+919258226632/ })).toBeInTheDocument()
  })
  it('says so when the link has expired', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json({ code: 'TRACKING_EXPIRED', message: 'expired' }, 410))
    render(<TrackPage token="abcdefghijklmnop1234" />)
    expect(await screen.findByText(/tracking link has expired/i)).toBeInTheDocument()
  })
})

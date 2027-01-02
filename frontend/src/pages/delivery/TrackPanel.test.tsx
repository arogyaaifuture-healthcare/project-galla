import { render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import TrackPanel from './TrackPanel'
import type { Delivery } from './types'

vi.mock('./LiveMap', () => ({ default: ({ rider, dest }: { rider: unknown; dest: unknown }) => <div data-testid="map">{JSON.stringify({ rider, dest })}</div> }))
afterEach(() => vi.restoreAllMocks())
const d = { id: 'd1', orderNo: 7, status: 'PICKED_UP', customerName: 'Priya', customerPhone: '98', addressText: 'Sec 18', destLat: 28.6, destLng: 77.3, riderName: 'Sonu', riderType: 'OWN', etaMinutes: 15, trackingToken: 'abcdefghijklmnop1234', timeline: [] } as unknown as Delivery

describe('TrackPanel', () => {
  it('shows rider, ETA, map, steps and the call button', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({ location: { latitude: 28.62, longitude: 77.32, at: new Date().toISOString() }, riderName: 'Sonu', riderHasLogin: true })))
    render(<TrackPanel d={d} riderPhone="9800000000" />)
    expect((await screen.findByTestId('map')).textContent).toContain('"lat":28.62')
    expect(screen.getByText('15 min')).toBeInTheDocument()
    expect(screen.getByText('Out for Delivery').closest('li')).toHaveClass('on')
    expect(screen.getByRole('link', { name: /Call Rider/ })).toHaveAttribute('href', 'tel:9800000000')
    expect(screen.getByRole('link', { name: /Chat/ }).getAttribute('href')).toContain('919800000000')
    expect(screen.getByText(/km/)).toBeInTheDocument()
  })
})

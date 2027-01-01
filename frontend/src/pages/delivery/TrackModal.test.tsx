import { render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import TrackModal from './TrackModal'
import type { Delivery } from './types'

vi.mock('./LiveMap', () => ({ default: ({ rider, dest }: { rider: unknown; dest: unknown }) => <div data-testid="map">{JSON.stringify({ rider, dest })}</div> }))
afterEach(() => vi.restoreAllMocks())
const d = { id: 'd1', status: 'PICKED_UP', customerName: 'Priya', customerPhone: '98', addressText: 'Sec 18', destLat: 28.6, destLng: 77.3, riderName: 'Sonu', riderType: 'OWN', etaMinutes: 15, timeline: [] } as unknown as Delivery

describe('TrackModal', () => {
  it('shows the map with rider and customer pins and the distance', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({ location: { latitude: 28.62, longitude: 77.32, at: new Date().toISOString() }, riderName: 'Sonu', riderHasLogin: true })))
    render(<TrackModal d={d} />)
    expect((await screen.findByTestId('map')).textContent).toContain('"lat":28.62')
    expect(screen.getByText(/km/)).toBeInTheDocument()
    expect(screen.getByText(/about 15 min away/)).toBeInTheDocument()
  })
})

import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import RiderWhere from './RiderWhere'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s })

describe('RiderWhere', () => {
  it('shows the last place and a map only after it is opened', async () => {
    const f = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ riderName: 'Ravi', location: { latitude: 12.97, longitude: 77.59, at: new Date().toISOString() } }))
    render(<RiderWhere deliveryId="d1" />)
    expect(f).not.toHaveBeenCalled()
    await userEvent.click(screen.getByText('Where is the rider?'))
    expect(await screen.findByText(/was last seen/)).toHaveTextContent('Ravi')
    expect(screen.getByTitle('Rider position').getAttribute('src')).toContain('marker=12.97,77.59')
    expect(screen.getByRole('link', { name: 'Open in Google Maps' })).toBeInTheDocument()
  })
  it('explains what to do when there is no location yet', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json({ riderName: 'Ravi', location: null }))
    render(<RiderWhere deliveryId="d1" />)
    await userEvent.click(screen.getByText('Where is the rider?'))
    expect(await screen.findByText(/No location yet/)).toHaveTextContent('Start sharing location')
    expect(screen.queryByTitle('Rider position')).toBeNull()
  })
})

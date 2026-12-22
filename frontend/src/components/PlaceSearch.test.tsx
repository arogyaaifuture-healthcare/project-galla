import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PlaceSearch from './PlaceSearch'

afterEach(() => vi.unstubAllGlobals())
describe('PlaceSearch', () => {
  it('searches only when asked, lists places and hands back latitude, longitude and the name', async () => {
    const fetchMock = vi.fn(async () => ({ ok: true, json: async () => [{ place_id: 1, display_name: 'Spice Hub, Indiranagar, Bengaluru', lat: '12.97194', lon: '77.64120' }] }))
    vi.stubGlobal('fetch', fetchMock)
    const onPick = vi.fn()
    render(<PlaceSearch label="Find your restaurant" onPick={onPick} />)
    await userEvent.type(screen.getByLabelText('Find your restaurant'), 'Spice Hub')
    expect(fetchMock).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Search place' }))
    expect(String((fetchMock.mock.calls[0] as unknown[])[0])).toContain('q=Spice%20Hub')
    await userEvent.click(await screen.findByRole('button', { name: /Spice Hub, Indiranagar/ }))
    expect(onPick).toHaveBeenCalledWith('12.971940, 77.641200', 'Spice Hub, Indiranagar, Bengaluru')
  })
  it('explains short text, no result and an unreachable search', async () => {
    render(<PlaceSearch label="Find" onPick={() => undefined} />)
    await userEvent.type(screen.getByLabelText('Find'), 'ab'); await userEvent.click(screen.getByRole('button', { name: 'Search place' }))
    expect(screen.getByRole('alert')).toHaveTextContent('at least 3 letters')
    vi.stubGlobal('fetch', vi.fn(async () => ({ ok: true, json: async () => [] })))
    await userEvent.type(screen.getByLabelText('Find'), 'c'); await userEvent.click(screen.getByRole('button', { name: 'Search place' }))
    expect(await screen.findByText(/No place found/)).toBeInTheDocument()
    vi.stubGlobal('fetch', vi.fn(async () => { throw new Error('offline') }))
    await userEvent.click(screen.getByRole('button', { name: 'Search place' }))
    expect(await screen.findByText(/not reachable/)).toBeInTheDocument()
  })
})

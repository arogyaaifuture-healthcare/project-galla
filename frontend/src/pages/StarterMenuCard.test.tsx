import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import StarterMenuCard from './StarterMenuCard'
import * as lib from '../lib/api'

const list = [
  { key: 'dhaba', title: 'Dhaba / Indian restaurant', description: 'Tandoor, curries and more.', note: 'Check every price.', categories: 10, items: 116, categoryNames: ['Roti & Naan', 'Chinese'] },
  { key: 'pizza', title: 'Pizza shop', description: 'Pizzas in three sizes.', note: 'Prices include taxes.', categories: 5, items: 23, categoryNames: ['Classic Range'] },
]
afterEach(() => vi.restoreAllMocks())
function mock(calls: string[], result: unknown) {
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    calls.push((init?.method ?? 'GET') + ' ' + p)
    return Promise.resolve((p === '/starter-menus' ? list : result) as never)
  })
}

describe('StarterMenuCard', () => {
  it('offers both menus on an empty menu and adds the chosen one', async () => {
    const calls: string[] = []; const applied = vi.fn(); mock(calls, { key: 'pizza', categoriesCreated: 5, itemsCreated: 23, itemsSkipped: 0 })
    render(<StarterMenuCard outletId="o1" hasItems={false} onApplied={applied} />)
    expect(await screen.findByText(/Your menu is empty/)).toBeInTheDocument()
    expect(screen.getByText('Dhaba / Indian restaurant')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Add the Pizza shop menu' }))
    await waitFor(() => expect(calls).toContain('POST /starter-menus/pizza/apply?outletId=o1'))
    expect(await screen.findByRole('status')).toHaveTextContent('Added 23 items')
    expect(applied).toHaveBeenCalled()
  })

  it('says so when everything is already on the menu, and is tucked away once the menu has items', async () => {
    const calls: string[] = []; mock(calls, { key: 'dhaba', categoriesCreated: 0, itemsCreated: 0, itemsSkipped: 116 })
    const { container } = render(<StarterMenuCard outletId="o1" hasItems onApplied={() => {}} />)
    await screen.findByText('Add a ready-made menu')
    expect(container.querySelector('details')).not.toHaveAttribute('open')
    await userEvent.click(screen.getByText('Add a ready-made menu'))
    await userEvent.click(screen.getByRole('button', { name: 'Add the Dhaba / Indian restaurant menu' }))
    expect(await screen.findByRole('status')).toHaveTextContent('Nothing new to add: all 116 items')
  })

  it('shows an error without adding anything', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string) => (p === '/starter-menus' ? Promise.resolve(list as never) : Promise.reject(new lib.ApiError(404, 'NOT_FOUND', 'Outlet not found'))))
    render(<StarterMenuCard outletId="o1" hasItems={false} onApplied={() => {}} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Add the Pizza shop menu' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Outlet not found')
  })
})

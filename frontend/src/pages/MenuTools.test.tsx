import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import MenuTools from './MenuTools'
import * as lib from '../lib/api'

afterEach(() => vi.restoreAllMocks())

function mockMenu() {
  const items = Array.from({ length: 12 }, (_, index) => ({
    id: `i${index + 1}`,
    name: `Item ${String(index + 1).padStart(2, '0')}`,
    shortCode: `CODE${index + 1}`,
    basePrice: '20.00',
    foodType: index === 11 ? 'NA' : index % 3 === 0 ? 'VEG' : index % 3 === 1 ? 'NON_VEG' : 'EGG',
  }))
  const posItems = items.slice(0, 11).map((item, index) => ({
    id: item.id,
    taxProfileId: null,
    stationId: null,
    variants: [],
    groupIds: [],
    soldRecently: index === 10 ? 8 : index === 5 ? 3 : 0,
  }))
  const api = vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
    if (init?.method === 'PUT') return Promise.resolve(undefined as never)
    if (path === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
    if (path.startsWith('/menu/items?')) return Promise.resolve(items as never)
    if (path.startsWith('/catalog/pos?')) return Promise.resolve({ items: posItems, groups: [] } as never)
    if (path === '/tax-profiles') return Promise.resolve([{ id: 'tax1', name: 'GST', active: true }] as never)
    return Promise.resolve([] as never)
  })
  return api
}

describe('Menu tools item configuration', () => {
  it('paginates items, resets the page when searching, and allows assigning a matching item', async () => {
    const api = mockMenu()
    render(<MenuTools />)
    const table = await screen.findByRole('region', { name: 'Item assignment table' })
    expect(within(table).getByText('Item 01')).toBeInTheDocument()
    expect(within(table).queryByText('Item 06')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(within(table).getByText('Item 06')).toBeInTheDocument()

    await userEvent.type(screen.getByRole('searchbox', { name: 'Search item settings' }), 'code12')
    expect(within(table).getByText('Item 12')).toBeInTheDocument()
    expect(screen.getByText('Showing 1–1 of 1')).toBeInTheDocument()
    await userEvent.selectOptions(within(table).getByLabelText('Tax for Item 12'), 'tax1')
    await waitFor(() => expect(api).toHaveBeenCalledWith('/menu/items/i12/assignment', expect.objectContaining({
      method: 'PUT',
      body: JSON.stringify({ taxProfileId: 'tax1', stationId: null }),
    })))
  })

  it('filters by food type, keeps unclassified items in All, and handles no matches', async () => {
    mockMenu()
    render(<MenuTools />)
    await screen.findByText('Item 01')
    await userEvent.click(screen.getByRole('button', { name: 'Next page' }))
    await userEvent.click(screen.getByRole('button', { name: 'Veg' }))
    const table = screen.getByRole('region', { name: 'Item assignment table' })
    expect(within(table).getByText('Item 01')).toBeInTheDocument()
    expect(within(table).queryByText('Item 02')).not.toBeInTheDocument()
    expect(screen.getByText('Showing 1–4 of 4')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Non-Veg' }))
    expect(within(table).getByText('Item 02')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Egg' }))
    expect(within(table).getByText('Item 03')).toBeInTheDocument()
    await userEvent.type(screen.getByRole('searchbox', { name: 'Search item settings' }), 'missing')
    expect(screen.getByText('No matching items')).toBeInTheDocument()
    await userEvent.clear(screen.getByRole('searchbox', { name: 'Search item settings' }))
    await userEvent.click(screen.getByRole('button', { name: 'All' }))
    await userEvent.click(screen.getByRole('button', { name: 'Page 3' }))
    expect(screen.getByText('Item 12')).toBeInTheDocument()
  })

  it('sorts Popular using the actual recent order counts, leaving missing catalog items last', async () => {
    mockMenu()
    render(<MenuTools />)
    await screen.findByText('Item 01')
    await userEvent.click(screen.getByRole('button', { name: 'Popular' }))
    const rows = within(screen.getByRole('region', { name: 'Item assignment table' })).getAllByRole('row')
    expect(rows[1]).toHaveTextContent('Item 11')
    expect(rows[2]).toHaveTextContent('Item 06')
    expect(screen.getByText(/Sorted by orders in the last 30 days/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Page 3' }))
    expect(screen.getByText('Item 12')).toBeInTheDocument()
  })
  it('refuses a picture in the spreadsheet box and points to Photo to menu', async () => {
    mockMenu()
    render(<MenuTools />)
    await screen.findByRole('region', { name: 'Item assignment table' })
    const input = screen.getByLabelText('CSV file') as HTMLInputElement
    const pic = new File(['x'], 'menu.jpeg', { type: 'image/jpeg' })
    await userEvent.upload(input, pic, { applyAccept: false })
    expect(await screen.findByRole('alert')).toHaveTextContent('use Photo to menu above')
    expect(screen.getByRole('button', { name: 'Import' })).toBeDisabled()
  })
})

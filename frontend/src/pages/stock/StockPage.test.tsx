import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import StockPage, { qty } from './StockPage'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const row = (o: object = {}) => ({ id: 'i1', name: 'Paneer', itemKind: 'RAW', baseUnit: 'g', purchaseUnit: 'kg', purchaseToBase: '1000', onHand: '1500.0000', avgCost: '0.3', avgCostKnown: true, value: '450.00', reorderLevel: '2000.0000', low: true, negative: false, trackStock: true, active: true, ...o })
const units = [{ code: 'g', name: 'gram', family: 'MASS' }, { code: 'kg', name: 'kilogram', family: 'MASS' }, { code: 'pcs', name: 'piece', family: 'COUNT' }]

function mock(posts: { path: string; body: unknown }[]) {
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    if (init?.method === 'POST') { posts.push({ path: p, body: JSON.parse(String(init.body)) }); return Promise.resolve({} as never) }
    if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
    if (p === '/inventory/units') return Promise.resolve(units as never)
    if (p.startsWith('/inventory/items?')) return Promise.resolve([row()] as never)
    if (p.startsWith('/inventory/summary')) return Promise.resolve({ items: 1, lowStock: 1, negative: 0, value: '450.00' } as never)
    if (p.startsWith('/inventory/adjustments')) return Promise.resolve([] as never)
    return Promise.resolve([] as never)
  })
}

describe('Stock page', () => {
  it('formats big quantities as kg and litres', () => {
    expect(qty('1500', 'g')).toBe('1.5 kg'); expect(qty('250', 'g')).toBe('250 g'); expect(qty('2500', 'ml')).toBe('2.5 l'); expect(qty('3', 'pcs')).toBe('3 pcs')
  })
  it('lists stock with a Low chip and the worth', async () => {
    mock([])
    render(<StockPage />)
    expect(await screen.findByText('Paneer')).toBeInTheDocument()
    expect(screen.getByText(/Low/, { selector: '.chip' })).toBeInTheDocument()
    expect(screen.getByText('1.5 kg')).toBeInTheDocument()
    expect(screen.getByText(/1 running low/)).toBeInTheDocument()
  })
  it('records wastage with the item, outlet and reason', async () => {
    const posts: { path: string; body: unknown }[] = []; mock(posts)
    render(<StockPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'Wastage' }))
    const dlg = screen.getByRole('dialog', { name: 'Record wastage' })
    await userEvent.type(within(dlg).getByLabelText('Quantity'), '200')
    await userEvent.selectOptions(within(dlg).getByLabelText('Unit'), 'g')
    await userEvent.click(within(dlg).getByRole('button', { name: 'Save' }))
    expect(posts[0].path).toBe('/inventory/wastage')
    expect(posts[0].body).toMatchObject({ outletId: 'o1', stockItemId: 'i1', quantity: 200, unit: 'g', reasonCode: 'SPOILAGE' })
  })
  it('shows the server message when a save is refused', async () => {
    mock([])
    render(<StockPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'Opening stock' }))
    vi.spyOn(lib, 'api').mockRejectedValue(new lib.ApiError(409, 'OPENING_ALREADY_SET', 'This item already has stock records.'))
    const dlg = screen.getByRole('dialog', { name: 'Opening stock' })
    await userEvent.type(within(dlg).getByLabelText('Quantity'), '5')
    await userEvent.type(within(dlg).getByLabelText(/Price you paid/), '80')
    await userEvent.click(within(dlg).getByRole('button', { name: 'Save' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('already has stock records')
  })
})

import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import PhotoToStock from './PhotoToStock'
import { ApiError } from '../../lib/api'

const api = vi.fn()
vi.mock('../../lib/api', async (orig) => ({ ...(await orig<typeof import('../../lib/api')>()), api: (...a: unknown[]) => api(...a) }))
vi.mock('../../lib/resizeImage', () => ({ shrinkToJpeg: async () => new Blob(['x'], { type: 'image/jpeg' }) }))
vi.mock('../../lib/pdfPages', () => ({ pdfToJpegPages: async () => [new Blob(['x'], { type: 'image/jpeg' })] }))

const units = [
  { code: 'g', name: 'gram', family: 'MASS', baseCode: 'g' }, { code: 'kg', name: 'kilogram', family: 'MASS', baseCode: 'g' },
  { code: 'pcs', name: 'piece', family: 'COUNT', baseCode: 'pcs' }, { code: 'crate', name: 'crate', family: 'PACK', baseCode: null },
]
const have = [
  { id: 's1', name: 'Paneer', baseUnit: 'g', purchaseUnit: 'kg', onHand: '2000', avgCostKnown: true, active: true, trackStock: true },
  { id: 's2', name: 'Onion', baseUnit: 'g', purchaseUnit: 'kg', onHand: '0', avgCostKnown: false, active: true, trackStock: true },
  { id: 's3', name: 'Eggs', baseUnit: 'pcs', purchaseUnit: 'pcs', onHand: '30', avgCostKnown: true, active: true, trackStock: true },
]
const paper = () => new File(['x'], 'stock.jpg', { type: 'image/jpeg' })
type Call = { path: string; body: Record<string, unknown> }

function setup(draft: unknown, openingFails = false) {
  const calls: Call[] = []
  api.mockImplementation((p: string, i?: RequestInit) => {
    if (p === '/inventory/photo-import/status') return Promise.resolve({ available: true })
    if (p === '/inventory/units') return Promise.resolve(units)
    if (p.startsWith('/inventory/items?')) return Promise.resolve(have)
    if (p === '/inventory/photo-import') return Promise.resolve(draft)
    if (p === '/inventory/items') { calls.push({ path: p, body: JSON.parse(String(i?.body)) }); return Promise.resolve({ id: 'new1' }) }
    if (p === '/inventory/opening' && openingFails) return Promise.reject(new ApiError(409, 'OPENING_ALREADY_SET', 'This item already has stock records.'))
    calls.push({ path: p, body: JSON.parse(String(i?.body)) }); return Promise.resolve({})
  })
  return calls
}

describe('PhotoToStock', () => {
  beforeEach(() => { api.mockReset() })

  it('says plainly when the AI helper is off', async () => {
    api.mockResolvedValue({ available: false })
    render(<PhotoToStock outletId="o1" onDone={() => undefined} />)
    expect(await screen.findByText(/not switched on for this server/)).toBeInTheDocument()
  })

  it('makes new items with their stock and adds stock to items you already have', async () => {
    const calls = setup({ lineCount: 3, lines: [
      { name: 'Paneer', quantity: 5, unit: 'kg', unitPrice: 320 },
      { name: 'Tomato', quantity: 10, unit: 'kg', unitPrice: null },
      { name: 'Eggs', quantity: 2, unit: 'crate', unitPrice: 180 },
    ] })
    const onDone = vi.fn()
    render(<PhotoToStock outletId="o1" onDone={onDone} />)
    await userEvent.upload(await screen.findByLabelText(/Stock paper/), paper())
    expect(await screen.findByDisplayValue('Tomato')).toBeInTheDocument()
    expect(screen.getByText(/Unit does not fit/)).toBeInTheDocument()
    expect(screen.getByLabelText('Add Eggs')).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'Add 1 new item and add stock to 1' }))
    expect(await screen.findByText('Added 1 new item, added stock to 1 item.')).toBeInTheDocument()
    expect(calls).toEqual([
      { path: '/inventory/adjustments', body: { outletId: 'o1', stockItemId: 's1', quantity: '5', unit: 'kg', reasonCode: 'FOUND_STOCK', note: 'Added from a stock paper' } },
      { path: '/inventory/items', body: { name: 'Tomato', itemKind: 'RAW', baseUnit: 'g', purchaseUnit: 'kg' } },
      { path: '/inventory/opening', body: { outletId: 'o1', stockItemId: 'new1', quantity: '10', unit: 'kg', unitPrice: 0 } },
    ])
    expect(onDone).toHaveBeenCalled()
  })

  it('sets opening stock for an item with no stock yet, and falls back to an adjustment when it already has records', async () => {
    const calls = setup({ lineCount: 1, lines: [{ name: 'Onion', quantity: 4, unit: 'kg', unitPrice: 40 }] })
    render(<PhotoToStock outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText(/Stock paper/), paper())
    await userEvent.click(await screen.findByRole('button', { name: 'Add stock to 1 item' }))
    await screen.findByText('Added stock to 1 item.')
    expect(calls).toEqual([{ path: '/inventory/opening', body: { outletId: 'o1', stockItemId: 's2', quantity: '4', unit: 'kg', unitPrice: 40 } }])
    api.mockReset()
    const again = setup({ lineCount: 1, lines: [{ name: 'Onion', quantity: 4, unit: 'kg', unitPrice: 40 }] }, true)
    render(<PhotoToStock outletId="o1" onDone={() => undefined} />)
    await userEvent.upload((await screen.findAllByLabelText(/Stock paper/))[1], paper())
    await userEvent.click((await screen.findAllByRole('button', { name: 'Add stock to 1 item' }))[0])
    await waitFor(() => expect(again.some((c) => c.path === '/inventory/adjustments')).toBe(true))
  })

  it('never makes a new item for a line with no unit and blocks saving until one is chosen', async () => {
    setup({ lineCount: 1, lines: [{ name: 'Flour', quantity: 3, unit: '', unitPrice: null, check: true }] })
    render(<PhotoToStock outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText(/Stock paper/), paper())
    expect(await screen.findByText('Choose the unit first')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Tick the lines to add' })).toBeDisabled()
  })

  it('reports lines that could not be saved and keeps them for another try', async () => {
    api.mockImplementation((p: string, i?: RequestInit) => {
      if (p === '/inventory/photo-import/status') return Promise.resolve({ available: true })
      if (p === '/inventory/units') return Promise.resolve(units)
      if (p.startsWith('/inventory/items?')) return Promise.resolve(have)
      if (p === '/inventory/photo-import') return Promise.resolve({ lineCount: 1, lines: [{ name: 'Paneer', quantity: 5, unit: 'kg', unitPrice: null }] })
      void i; return Promise.reject(new ApiError(422, 'BAD', 'Quantity is too large.'))
    })
    render(<PhotoToStock outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText(/Stock paper/), paper())
    await userEvent.click(await screen.findByRole('button', { name: 'Add stock to 1 item' }))
    expect(await screen.findByText(/These were not saved: Paneer \(Quantity is too large\.\)/)).toBeInTheDocument()
    expect(screen.getByLabelText('Add Paneer')).toBeInTheDocument()
  })

  it('shows the server message when the paper cannot be read', async () => {
    api.mockImplementation((p: string) => p === '/inventory/photo-import/status' ? Promise.resolve({ available: true }) : p === '/inventory/units' ? Promise.resolve(units) : p === '/inventory/photo-import' ? Promise.reject(new ApiError(422, 'STOCK_NOT_READ', 'We could not read that paper. Try a clearer, closer photo.')) : Promise.resolve(have))
    render(<PhotoToStock outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText(/Stock paper/), paper())
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('Try a clearer, closer photo'))
  })
})

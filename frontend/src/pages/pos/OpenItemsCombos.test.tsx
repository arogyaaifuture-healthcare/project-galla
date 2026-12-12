import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import OpenItemDialog from './OpenItemDialog'
import ComboEditor from '../ComboEditor'
import ExtrasCard from '../ExtrasCard'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())

describe('open item dialog', () => {
  it('needs a name and a price, offers tax and station, and sends exactly what was typed', async () => {
    vi.spyOn(lib, 'api').mockImplementation((path: string) => {
      if (path === '/tax-profiles') return Promise.resolve([{ id: 't1', name: 'GST 5', active: true }, { id: 't2', name: 'Old', active: false }] as never)
      if (path.startsWith('/stations')) return Promise.resolve([{ id: 's1', name: 'Bar', active: true }] as never)
      return Promise.reject(new Error('unexpected ' + path))
    })
    const onAdd = vi.fn()
    render(<OpenItemDialog outletId="o1" busy={false} onAdd={onAdd} onCancel={vi.fn()} />)
    const add = screen.getByRole('button', { name: 'Add to order' })
    expect(add).toBeDisabled()
    await userEvent.type(screen.getByLabelText('Name'), '  Special lassi ')
    await userEvent.type(screen.getByLabelText('Price (₹)'), '0')
    expect(add).toBeDisabled()
    await userEvent.clear(screen.getByLabelText('Price (₹)')); await userEvent.type(screen.getByLabelText('Price (₹)'), '120.50')
    await screen.findByRole('option', { name: 'GST 5' })
    expect(screen.queryByRole('option', { name: 'Old' })).toBeNull()
    await userEvent.selectOptions(screen.getByLabelText('Tax'), 't1'); await userEvent.selectOptions(screen.getByLabelText('Kitchen station'), 's1')
    await userEvent.click(add)
    expect(onAdd).toHaveBeenCalledWith({ name: 'Special lassi', price: '120.50', quantity: '1', taxProfileId: 't1', stationId: 's1' })
  })
  it('still works when the staff member cannot read the tax and station lists, and shows a server refusal', async () => {
    vi.spyOn(lib, 'api').mockRejectedValue(new lib.ApiError(403, 'FORBIDDEN', 'No'))
    render(<OpenItemDialog outletId="o1" busy={false} error="You are not allowed to add open items. Ask a manager." onAdd={vi.fn()} onCancel={vi.fn()} />)
    expect(screen.getByRole('alert')).toHaveTextContent('Ask a manager')
    await userEvent.type(screen.getByLabelText('Name'), 'Tea'); await userEvent.type(screen.getByLabelText('Price (₹)'), '10')
    expect(screen.getByRole('button', { name: 'Add to order' })).toBeEnabled()
  })
})

describe('combo editor', () => {
  const all = [{ id: 'c1', name: 'Meal', variants: [] }, { id: 'a', name: 'Paneer', variants: [{ id: 'v1', name: 'Full' }] }, { id: 'b', name: 'Naan', variants: [] }, { id: 'x', name: 'Other combo', itemKind: 'COMBO', variants: [] }]
  it('lists parts, never offers another combo or itself, and saves the parts', async () => {
    const calls: { path: string; init?: RequestInit }[] = []
    vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
      calls.push({ path, init })
      if (!init?.method) return Promise.resolve({ combo: false, price: '300.00', partsListTotal: '0.00', parts: [] } as never)
      return Promise.resolve({} as never)
    })
    const saved = vi.fn(); const close = vi.fn()
    render(<ComboEditor item={{ id: 'c1', name: 'Meal', basePrice: '300.00' }} all={all} onClose={close} onSaved={saved} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Add part' }))
    expect(screen.getByRole('button', { name: 'Save combo' })).toBeDisabled()
    expect(screen.queryByRole('option', { name: 'Other combo' })).toBeNull()
    expect(screen.queryByRole('option', { name: 'Meal' })).toBeNull()
    await userEvent.selectOptions(screen.getByLabelText('Part 1'), 'a')
    await userEvent.selectOptions(screen.getByLabelText('Size of part 1'), 'v1')
    await userEvent.clear(screen.getByLabelText('Quantity of part 1')); await userEvent.type(screen.getByLabelText('Quantity of part 1'), '2')
    await userEvent.click(screen.getByRole('button', { name: 'Save combo' }))
    await waitFor(() => expect(saved).toHaveBeenCalled())
    const put = calls.find((c) => c.init?.method === 'PUT')!
    expect(put.path).toBe('/menu/items/c1/combo')
    expect(JSON.parse(String(put.init!.body))).toEqual({ parts: [{ itemId: 'a', variantId: 'v1', quantity: '2' }] })
    expect(close).toHaveBeenCalled()
  })
  it('turns a combo back into a normal item and shows a server refusal', async () => {
    const m = vi.spyOn(lib, 'api').mockImplementation((_p: string, init?: RequestInit) => {
      if (!init?.method) return Promise.resolve({ combo: true, price: '300.00', partsListTotal: '350.00', parts: [{ itemId: 'b', variantId: null, quantity: '1' }] } as never)
      return Promise.reject(new lib.ApiError(422, 'COMBO_NESTING_NOT_ALLOWED', 'A combo cannot contain another combo.'))
    })
    render(<ComboEditor item={{ id: 'c1', name: 'Meal', basePrice: '300.00' }} all={all} onClose={vi.fn()} onSaved={vi.fn()} />)
    expect(await screen.findByText(/parts at menu prices/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Make it a normal item' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('cannot contain another combo')
    expect(m).toHaveBeenCalledWith('/menu/items/c1/combo', { method: 'DELETE' })
  })
})

describe('extras card', () => {
  it('shows packaging and open items even when nothing else is there', () => {
    render(<ExtrasCard extras={{ ncBills: 0, ncListValue: '0.00', ncTaxLiability: '0.00', ncByReason: [], couponsByCode: [], couponBills: 0, couponDiscount: '0.00', tipsTotal: '0.00', tipsCash: '0.00', tipsOther: '0.00', packagingTotal: '42.00', openItemLines: 1, openItemsValue: '240.00', openItems: [{ name: 'Special lassi', quantity: '2', amount: '240.00' }] } as never} />)
    expect(screen.getByText('Packaging charges')).toBeInTheDocument()
    expect(screen.getByText(/Special lassi ×2/)).toBeInTheDocument()
  })
})

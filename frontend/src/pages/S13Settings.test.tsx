import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import MenuPage from './MenuPage'
import OutletPage from './OutletPage'
import BillSheet from './pos/BillSheet'
import type { Bill } from './pos/types'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
const session = (role: string) => ({ accessToken: 't', expiresInSeconds: 900, user: { id: 'u', tenantId: 't', name: 'N', email: 'n@x.io', role, mustChangePassword: false } })

describe('S13 menu settings', () => {
  const cats = [{ id: 'c1', name: 'Starters', active: true, sortOrder: 0 }, { id: 'c2', name: 'Drinks', active: true, sortOrder: 1 }]
  const items = [{ id: 'i1', categoryId: 'c1', name: 'Paneer Tikka', basePrice: '220.00', foodType: 'VEG', available: true, version: 1 }, { id: 'i2', categoryId: 'c2', name: 'Masala Chai', basePrice: '30.00', foodType: 'VEG', available: true, version: 1 }]
  function mock() {
    const patches: { url: string; body: Record<string, unknown> }[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      const u = String(url)
      if (init?.method === 'PATCH') {
        const body = JSON.parse(String(init.body)); patches.push({ url: u, body })
        if (u.includes('/menu/items/')) { const it = items.find((x) => u.endsWith(x.id))!; return json({ ...it, ...body, version: it.version + 1 }) }
        const c = cats.find((x) => u.endsWith(x.id))!; return json({ ...c, ...body })
      }
      if (u.endsWith('/outlets')) return json([{ id: 'o1', name: 'Spice Hub' }])
      if (u.includes('/menu/categories')) return json(cats)
      if (u.includes('/menu/items')) return json(items)
      return json([])
    })
    return patches
  }
  it('searches items across categories', async () => {
    mock(); render(<MenuPage session={session('OWNER')} />)
    await screen.findByText('Paneer Tikka')
    await userEvent.type(screen.getByLabelText('Search items'), 'chai')
    expect(screen.queryByText('Paneer Tikka')).not.toBeInTheDocument(); expect(screen.getByText('Masala Chai')).toBeInTheDocument()
  })
  it('paginates menu cards and shows the remaining items on the next page', async () => {
    const manyItems = Array.from({ length: 10 }, (_, index) => ({ id: `i${index + 1}`, categoryId: 'c1', name: `Item ${index + 1}`, basePrice: '20.00', foodType: 'VEG', available: true, version: 1 }))
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => {
      const u = String(url)
      if (u.endsWith('/outlets')) return json([{ id: 'o1', name: 'Spice Hub' }])
      if (u.includes('/menu/categories')) return json([cats[0]])
      if (u.includes('/menu/items')) return json(manyItems)
      return json([])
    })
    render(<MenuPage session={session('OWNER')} />)
    await screen.findByText('Item 1')
    expect(screen.getByText('Item 9')).toBeInTheDocument()
    expect(screen.queryByText('Item 10')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Next page' }))
    expect(await screen.findByText('Item 10')).toBeInTheDocument()
    expect(screen.getByText('Showing 10–10 of 10')).toBeInTheDocument()
  })
  it('switches an item unavailable with the version it saw', async () => {
    const patches = mock(); render(<MenuPage session={session('MANAGER')} />)
    await userEvent.click(await screen.findByLabelText('Available: Paneer Tikka'))
    await waitFor(() => expect(patches).toHaveLength(1))
    expect(patches[0].body).toEqual({ available: false, version: 1 })
    expect(await screen.findByText(/\(unavailable\)/)).toBeInTheDocument()
  })
  it('edits the name and price of an item', async () => {
    const patches = mock(); render(<MenuPage session={session('OWNER')} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Edit Paneer Tikka' }))
    const form = screen.getByRole('form', { name: 'Edit Paneer Tikka' })
    await userEvent.clear(within(form).getByLabelText('Edit amount')); await userEvent.type(within(form).getByLabelText('Edit amount'), '240')
    await userEvent.click(within(form).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(patches).toHaveLength(1))
    expect(patches[0].body).toMatchObject({ name: 'Paneer Tikka', basePrice: '240', version: 1 })
  })
  it('moves a category down by giving both categories their new positions', async () => {
    const patches = mock(); render(<MenuPage session={session('OWNER')} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Move Starters down' }))
    await waitFor(() => expect(patches).toHaveLength(2))
    expect(patches.map((p) => [p.url.split('/').pop(), p.body.sortOrder]).sort()).toEqual([['c1', 1], ['c2', 0]])
  })
  it('lets a cashier look but not change the menu', async () => {
    mock(); render(<MenuPage session={session('CASHIER')} />)
    await screen.findByText('Paneer Tikka')
    expect(screen.queryByLabelText('Available: Paneer Tikka')).not.toBeInTheDocument(); expect(screen.queryByRole('button', { name: /Move/ })).not.toBeInTheDocument()
  })
})

describe('S13 bill preview', () => {
  it('shows the restaurant details on the sample bill and follows what is typed', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => String(url).endsWith('/outlets') ? json([{ id: 'o1' }]) : json({ id: 'o1', name: 'Spice Hub', city: 'Pune', gstin: '27ABCDE1234F1Z5', billFooter: 'Come again', version: 1 }))
    render(<OutletPage canEdit />)
    const preview = await screen.findByLabelText('Bill preview')
    expect(preview).toHaveTextContent('Spice Hub'); expect(preview).toHaveTextContent('GSTIN: 27ABCDE1234F1Z5'); expect(preview).toHaveTextContent('Come again'); expect(preview).toHaveTextContent('Paneer Tikka')
    await userEvent.clear(screen.getByLabelText('Bill footer')); await userEvent.type(screen.getByLabelText('Bill footer'), 'Thank you!')
    await userEvent.clear(screen.getByLabelText('Restaurant / outlet name')); await userEvent.type(screen.getByLabelText('Restaurant / outlet name'), 'New Name')
    expect(screen.getByLabelText('Bill preview')).toHaveTextContent('New Name'); expect(screen.getByLabelText('Bill preview')).toHaveTextContent('Thank you!')
  })
  it('prints payments and change on a paid bill and hides empty details', () => {
    const bill = { id: 'b', orderNo: 4, billNumber: 'B-1', generatedAt: '2026-12-01T10:00:00Z', pricesIncludeTax: true, subtotal: '100.00', discountTotal: '0.00', serviceChargeTotal: '0.00', taxTotal: '0.00', roundOff: '0.00', grandTotal: '100.00', taxSummary: [], lines: [], customerName: null,
      payments: [{ id: 'p', method: 'CASH', amount: '100.00', tenderedAmount: '200.00', changeAmount: '100.00', status: 'CAPTURED', createdAt: '' }] } as unknown as Bill
    render(<BillSheet bill={bill} restaurant="Spice Hub" />)
    const sheet = screen.getByLabelText('Printable bill')
    expect(sheet).toHaveTextContent('Paid by cash'); expect(sheet).toHaveTextContent('Change returned'); expect(sheet).not.toHaveTextContent('GSTIN'); expect(sheet).toHaveTextContent('Thank you, visit again!')
  })
  it('prints the guest name together with the phone number, or the number alone', () => {
    const base = { id: 'b', orderNo: 4, billNumber: 'B-1', generatedAt: '2026-12-01T10:00:00Z', pricesIncludeTax: true, subtotal: '100.00', discountTotal: '0.00', serviceChargeTotal: '0.00', taxTotal: '0.00', roundOff: '0.00', grandTotal: '100.00', taxSummary: [], lines: [], payments: [] }
    const { rerender } = render(<BillSheet bill={{ ...base, customerName: 'Asha', customerPhone: '9876543210' } as unknown as Bill} restaurant="Spice Hub" />)
    expect(screen.getByLabelText('Printable bill')).toHaveTextContent('Guest: Asha · 9876543210')
    rerender(<BillSheet bill={{ ...base, customerName: null, customerPhone: '9876543210' } as unknown as Bill} restaurant="Spice Hub" />)
    expect(screen.getByLabelText('Printable bill')).toHaveTextContent('Guest: 9876543210')
  })
})

import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PurchasesTab from './PurchasesTab'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const stock = [{ id: 's1', name: 'Paneer', purchaseUnit: 'kg' }]
const vendors = [{ id: 'v1', name: 'Fresh Dairy' }]

describe('Buying tab', () => {
  it('saves a new order as a draft in the purchase unit', async () => {
    const calls: { path: string; body: unknown }[] = []
    vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
      if (init?.method === 'POST') { calls.push({ path: p, body: JSON.parse(String(init.body)) }); return Promise.resolve({ id: 'p1' } as never) }
      return Promise.resolve([] as never)
    })
    render(<PurchasesTab outlet="o1" stock={stock} vendors={vendors} />)
    expect(await screen.findByText('No orders yet.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'New order' }))
    await userEvent.type(screen.getByLabelText('Quantity'), '5'); await userEvent.type(screen.getByLabelText('Price per unit'), '84')
    expect(screen.getByText(/Estimated total/)).toHaveTextContent('420')
    await userEvent.click(screen.getByRole('button', { name: 'Save draft' }))
    expect(calls[0].path).toBe('/purchasing/orders')
    expect(calls[0].body).toMatchObject({ outletId: 'o1', vendorId: 'v1', lines: [{ stockItemId: 's1', quantity: '5', unitPrice: '84' }] })
  })
  it('shows what is owed and pays the oldest invoices first', async () => {
    const posts: unknown[] = []
    vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
      if (init?.method === 'POST') { posts.push(JSON.parse(String(init.body))); return Promise.resolve({} as never) }
      if (p.startsWith('/purchasing/payables')) return Promise.resolve({ asOf: '2026-12-14', totalDue: '300.00', vendors: [{ vendorId: 'v1', vendorName: 'Fresh Dairy', balance: '300.00', credits: '0', current: '0', days1to30: '300.00', days31to60: '0', days61plus: '0' }],
        invoices: [{ grnId: 'g1', grnNumber: 'GRN-1', vendorId: 'v1', vendorName: 'Fresh Dairy', invoiceNumber: 'A', balance: '100.00', daysOverdue: 20 }, { grnId: 'g2', grnNumber: 'GRN-2', vendorId: 'v1', vendorName: 'Fresh Dairy', invoiceNumber: 'B', balance: '200.00', daysOverdue: 5 }] } as never)
      return Promise.resolve([] as never)
    })
    render(<PurchasesTab outlet="o1" stock={stock} vendors={vendors} />)
    await userEvent.click(screen.getByRole('button', { name: 'Pay vendors' }))
    expect(await screen.findByText(/You owe/)).toHaveTextContent('300')
    await userEvent.selectOptions(screen.getByLabelText('Vendor'), 'v1')
    await userEvent.type(screen.getByLabelText('Amount'), '150')
    await userEvent.click(screen.getByRole('button', { name: 'Record payment' }))
    expect(posts[0]).toMatchObject({ vendorId: 'v1', amount: '150', allocations: [{ grnId: 'g1', amount: '100.00' }, { grnId: 'g2', amount: '50.00' }] })
  })
})

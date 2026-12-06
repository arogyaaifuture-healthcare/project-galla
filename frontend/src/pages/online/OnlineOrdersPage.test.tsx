import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import OnlineOrdersPage from './OnlineOrdersPage'

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
afterEach(() => vi.restoreAllMocks())

const line = (over = {}) => ({ externalItemId: 'p1', externalVariantId: '', name: 'Butter Naan', quantity: '2', unitPrice: '120.50', mapping: 'MAPPED', ...over })
const order = (over = {}) => ({ id: 'e1', accountId: 'a1', accountName: 'Zomato - HSR', provider: 'zomato', externalOrderId: 'Z-1001', status: 'MAPPED', receivedAt: '2026-12-06T09:00:00Z', acceptBy: new Date(Date.now() + 120_000).toISOString(),
  autoAccepted: false, paymentMode: 'PREPAID', providerOrderTotal: '241.00', note: 'no onion', lines: [line()], version: 0, ...over })

describe('Online orders', () => {
  it('shows a waiting Zomato order and accepts it into the kitchen', async () => {
    const calls: { url: string; method: string }[] = []
    let current = order()
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u); const method = init?.method ?? 'GET'; calls.push({ url, method })
      if (method === 'POST' && url.endsWith('/accept')) { current = order({ status: 'ACCEPTED', orderId: 'o1' }); return json(current) }
      if (url.endsWith('/integrations/orders/e1')) return json({ order: current, events: [{ id: 1, direction: 'INBOUND', status: 'RECEIVED', occurredAt: '2026-12-06T09:00:00Z' }] })
      if (url.endsWith('/integrations/orders')) return json([current])
      return json([])
    })
    render(<OnlineOrdersPage canManage canAct />)
    expect(await screen.findByText('Zomato')).toBeInTheDocument()
    expect(screen.getByText('Ready to accept')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /Zomato/ }))
    const detail = await screen.findByRole('article', { name: 'Order details' })
    expect(within(detail).getByText(/no onion/)).toBeInTheDocument()
    await userEvent.click(within(detail).getByRole('button', { name: 'Accept and send to kitchen' }))
    expect(await within(await screen.findByRole('article', { name: 'Order details' })).findByText('Accepted')).toBeInTheDocument()
    expect(calls.some((c) => c.method === 'POST' && c.url.endsWith('/integrations/orders/e1/accept'))).toBe(true)
  })

  it('sends an order with an unmapped item to mapping and lets a reason be given for a reject', async () => {
    let rejected: unknown = null
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u); const method = init?.method ?? 'GET'
      const o = order({ provider: 'swiggy', status: 'NEEDS_MAPPING', lines: [line({ mapping: 'UNMAPPED' })] })
      if (method === 'POST' && url.endsWith('/reject')) { rejected = JSON.parse(init!.body as string); return json({ ...o, status: 'REJECTED', rejectReason: 'Busy' }) }
      if (url.endsWith('/integrations/orders/e1')) return json({ order: o, events: [] })
      if (url.endsWith('/integrations/orders')) return json([o])
      return json([])
    })
    render(<OnlineOrdersPage canManage canAct />)
    await userEvent.click(await screen.findByRole('button', { name: /Swiggy/ }))
    expect(await screen.findByText('Not mapped')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Map the items first' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Accept and send to kitchen' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Reject…' }))
    await userEvent.type(screen.getByLabelText('Reason for rejecting'), ' Busy ')
    await userEvent.click(screen.getByRole('button', { name: 'Reject order' }))
    await vi.waitFor(() => expect(rejected).toEqual({ reason: 'Busy' }))
  })

  it('hides mapping and stores from staff who cannot manage them', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => json([]))
    render(<OnlineOrdersPage canManage={false} canAct />)
    expect(await screen.findByText(/No online orders are waiting/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Item mapping' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Platform stores' })).not.toBeInTheDocument()
  })

  it('adds a Zomato store, never echoing the access details back', async () => {
    let posted: Record<string, unknown> | null = null
    let stores: unknown[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u); const method = init?.method ?? 'GET'
      if (url.endsWith('/outlets')) return json([{ id: 'o1' }])
      if (method === 'POST' && url.endsWith('/integrations/accounts')) { posted = JSON.parse(init!.body as string); stores = [{ id: 'a1', provider: 'zomato', displayName: 'Zomato - HSR', externalStoreId: '123', status: 'ACTIVE', autoAccept: false, storeOpen: true }]; return json(stores[0], 201) }
      if (url.endsWith('/integrations/accounts')) return json(stores)
      return json([])
    })
    render(<OnlineOrdersPage canManage canAct />)
    await userEvent.click(await screen.findByRole('button', { name: 'Platform stores' }))
    expect(await screen.findByText(/cannot flow in from Zomato or Swiggy until the live connection is activated/)).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Name'), 'Zomato - HSR'); await userEvent.type(screen.getByLabelText('Store id on the platform'), '123'); await userEvent.type(screen.getByLabelText('Access details'), 'k-secret')
    await userEvent.click(screen.getByRole('button', { name: 'Add store' }))
    expect(await screen.findByText('Store added.')).toBeInTheDocument()
    expect(posted).toMatchObject({ outletId: 'o1', provider: 'zomato', displayName: 'Zomato - HSR', externalStoreId: '123', credentials: 'k-secret' })
    expect(screen.queryByText('k-secret')).not.toBeInTheDocument()
    expect(await screen.findByRole('cell', { name: 'Zomato' })).toBeInTheDocument()
  })

  it('maps a needed item to a Galla item', async () => {
    let put: Record<string, unknown> | null = null
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u); const method = init?.method ?? 'GET'
      if (url.endsWith('/outlets')) return json([{ id: 'o1' }])
      if (url.includes('/menu/items?')) return json([{ id: 'i1', name: 'Butter Naan' }])
      if (url.includes('/variants')) return json([])
      if (method === 'PUT') { put = JSON.parse(init!.body as string); return json({ id: 'm1' }) }
      if (url.endsWith('/integrations/accounts')) return json([{ id: 'a1', provider: 'swiggy', displayName: 'Swiggy - HSR' }])
      if (url.includes('/mappings/needed')) return json([{ externalItemId: 'p1', externalVariantId: '', name: 'Naan (2 pc)', orders: 3, firstExternalOrderId: 'S-1' }])
      return json([])
    })
    render(<OnlineOrdersPage canManage canAct />)
    await userEvent.click(await screen.findByRole('button', { name: 'Item mapping' }))
    expect(await screen.findByText('Naan (2 pc)')).toBeInTheDocument(); expect(screen.getByText('on 3 orders')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Map' })).toBeDisabled()
    await userEvent.selectOptions(await screen.findByLabelText('Galla item for Naan (2 pc)'), 'i1')
    await userEvent.click(screen.getByRole('button', { name: 'Map' }))
    expect(await screen.findByText(/Saved/)).toBeInTheDocument()
    expect(put).toMatchObject({ accountId: 'a1', externalItemId: 'p1', status: 'MAPPED', menuItemId: 'i1' })
  })
})

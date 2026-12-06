import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import OnlineOrdersPage from './OnlineOrdersPage'

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
afterEach(() => vi.restoreAllMocks())

const report = (over = {}) => ({ accountId: 'a1', accountName: 'Zomato - HSR', from: '2026-12-01', to: '2026-12-07', expected: '400.00', received: '350.00', difference: '-50.00', handedOver: 2, handedOverWithoutSettlement: 1, payoutCount: 1,
  orders: [{ id: 'e1', externalOrderId: 'Z-1', businessDate: '2026-12-02', status: 'HANDED_OVER', platformTotal: '500.00', gallaBillTotal: '480.00', commissionPercent: '20.00', settlementAmount: '400.00' },
    { id: 'e2', externalOrderId: 'Z-2', businessDate: '2026-12-03', status: 'HANDED_OVER', platformTotal: '300.00', gallaBillTotal: '290.00' }],
  manualOrders: [{ externalRef: 'MANUAL-1', businessDate: '2026-12-04', gallaBillTotal: '150.00' }], manualTotal: '150.00', ...over })

function mock(handlers: { onPatch?: (b: unknown) => void; onPayout?: (b: unknown) => void } = {}) {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
    const url = String(u); const method = init?.method ?? 'GET'
    if (method === 'PATCH' && url.endsWith('/settlement')) { handlers.onPatch?.(JSON.parse(init!.body as string)); return json({ id: 'e2', settlementAmount: '280.00' }) }
    if (method === 'POST' && url.endsWith('/integrations/payouts')) { handlers.onPayout?.(JSON.parse(init!.body as string)); return json({ id: 'p1' }, 201) }
    if (url.includes('/integrations/reconciliation')) return json(report())
    if (url.includes('/integrations/payouts')) return json([{ id: 'p1', periodFrom: '2026-12-01', periodTo: '2026-12-07', amountReceived: '350.00', reference: 'UTR1' }])
    if (url.endsWith('/integrations/accounts')) return json([{ id: 'a1', provider: 'zomato', displayName: 'Zomato - HSR' }])
    return json([])
  })
}

describe('Reconciliation', () => {
  it('shows expected, received and the difference and warns about orders with no settlement figure', async () => {
    mock()
    render(<OnlineOrdersPage canManage canAct />)
    await userEvent.click(await screen.findByRole('button', { name: 'Reconciliation' }))
    const summary = await screen.findByRole('group', { name: 'Summary' })
    expect(within(summary).getByText('₹400.00')).toBeInTheDocument(); expect(within(summary).getByText('₹350.00')).toBeInTheDocument(); expect(within(summary).getByText('-₹50.00')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('1 handed-over order has no settlement amount yet')
    expect(screen.getByText('MANUAL-1')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Download CSV' })).toBeEnabled()
  })

  it('enters a settlement figure for an order', async () => {
    let patched: unknown = null
    mock({ onPatch: (b) => { patched = b } })
    render(<OnlineOrdersPage canManage canAct />)
    await userEvent.click(await screen.findByRole('button', { name: 'Reconciliation' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Enter settlement for Z-2' }))
    const form = await screen.findByRole('form', { name: 'Settlement for Z-2' })
    await userEvent.type(within(form).getByLabelText('Settlement amount'), '280')
    await userEvent.click(within(form).getByRole('button', { name: 'Save' }))
    await vi.waitFor(() => expect(patched).toEqual({ settlementAmount: '280' }))
    expect(await screen.findByText('Saved.')).toBeInTheDocument()
  })

  it('saves a payout', async () => {
    let posted: unknown = null
    mock({ onPayout: (b) => { posted = b } })
    render(<OnlineOrdersPage canManage canAct />)
    await userEvent.click(await screen.findByRole('button', { name: 'Reconciliation' }))
    const form = await screen.findByRole('form', { name: 'Add payout' })
    await userEvent.type(within(form).getByLabelText('Period from'), '2026-12-01'); await userEvent.type(within(form).getByLabelText('Period to'), '2026-12-07'); await userEvent.type(within(form).getByLabelText('Amount received'), '350')
    await userEvent.click(within(form).getByRole('button', { name: 'Save payout' }))
    await vi.waitFor(() => expect(posted).toMatchObject({ accountId: 'a1', periodFrom: '2026-12-01', periodTo: '2026-12-07', amountReceived: '350', reference: null }))
    expect(await screen.findByText('Payout saved.')).toBeInTheDocument()
  })

  it('lets staff move an accepted order along', async () => {
    let sent: unknown = null
    const order = { id: 'e1', provider: 'zomato', accountName: 'Zomato - HSR', externalOrderId: 'Z-1', status: 'ACCEPTED', receivedAt: '2026-12-06T09:00:00Z', acceptBy: '2026-12-06T09:03:00Z', paymentMode: 'PREPAID', lines: [] }
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u)
      if ((init?.method ?? 'GET') === 'POST' && url.endsWith('/status')) { sent = JSON.parse(init!.body as string); return json({ ...order, status: 'PREPARING' }) }
      if (url.endsWith('/integrations/orders/e1')) return json({ order, events: [] })
      if (url.endsWith('/integrations/orders')) return json([order])
      return json([])
    })
    render(<OnlineOrdersPage canManage canAct />)
    await userEvent.click(await screen.findByRole('button', { name: 'In kitchen' }))
    await userEvent.click(await screen.findByRole('button', { name: /Zomato/ }))
    await userEvent.click(await screen.findByRole('button', { name: 'Mark preparing' }))
    await vi.waitFor(() => expect(sent).toEqual({ status: 'PREPARING' }))
  })
})

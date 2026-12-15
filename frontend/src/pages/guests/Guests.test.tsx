import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import CustomerPicker from './CustomerPicker'
import GuestsPage from './GuestsPage'
import TokenBoard from './TokenBoard'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s })
const cust = { id: 'c1', name: 'Asha Rao', phone: '+919876543210', email: null, notes: null, legalName: null, gstin: null, creditLimit: '500.00', balance: '120.00', creditAvailable: '380.00', points: 40, visits: 3, spend: '900.00', lastVisit: null }

describe('CustomerPicker', () => {
  it('finds a customer by phone and hands back their details', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const url = String(u).replace(/^.*\/api\/v1/, '')
      if (url.startsWith('/customers?q=')) return json([{ id: 'c1', name: 'Asha Rao', phone: '+919876543210', balance: '120.00', points: 40 }])
      if (url === '/customers/c1') return json({ customer: cust, ledger: [], points: [] })
      return json({}, 404)
    })
    const onPick = vi.fn()
    render(<CustomerPicker onPick={onPick} onCancel={() => {}} />)
    await userEvent.type(screen.getByLabelText(/name or phone/i), '98765')
    expect(await screen.findByText(/owes ₹120.00/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Select' }))
    await waitFor(() => expect(onPick).toHaveBeenCalledWith(expect.objectContaining({ id: 'c1', points: 40 })))
  })
  it('adds a new customer when nobody matches', async () => {
    const sent: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_u, init) => {
      if ((init?.method ?? 'GET') === 'POST') { sent.push(String(init?.body)); return json(cust) }
      return json([])
    })
    const onPick = vi.fn()
    render(<CustomerPicker onPick={onPick} onCancel={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'New customer' }))
    await userEvent.type(screen.getByLabelText('Name'), 'Asha Rao'); await userEvent.type(screen.getByLabelText('Phone'), '9876543210')
    await userEvent.click(screen.getByRole('button', { name: 'Add and select' }))
    await waitFor(() => expect(onPick).toHaveBeenCalled())
    expect(JSON.parse(sent[0])).toEqual({ name: 'Asha Rao', phone: '9876543210' })
  })
})

describe('GuestsPage', () => {
  it('lists customers and switches to the loyalty settings', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const url = String(u).replace(/^.*\/api\/v1/, '')
      if (url === '/outlets') return json([{ id: 'o1' }])
      if (url.startsWith('/customers')) return json([{ id: 'c1', name: 'Asha Rao', phone: '+919876543210', balance: '120.00', points: 40 }])
      if (url === '/loyalty') return json({ enabled: true, spendPerPoint: '100', earnOn: 'GRAND_TOTAL', rupeesPerPoint: '1', minRedeemPoints: 100, maxRedeemPercent: '50', expiryDays: null })
      return json([])
    })
    render(<GuestsPage canManage />)
    expect(await screen.findByText('Asha Rao')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('tab', { name: 'Loyalty points' }))
    expect(await screen.findByLabelText(/give loyalty points/i)).toBeChecked()
  })
})

describe('TokenBoard', () => {
  it('shows preparing and ready tokens', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => {
      const url = String(u).replace(/^.*\/api\/v1/, '')
      if (url === '/outlets') return json([{ id: 'o1' }])
      return json([{ orderId: 'a', label: '#12', state: 'PREPARING', since: '2026-12-15T10:00:00Z' }, { orderId: 'b', label: '#11', state: 'READY', since: '2026-12-15T09:55:00Z' }])
    })
    render(<TokenBoard />)
    expect(await screen.findByText('#12')).toBeInTheDocument()
    expect(screen.getByLabelText('Ready to collect')).toHaveTextContent('#11')
  })
})

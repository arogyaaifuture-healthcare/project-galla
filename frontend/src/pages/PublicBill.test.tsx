import { render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PublicBill from './PublicBill'
import * as lib from '../lib/api'

const data = (over: object = {}) => ({ outlet: { name: 'Spice Hut', addressLines: ['1 Main Rd', 'Pune 411001'], phone: '020 1234', taxLabel: 'GSTIN', taxNo: '27ABCDE1234F1Z5', currencySymbol: '₹' }, billNumber: 'B-7', status: 'PAID', generatedAt: '2026-12-01T10:00:00Z', pricesIncludeTax: false,
  subtotal: '300.00', discountTotal: '0.00', serviceChargeTotal: '0.00', taxes: [{ name: 'CGST', ratePercent: '2.5', amount: '7.50' }], roundOff: '0.00', grandTotal: '307.50', amountPaid: '307.50', paid: true, lines: [{ name: 'Paneer', quantity: '2', unitPrice: '150.00', total: '300.00' }], paidWith: ['UPI'], ...over })
afterEach(() => vi.restoreAllMocks())

describe('PublicBill', () => {
  it('shows the bill, the restaurant and how it was paid', async () => {
    const spy = vi.spyOn(lib, 'api').mockResolvedValue(data() as never)
    render(<PublicBill token="abc_DEF-123" />)
    expect(await screen.findByRole('heading', { name: 'Spice Hut' })).toBeInTheDocument()
    expect(spy).toHaveBeenCalledWith('/public/bills/abc_DEF-123')
    expect(screen.getByText('Paneer')).toBeInTheDocument()
    expect(screen.getByText('₹307.50')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Paid by upi')
    expect(screen.getByRole('button', { name: /Print or save as PDF/ })).toBeInTheDocument()
    expect(screen.queryByText(/Discount/)).not.toBeInTheDocument()
  })
  it('shows a VOID banner for a cancelled bill', async () => {
    vi.spyOn(lib, 'api').mockResolvedValue(data({ status: 'VOID', paid: false }) as never)
    render(<PublicBill token="t" />)
    expect(await screen.findByRole('alert')).toHaveTextContent('VOID')
  })
  it('says the link expired for a 410', async () => {
    vi.spyOn(lib, 'api').mockRejectedValue(new lib.ApiError(410, 'BILL_LINK_EXPIRED', 'x'))
    render(<PublicBill token="t" />)
    expect(await screen.findByRole('heading', { name: /expired/ })).toBeInTheDocument()
  })
  it('asks to retry on a network failure', async () => {
    vi.spyOn(lib, 'api').mockRejectedValue(new lib.ApiError(0, 'NETWORK', 'x'))
    render(<PublicBill token="t" />)
    expect(await screen.findByRole('alert')).toHaveTextContent(/internet/)
  })
})

describe('App routing', () => {
  it('opens the public bill page for /b/<token> without any sign-in', async () => {
    const { default: App } = await import('../App')
    const spy = vi.spyOn(lib, 'api').mockResolvedValue(data() as never)
    window.history.pushState({}, '', '/b/tokenABC123')
    try {
      render(<App />)
      expect(await screen.findByRole('heading', { name: 'Spice Hut' })).toBeInTheDocument()
      expect(spy).toHaveBeenCalledWith('/public/bills/tokenABC123')
    } finally { window.history.pushState({}, '', '/') }
  })
})

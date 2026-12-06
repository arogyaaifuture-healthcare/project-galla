import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import SubscriptionPage from './SubscriptionPage'

afterEach(() => vi.restoreAllMocks())
const base = { status: 'SUSPENDED', planName: 'Standard', cycle: 'MONTHLY', trialEndsAt: null, periodEnd: null, daysLeft: 0, pricingSet: true, priceMonthly: '500.00', priceYearly: '5000.00', accessMode: 'LOCKED', upiConfigured: true, openInvoice: null, pendingClaim: null }
const inv = { id: 'i1', number: 'GL-INV-000001', amount: '500.00', currency: 'INR', cycle: 'MONTHLY', periodStart: '2026-12-01T00:00:00Z', periodEnd: '2027-01-01T00:00:00Z', status: 'DUE', upiUri: 'upi://pay?pa=galla%40okbank&pn=Galla&am=500.00&cu=INR&tn=GL-INV-000001' }
const ok = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })

describe('SubscriptionPage', () => {
  it('shows the QR and the amount once an invoice exists, then accepts the UTR', async () => {
    const calls: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      const u = String(url); calls.push((init?.method ?? 'GET') + ' ' + u)
      if (u.endsWith('/subscription/invoices/i1/claim')) return ok({ id: 'c1', utr: '412345678901', status: 'PENDING' }, 201)
      return ok({ ...base, openInvoice: inv })
    })
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByText('GL-INV-000001')).toBeInTheDocument()
    expect(await screen.findByAltText('UPI payment QR code')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open in UPI app' })).toHaveAttribute('href', inv.upiUri)
    await userEvent.type(screen.getByLabelText(/UTR/), '412345678901')
    await userEvent.click(screen.getByRole('button', { name: 'I have paid' }))
    await waitFor(() => expect(calls.some((c) => c.startsWith('POST') && c.endsWith('/claim'))).toBe(true))
  })
  it('tells staff that only the owner can pay', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(ok(base))
    render(<SubscriptionPage isOwner={false} />)
    expect(await screen.findByText(/Only the restaurant owner can pay/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Pay now' })).toBeNull()
  })
  it('explains when pricing is not set instead of showing a blank page', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(ok({ ...base, pricingSet: false }))
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByText(/Pricing is not available yet/)).toBeInTheDocument()
  })
  it('shows configured billing periods and sends the selected cycle when paying', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      if (init?.method === 'POST') return ok({})
      if (String(url).endsWith('/subscription')) return ok({ ...base, priceQuarterly: '1400.00' })
      return ok([])
    })
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByRole('radio', { name: /Monthly.*1 month/ })).toBeChecked()
    expect(screen.getByRole('radio', { name: /Yearly.*12 months/ })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('radio', { name: /Quarterly.*3 months/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Pay now' }))
    await waitFor(() => expect(fetch.mock.calls.some(([url, init]) => String(url).endsWith('/subscription/invoices') && init?.method === 'POST' && init.body === '{"cycle":"QUARTERLY"}')).toBe(true))
  })
  it('only replaces an open invoice after selecting a different period and confirming', async () => {
    let openInvoice = { ...inv, cycle: 'QUARTERLY', amount: '1400.00', upiUri: 'upi://pay?pa=galla%40okbank&am=1400.00&tn=GL-INV-000001' }
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      if (init?.method === 'POST') {
        openInvoice = { ...openInvoice, number: 'GL-INV-000002', cycle: 'MONTHLY', amount: '500.00', upiUri: 'upi://pay?pa=galla%40okbank&am=500.00&tn=GL-INV-000002' }
        return ok(openInvoice)
      }
      return ok(String(url).endsWith('/subscription') ? { ...base, priceQuarterly: '1400.00', openInvoice } : [])
    })
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByRole('radio', { name: /Quarterly/ })).toBeChecked()
    expect(await screen.findByAltText('UPI payment QR code')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open in UPI app' })).toHaveAttribute('href', openInvoice.upiUri)
    expect(screen.getByRole('button', { name: 'Replace invoice' })).toBeDisabled()
    await userEvent.click(screen.getByRole('radio', { name: /Monthly/ }))
    expect(screen.getByText(/This QR is for the current invoice/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Replace invoice' }))
    expect(confirm).toHaveBeenCalledWith(expect.stringContaining('voids the current invoice'))
    expect(fetch.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
    await userEvent.click(screen.getByRole('button', { name: 'Replace invoice' }))
    expect(await screen.findByText('GL-INV-000002')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open in UPI app' })).toHaveAttribute('href', openInvoice.upiUri)
    expect(await screen.findByAltText('UPI payment QR code')).toBeInTheDocument()
    expect(fetch.mock.calls.some(([, init]) => init?.method === 'POST' && init.body === '{"cycle":"MONTHLY"}')).toBe(true)
    expect(screen.getByRole('radio', { name: /Monthly/ })).toBeChecked()
    expect(screen.getByRole('button', { name: 'Replace invoice' })).toBeDisabled()
  })
  it('hides the old payment QR if refreshing the replacement invoice fails', async () => {
    let openInvoice = inv
    let failReload = false
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      if (init?.method === 'POST') {
        openInvoice = { ...inv, number: 'GL-INV-000002', cycle: 'YEARLY', amount: '5000.00', upiUri: 'upi://pay?pa=galla%40okbank&am=5000.00' }
        failReload = true
        return ok(openInvoice)
      }
      if (String(url).endsWith('/subscription')) {
        if (failReload) { failReload = false; return ok({ message: 'Refresh failed' }, 500) }
        return ok({ ...base, openInvoice })
      }
      return ok([])
    })
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByAltText('UPI payment QR code')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('radio', { name: /Yearly/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Replace invoice' }))
    expect(await screen.findByText('Refresh failed')).toHaveAttribute('role', 'alert')
    expect(screen.queryByRole('link', { name: 'Open in UPI app' })).toBeNull()
    expect(screen.queryByAltText('UPI payment QR code')).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Refresh invoice status' }))
    expect(await screen.findByRole('link', { name: 'Open in UPI app' })).toHaveAttribute('href', openInvoice.upiUri)
  })
  it('confirms a plan change that voids an invoice and hides its QR if refresh fails', async () => {
    const options = [
      { id: 'standard', name: 'Standard', priceMonthly: '500', priceQuarterly: '1400', priceYearly: '5000', maxUsers: 5, maxOutlets: 1, current: true, pending: false },
      { id: 'pro', name: 'Pro', priceMonthly: '1000', priceQuarterly: '2800', priceYearly: '10000', maxUsers: 10, maxOutlets: 2, current: false, pending: false },
    ]
    let changed = false
    let failReload = false
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      if (String(url).endsWith('/subscription/plan') && init?.method === 'POST') { changed = true; failReload = true; return ok({}) }
      if (String(url).endsWith('/subscription/plans')) return ok(options)
      if (String(url).endsWith('/subscription')) {
        if (failReload) { failReload = false; return ok({ message: 'Refresh failed' }, 500) }
        return ok({ ...base, openInvoice: changed ? null : inv })
      }
      return ok([])
    })
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByAltText('UPI payment QR code')).toBeInTheDocument()
    await userEvent.click(await screen.findByRole('button', { name: 'Switch to Pro' }))
    expect(confirm).toHaveBeenCalledWith(expect.stringContaining('void'))
    expect(fetch.mock.calls.some(([, init]) => init?.method === 'POST')).toBe(false)
    await userEvent.click(screen.getByRole('button', { name: 'Switch to Pro' }))
    expect(await screen.findByText('Refresh failed')).toHaveAttribute('role', 'alert')
    expect(screen.queryByRole('link', { name: 'Open in UPI app' })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Refresh invoice status' }))
    expect(await screen.findByRole('button', { name: 'Pay now' })).toBeInTheDocument()
  })
  it('requires a refresh if a submitted payment claim cannot be reloaded', async () => {
    let claimed = false
    let failReload = false
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      if (String(url).endsWith('/claim') && init?.method === 'POST') { claimed = true; failReload = true; return ok({}, 201) }
      if (String(url).endsWith('/subscription')) {
        if (failReload) { failReload = false; return ok({ message: 'Refresh failed' }, 500) }
        return ok({ ...base, openInvoice: inv, pendingClaim: claimed ? { utr: '412345678901', status: 'PENDING' } : null })
      }
      return ok([])
    })
    render(<SubscriptionPage isOwner />)
    await userEvent.type(await screen.findByLabelText(/UTR/), '412345678901')
    await userEvent.click(screen.getByRole('button', { name: 'I have paid' }))
    expect(await screen.findByText('Refresh failed')).toHaveAttribute('role', 'alert')
    expect(screen.queryByRole('link', { name: 'Open in UPI app' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'I have paid' })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Refresh invoice status' }))
    expect(await screen.findByText(/received. We will confirm it shortly/)).toBeInTheDocument()
  })
  it('refreshes an existing invoice when the platform payment details become available', async () => {
    let configured = false
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) =>
      ok(String(url).endsWith('/subscription') ? { ...base, upiConfigured: configured, openInvoice: { ...inv, upiUri: configured ? inv.upiUri : null } } : []))
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByText(/Ask the platform administrator to configure/)).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Open in UPI app' })).toBeNull()
    configured = true
    await userEvent.click(screen.getByRole('button', { name: 'Refresh payment details' }))
    expect(await screen.findByAltText('UPI payment QR code')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open in UPI app' })).toHaveAttribute('href', inv.upiUri)
  })
  it('prevents period changes while a payment claim is pending', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) =>
      ok(String(url).endsWith('/subscription') ? { ...base, priceQuarterly: '1400.00', openInvoice: inv, pendingClaim: { utr: '412345678901', status: 'PENDING' } } : []))
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByText(/billing period cannot be changed while confirmation is pending/)).toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Billing period' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Replace invoice' })).toBeNull()
  })
  it('does not offer an unpriced quarterly period or early renewal', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) =>
      ok(String(url).endsWith('/subscription') ? { ...base, priceQuarterly: '0' } : []))
    const { unmount } = render(<SubscriptionPage isOwner />)
    expect(await screen.findByRole('radio', { name: /Monthly/ })).toBeInTheDocument()
    expect(screen.queryByRole('radio', { name: /Quarterly/ })).toBeNull()
    unmount()
    fetch.mockImplementation(async (url) =>
      ok(String(url).endsWith('/subscription') ? { ...base, status: 'ACTIVE', daysLeft: 8, priceQuarterly: '1400.00' } : []))
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByText(/8 days left/)).toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Billing period' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Pay now' })).toBeNull()
  })
  it('uses the server renewal window instead of assuming seven days', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) =>
      ok(String(url).endsWith('/subscription') ? { ...base, status: 'ACTIVE', daysLeft: 10, renewalAvailable: true } : []))
    const { unmount } = render(<SubscriptionPage isOwner />)
    expect(await screen.findByRole('button', { name: 'Pay now' })).toBeInTheDocument()
    unmount()
    fetch.mockImplementation(async (url) =>
      ok(String(url).endsWith('/subscription') ? { ...base, status: 'ACTIVE', daysLeft: 5, renewalAvailable: false } : []))
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByText(/5 days left/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Pay now' })).toBeNull()
  })
  it('shows an error with retry when the server fails', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(ok({ code: 'INTERNAL', message: 'Something went wrong. Please try again.', details: [] }, 500))
    render(<SubscriptionPage isOwner />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong')
    expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument()
  })
})

import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import UpiPanel from './UpiPanel'
import * as lib from '../../lib/api'
import * as sound from '../../lib/actionSounds'

vi.mock('../../ui/Qr', () => ({ default: ({ value }: { value: string }) => <div data-testid="qr">{value}</div> }))
const acct = (over: object = {}) => ({ id: 'a1', label: 'Counter', isDefault: true, active: true, ...over })
const qr = (over: object = {}) => ({ paymentId: 'p1', qrPayload: 'upi://pay?pa=shop%40okbank&am=231.00', amount: '231.00', expiresAt: new Date(Date.now() + 600_000).toISOString(), accountLabel: 'Counter', payeeName: 'Shop', upiId: 'shop@okbank', ...over })
afterEach(() => vi.restoreAllMocks())

function mock(accounts: unknown[], calls: string[], extra: (p: string) => unknown = () => ({})) {
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    calls.push((init?.method ?? 'GET') + ' ' + p + (init?.body ? ' ' + init.body : ''))
    if (p.startsWith('/payment-accounts')) return Promise.resolve(accounts as never)
    return Promise.resolve(extra(p) as never)
  })
}

describe('UpiPanel', () => {
  it('shows the QR for the balance, then confirms the payment', async () => {
    const play = vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
    const calls: string[] = []; const done = vi.fn().mockResolvedValue(undefined)
    mock([acct()], calls, (p) => (p.endsWith('/upi-qr') ? qr() : {}))
    render(<UpiPanel billId="b1" outletId="o1" remaining="231.00" onDone={done} />)
    await userEvent.click(await screen.findByRole('button', { name: /Show QR for/ }))
    expect(await screen.findByTestId('qr')).toHaveTextContent('upi://pay?pa=shop%40okbank&am=231.00')
    expect(screen.getByText(/Amount to collect/)).toHaveTextContent('231.00')
    expect(screen.getByText(/only after your bank or UPI app shows the credit/)).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText(/UPI reference/), 'UTR1')
    await userEvent.click(screen.getByRole('button', { name: 'Payment received' }))
    await waitFor(() => expect(done).toHaveBeenCalled())
    expect(play).toHaveBeenCalledWith('payment')
    expect(calls).toContain('POST /bills/b1/upi-qr {"paymentAccountId":"a1"}')
    expect(calls).toContain('POST /payments/p1/confirm {"reference":"UTR1"}')
  })

  it('lets the cashier pick an account and cancel the QR', async () => {
    const calls: string[] = []
    mock([acct(), acct({ id: 'a2', label: 'Owner phone', isDefault: false })], calls, (p) => (p.endsWith('/upi-qr') ? qr() : {}))
    render(<UpiPanel billId="b1" outletId="o1" remaining="231.00" onDone={vi.fn()} />)
    await userEvent.selectOptions(await screen.findByLabelText('Pay to'), 'a2')
    await userEvent.click(screen.getByRole('button', { name: /Show QR for/ }))
    await screen.findByTestId('qr')
    await userEvent.click(screen.getByRole('button', { name: 'Cancel QR' }))
    await waitFor(() => expect(calls).toContain('POST /payments/p1/cancel'))
    expect(calls).toContain('POST /bills/b1/upi-qr {"paymentAccountId":"a2"}')
    expect(await screen.findByRole('button', { name: /Show QR for/ })).toBeInTheDocument()
  })

  it('tells the cashier when no UPI account exists', async () => {
    mock([acct({ active: false })], [])
    render(<UpiPanel billId="b1" outletId="o1" remaining="231.00" onDone={vi.fn()} />)
    expect(await screen.findByText(/No UPI account is set up/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Show QR for/ })).toBeNull()
  })
  it('does not claim that accounts are missing when loading them fails', async () => {
    vi.spyOn(lib, 'api')
      .mockRejectedValueOnce(new lib.ApiError(0, 'NETWORK', 'Cannot reach the server.'))
      .mockResolvedValueOnce([acct()] as never)
    render(<UpiPanel billId="b1" outletId="o1" remaining="231.00" onDone={vi.fn()} />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Cannot reach the server.')
    expect(screen.queryByText(/No UPI account is set up/)).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Retry loading accounts' }))
    expect(await screen.findByRole('button', { name: /Show QR for/ })).toBeInTheDocument()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('blocks confirming an expired QR and offers a new one', async () => {
    mock([acct()], [], (p) => (p.endsWith('/upi-qr') ? qr({ expiresAt: new Date(Date.now() - 1000).toISOString() }) : {}))
    render(<UpiPanel billId="b1" outletId="o1" remaining="231.00" onDone={vi.fn()} />)
    await userEvent.click(await screen.findByRole('button', { name: /Show QR for/ }))
    expect(await screen.findByText(/This QR has expired/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Payment received' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'New QR' })).toBeEnabled()
  })

  it('shows the server message when confirming fails', async () => {
    const play = vi.spyOn(sound, 'playActionSound').mockImplementation(() => {})
    vi.spyOn(lib, 'api').mockImplementation((p: string) => {
      if (p.startsWith('/payment-accounts')) return Promise.resolve([acct()] as never)
      if (p.endsWith('/upi-qr')) return Promise.resolve(qr() as never)
      return Promise.reject(new lib.ApiError(409, 'PAYMENT_EXPIRED', 'This QR has expired. Create a new QR for the balance.'))
    })
    render(<UpiPanel billId="b1" outletId="o1" remaining="231.00" onDone={vi.fn()} />)
    await userEvent.click(await screen.findByRole('button', { name: /Show QR for/ }))
    await userEvent.click(await screen.findByRole('button', { name: 'Payment received' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('This QR has expired')
    expect(play).not.toHaveBeenCalled()
  })
})

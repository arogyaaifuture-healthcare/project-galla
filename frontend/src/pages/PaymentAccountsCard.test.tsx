import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PaymentAccountsCard from './PaymentAccountsCard'
import * as lib from '../lib/api'

vi.mock('../ui/Qr', () => ({ default: ({ value }: { value: string }) => <div data-testid="qr">{value}</div> }))
const a1 = { id: 'a1', label: 'Counter', vpa: 'shop@okbank', payeeName: 'Shop', isDefault: true, active: true }
const a2 = { id: 'a2', label: 'Owner phone', vpa: 'boss@ybl', payeeName: 'Boss', isDefault: false, active: false }
afterEach(() => vi.restoreAllMocks())

function mock(list: unknown[], calls: string[]) {
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    calls.push((init?.method ?? 'GET') + ' ' + p + (init?.body ? ' ' + init.body : ''))
    if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
    if (p.startsWith('/payment-accounts?')) return Promise.resolve(list as never)
    return Promise.resolve({} as never)
  })
}

describe('PaymentAccountsCard', () => {
  it('lets the owner add, change, preview and switch accounts', async () => {
    const calls: string[] = []; mock([a1, a2], calls)
    render(<PaymentAccountsCard isOwner />)
    expect(await screen.findByText(/shop@okbank/)).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Name', { selector: 'input[placeholder="Counter UPI"]' }), 'Till 2')
    await userEvent.type(screen.getByPlaceholderText('shop@bank'), 'till2@okbank')
    await userEvent.type(screen.getByPlaceholderText('As shown in the UPI app'), 'Shop Till')
    await userEvent.click(screen.getByRole('button', { name: 'Add UPI account' }))
    await waitFor(() => expect(calls.some((c) => c.startsWith('POST /payment-accounts {') && c.includes('"vpa":"till2@okbank"') && c.includes('"outletId":"o1"'))).toBe(true))
    expect(await screen.findByText(/owners were emailed/)).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Preview QR' }))
    expect(screen.getByTestId('qr')).toHaveTextContent('pa=shop%40okbank&pn=Shop&am=1.00')
    expect(screen.getByText(/PREVIEW — not a payment/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Switch off' }))
    await waitFor(() => expect(calls).toContain('DELETE /payment-accounts/a1'))
    await userEvent.click(screen.getByRole('button', { name: 'Switch on' }))
    await waitFor(() => expect(calls.some((c) => c.startsWith('PUT /payment-accounts/a2') && c.includes('"active":true'))).toBe(true))
    await userEvent.click(screen.getAllByRole('button', { name: 'Edit' })[0]!)
    await userEvent.clear(screen.getByLabelText('UPI ID', { selector: 'form[aria-label="Edit Counter"] input' }))
    await userEvent.type(screen.getByLabelText('UPI ID', { selector: 'form[aria-label="Edit Counter"] input' }), 'new@okbank')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(calls.some((c) => c.startsWith('PUT /payment-accounts/a1') && c.includes('new@okbank'))).toBe(true))
  })

  it('shows managers and cashiers only the names, with no way to change anything', async () => {
    mock([{ id: 'a1', label: 'Counter', isDefault: true, active: true }], [])
    render(<PaymentAccountsCard isOwner={false} />)
    expect(await screen.findByText(/Counter/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add UPI account' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Edit' })).toBeNull()
  })

  it('shows the server message when a change is refused', async () => {
    vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
      if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
      if (init?.method === 'POST') return Promise.reject(new lib.ApiError(422, 'VALIDATION', 'Enter a UPI ID like shop@bank'))
      return Promise.resolve([] as never)
    })
    render(<PaymentAccountsCard isOwner />)
    await userEvent.type(await screen.findByPlaceholderText('Counter UPI'), 'X')
    await userEvent.type(screen.getByPlaceholderText('shop@bank'), 'bad')
    await userEvent.type(screen.getByPlaceholderText('As shown in the UPI app'), 'Y')
    await userEvent.click(screen.getByRole('button', { name: 'Add UPI account' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Enter a UPI ID')
    expect(screen.getByPlaceholderText('Counter UPI')).toHaveValue('X')
    expect(screen.getByPlaceholderText('shop@bank')).toHaveValue('bad')
    expect(screen.getByPlaceholderText('As shown in the UPI app')).toHaveValue('Y')
  })
})

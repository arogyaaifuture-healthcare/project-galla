import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import EverydayBillingCard from './EverydayBillingCard'
import * as lib from '../lib/api'

const settings = {
  pricesIncludeTax: false, roundOffMode: 'NONE', serviceChargePercent: '0', serviceChargeTaxProfileId: null, cashierDiscountLimitPercent: '10',
  packagingMode: 'NONE', packagingFlatCharge: '0.00', packagingOrderTypes: ['TAKEAWAY', 'DELIVERY'], packagingTaxProfileId: null,
  ncTaxMode: 'ZERO_TAX', openItemsEnabled: false, openItemMaxPrice: '500.00', tipsEnabled: true, shiftsRequired: false, creditSalesEnabled: false,
}
const reasons = [{ id: 'r1', kind: 'NC', code: 'STAFF_MEAL', label: 'Staff meal', active: true }, { id: 'r2', kind: 'REFUND', code: 'WRONG_ITEM', label: 'Wrong item served', active: false }]
const perms = ['OWNER', 'MANAGER', 'CASHIER'].map((role) => ({ role, permission: 'OPEN_ITEM', allowed: role !== 'CASHIER', custom: false }))
afterEach(() => vi.restoreAllMocks())

function mock(calls: string[]) {
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    calls.push((init?.method ?? 'GET') + ' ' + p + (init?.body ? ' ' + init.body : ''))
    if (p.startsWith('/billing-settings')) return Promise.resolve(settings as never)
    if (p === '/reason-codes') return Promise.resolve(reasons as never)
    if (p.endsWith('/role-permissions')) return Promise.resolve(perms as never)
    return Promise.resolve({} as never)
  })
}

describe('EverydayBillingCard', () => {
  it('lets the owner change switches, reasons and who may add open items', async () => {
    const calls: string[] = []; mock(calls)
    render(<EverydayBillingCard outletId="o1" isOwner taxProfiles={[]} />)
    await userEvent.selectOptions(await screen.findByLabelText('Charge'), 'FLAT_PER_ORDER')
    const amount = screen.getByLabelText('Amount (₹)'); await userEvent.clear(amount); await userEvent.type(amount, '10')
    await userEvent.click(screen.getByRole('checkbox', { name: /Allow open items/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Save everyday billing settings' }))
    await waitFor(() => expect(calls.some((c) => c.startsWith('PUT /billing-settings?outletId=o1') && c.includes('"packagingMode":"FLAT_PER_ORDER"') && c.includes('"packagingFlatCharge":"10"') && c.includes('"openItemsEnabled":true'))).toBe(true))

    await userEvent.click(screen.getByRole('checkbox', { name: 'Cashier may add open items' }))
    await waitFor(() => expect(calls).toContain('PUT /outlets/o1/role-permissions {"permissions":[{"role":"CASHIER","permission":"OPEN_ITEM","allowed":true}]}'))

    await userEvent.click(screen.getByRole('button', { name: 'Turn off Staff meal' }))
    await waitFor(() => expect(calls).toContain('PUT /reason-codes/r1 {"active":false}'))
    await userEvent.click(screen.getByRole('button', { name: 'Turn on Wrong item served' }))
    await waitFor(() => expect(calls).toContain('PUT /reason-codes/r2 {"active":true}'))
    await userEvent.type(screen.getByPlaceholderText('Birthday treat'), 'Birthday treat')
    await userEvent.click(screen.getByRole('button', { name: 'Add reason' }))
    await waitFor(() => expect(calls).toContain('POST /reason-codes {"kind":"NC","code":"BIRTHDAY_TREAT","label":"Birthday treat"}'))
  })

  it('shows a manager the settings read-only and hides the permission list', async () => {
    const calls: string[] = []; mock(calls)
    render(<EverydayBillingCard outletId="o1" isOwner={false} taxProfiles={[]} />)
    expect(await screen.findByText(/Only the owner can change these/)).toBeInTheDocument()
    expect(screen.getByLabelText('Charge')).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Save everyday billing settings' })).toBeNull()
    expect(screen.queryByText('Who can add open items')).toBeNull()
    expect(calls.some((c) => c.includes('role-permissions'))).toBe(false)
    expect(screen.getByRole('button', { name: 'Turn off Staff meal' })).toBeInTheDocument()
  })
})

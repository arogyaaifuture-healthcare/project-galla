import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import SetupPage from './SetupPage'
import * as lib from '../lib/api'

afterEach(() => vi.restoreAllMocks())

const settings = {
  pricesIncludeTax: false, roundOffMode: 'NEAREST_1', serviceChargePercent: '0', serviceChargeTaxProfileId: null, cashierDiscountLimitPercent: '10',
  packagingMode: 'NONE', packagingFlatCharge: '0.00', packagingOrderTypes: ['TAKEAWAY'], packagingTaxProfileId: null,
  ncTaxMode: 'ZERO_TAX', openItemsEnabled: false, openItemMaxPrice: '500.00', tipsEnabled: true, shiftsRequired: false, creditSalesEnabled: false,
}
const taxProfile = (n: number, active = true) => ({ id: `t${n}`, name: `GST ${n}%`, active, totalRatePercent: `${n}.0`, components: [{ name: 'CGST', ratePercent: `${n / 2}` }, { name: 'SGST', ratePercent: `${n / 2}` }] })
const reasons = [{ id: 'r1', kind: 'NC', code: 'STAFF_MEAL', label: 'Staff meal', active: true }]
const perms = ['OWNER', 'MANAGER'].map((role) => ({ role, permission: 'OPEN_ITEM', allowed: true, custom: false }))
type Data = { tax: unknown[]; stations: unknown[]; areas: unknown[]; tables: unknown[] }
const full = (): Data => ({
  tax: [taxProfile(1), taxProfile(2), taxProfile(3), taxProfile(4), taxProfile(5, false)],
  stations: [{ id: 's1', name: 'Tandoor', active: true }],
  areas: [{ id: 'a1', name: 'AC Hall', active: true }, { id: 'a2', name: 'Garden', active: true }],
  tables: [...Array.from({ length: 9 }, (_, i) => ({ id: `x${i + 1}`, areaId: 'a1', name: `T${i + 1}`, capacity: 4, active: true, status: i === 0 ? 'OCCUPIED' : 'FREE' })), { id: 'g1', areaId: 'a2', name: 'G1', capacity: 2, active: true, status: 'FREE' }],
})

function mock(data: Data) {
  const calls: string[] = []
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    calls.push((init?.method ?? 'GET') + ' ' + p + (init?.body ? ' ' + init.body : ''))
    if (p === '/outlets') return Promise.resolve([{ id: 'o1' }] as never)
    if (p === '/tax-profiles') return Promise.resolve(data.tax as never)
    if (p.startsWith('/stations')) return Promise.resolve(data.stations as never)
    if (p.startsWith('/floor/areas')) return Promise.resolve(data.areas as never)
    if (p.startsWith('/floor/tables')) return Promise.resolve(data.tables as never)
    if (p.startsWith('/billing-settings')) return Promise.resolve(settings as never)
    if (p === '/reason-codes') return Promise.resolve(reasons as never)
    if (p.endsWith('/role-permissions')) return Promise.resolve(perms as never)
    return Promise.resolve({} as never)
  })
  return calls
}
const openTab = (name: RegExp) => userEvent.click(screen.getByRole('tab', { name }))
const panel = () => within(screen.getByRole('tabpanel'))

describe('Setup page', () => {
  it('saves billing with the same five fields and then reloads the everyday switches so a later save cannot undo it', async () => {
    const calls = mock(full()); render(<SetupPage isOwner />)
    const stats = within(await screen.findByLabelText('Setup overview'))
    await waitFor(() => expect(stats.getByText('Active tax profiles').nextSibling).toHaveTextContent('4'))
    const service = await screen.findByLabelText('Service charge %'); await userEvent.clear(service); await userEvent.type(service, '5')
    const everydayLoads = () => calls.filter((c) => c === 'GET /billing-settings?outletId=o1').length
    await waitFor(() => expect(everydayLoads()).toBe(2))
    await userEvent.click(screen.getByRole('button', { name: 'Save billing settings' }))
    await waitFor(() => expect(calls).toContain('PUT /billing-settings?outletId=o1 {"pricesIncludeTax":false,"roundOffMode":"NEAREST_1","serviceChargePercent":"5","serviceChargeTaxProfileId":null,"cashierDiscountLimitPercent":"10"}'))
    expect(await screen.findByText('Billing settings saved. They apply to new bills.')).toBeInTheDocument()
    await waitFor(() => expect(everydayLoads()).toBe(3))
  })

  it('lists tax profiles page by page, switches one off, and adds a profile with a live total', async () => {
    const calls = mock(full()); render(<SetupPage isOwner />)
    await openTab(/^Tax/)
    expect(await panel().findByText('Showing 1–4 of 5')).toBeInTheDocument()
    expect(panel().queryByText('GST 5%')).not.toBeInTheDocument()
    await userEvent.click(panel().getByRole('button', { name: 'Page 2' }))
    expect(panel().getByText('GST 5%')).toBeInTheDocument(); expect(panel().getByRole('button', { name: 'Turn on GST 5%' })).toBeInTheDocument()
    await userEvent.click(panel().getByRole('button', { name: 'Page 1' }))
    await userEvent.click(panel().getByRole('button', { name: 'Turn off GST 1%' }))
    await waitFor(() => expect(calls).toContain('PATCH /tax-profiles/t1 {"active":false}'))

    expect(panel().getByText('Total 5%')).toBeInTheDocument()
    await userEvent.type(panel().getByLabelText('Name'), 'GST 18%')
    for (const label of ['Rate %']) for (const input of panel().getAllByLabelText(label)) { await userEvent.clear(input); await userEvent.type(input, '9') }
    expect(panel().getByText('Total 18%')).toBeInTheDocument()
    await userEvent.click(panel().getByRole('button', { name: 'Save profile' }))
    await waitFor(() => expect(calls).toContain('POST /tax-profiles {"name":"GST 18%","components":[{"name":"CGST","ratePercent":"9"},{"name":"SGST","ratePercent":"9"}]}'))
    const rate = panel().getAllByLabelText('Rate %')[0]; await userEvent.clear(rate); await userEvent.type(rate, '99')
    expect(panel().getByText(/cannot exceed 100%/)).toBeInTheDocument()
  })

  it('adds and switches kitchen stations', async () => {
    const calls = mock(full()); render(<SetupPage isOwner />)
    await openTab(/^Kitchen stations/)
    expect(await panel().findByText('Tandoor')).toBeInTheDocument()
    await userEvent.click(panel().getByRole('button', { name: 'Turn off Tandoor' }))
    await waitFor(() => expect(calls).toContain('PATCH /stations/s1 {"active":false}'))
    await userEvent.type(panel().getByLabelText('Station name'), 'Bar')
    await userEvent.click(panel().getByRole('button', { name: 'Add station' }))
    await waitFor(() => expect(calls).toContain('POST /stations {"outletId":"o1","name":"Bar"}'))
  })

  it('filters tables by area, resets the page, adds a table and protects a table with a running order', async () => {
    const calls = mock(full()); render(<SetupPage isOwner />)
    await openTab(/^Floor/)
    expect(await panel().findByText('9 tables')).toBeInTheDocument(); expect(panel().getByText('1 table')).toBeInTheDocument()
    expect(panel().getAllByText('T8').length).toBeGreaterThan(0); expect(panel().getByText('+1 more')).toBeInTheDocument()
    expect(panel().getByText('Showing 1–4 of 10')).toBeInTheDocument()
    expect(panel().getByRole('button', { name: 'Turn off T1 in AC Hall' })).toBeDisabled()
    await userEvent.click(panel().getByRole('button', { name: 'Page 2' }))
    expect(panel().getByText('Showing 5–8 of 10')).toBeInTheDocument()
    await userEvent.click(panel().getByRole('button', { name: 'Garden', pressed: false }))
    expect(panel().getByText('Showing 1–1 of 1')).toBeInTheDocument()
    await userEvent.click(panel().getByRole('button', { name: 'Turn off G1 in Garden' }))
    await waitFor(() => expect(calls).toContain('PATCH /floor/tables/g1 {"active":false}'))

    await userEvent.type(panel().getByLabelText('Table name'), 'T20')
    await userEvent.click(panel().getByRole('button', { name: 'Add table' }))
    await waitFor(() => expect(calls).toContain('POST /floor/tables {"outletId":"o1","areaId":"a1","name":"T20","capacity":4}'))
    await userEvent.type(panel().getByLabelText('Area name'), 'Rooftop')
    await userEvent.click(panel().getByRole('button', { name: 'Add area' }))
    await waitFor(() => expect(calls).toContain('POST /floor/areas {"outletId":"o1","name":"Rooftop"}'))
  })

  it('explains an empty outlet instead of showing blank cards', async () => {
    mock({ tax: [], stations: [], areas: [], tables: [] }); render(<SetupPage isOwner />)
    await openTab(/^Tax/); expect(await panel().findByText('No tax profiles yet. Items without a profile are billed without tax.')).toBeInTheDocument()
    await openTab(/^Kitchen stations/); expect(panel().getByText('No kitchen stations yet')).toBeInTheDocument()
    await openTab(/^Floor/); expect(panel().getByText('No dining areas yet')).toBeInTheDocument(); expect(panel().getByText('Add a dining area first, then add tables to it.')).toBeInTheDocument()
    expect(panel().queryByRole('form', { name: 'Add table' })).not.toBeInTheDocument()
  })

  it('shows a manager the reason lists without the owner-only permission list', async () => {
    const calls = mock(full()); render(<SetupPage isOwner={false} />)
    expect(await screen.findByText(/Only the owner can change these/)).toBeInTheDocument()
    expect(screen.getByLabelText('Charge')).toBeDisabled()
    await openTab(/^Reasons & access/)
    expect(await panel().findByRole('button', { name: 'Turn off Staff meal' })).toBeInTheDocument()
    expect(panel().queryByText('Who can add open items')).not.toBeInTheDocument()
    expect(calls.some((c) => c.includes('role-permissions'))).toBe(false)
  })
})

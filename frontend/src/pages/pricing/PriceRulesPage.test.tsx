import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PriceRulesPage from './PriceRulesPage'
import { effect, overlapText } from './model'

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
afterEach(() => vi.restoreAllMocks())

const rule = (over = {}) => ({ id: 'r1', name: 'Happy hour', scopeType: 'ITEM', menuItemId: 'i1', variantId: null, categoryId: null, targetName: 'Tea', weekdays: [1, 2, 3, 4, 5], startTime: '17:00', endTime: '19:00',
  validFrom: null, validTo: null, orderTypes: ['DINE_IN', 'TAKEAWAY'], action: 'PRICE_OVERRIDE', price: '80.00', percentOff: null, priority: 0, active: true, activeNow: true, ...over })

function mock(state: { rules: object[]; sent: { url: string; method: string; body?: unknown }[]; fail?: boolean }) {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
    const url = String(u); const method = init?.method ?? 'GET'
    if (method !== 'GET') {
      state.sent.push({ url, method, body: init?.body ? JSON.parse(init.body as string) : undefined })
      if (state.fail) return json({ code: 'RULE_ITEM_HAS_SIZES', title: 'x', detail: 'This item has sizes, so one fixed price cannot fit.' }, 422)
      return json({})
    }
    if (url.includes('/price-rules/check')) return json({ itemName: 'Tea', listPrice: '100.00', price: '80.00', ruleId: 'r1', ruleName: 'Happy hour' })
    if (url.includes('/price-rules')) return json(state.rules)
    if (url.includes('/outlets')) return json([{ id: 'o1', name: 'Spice' }])
    if (url.includes('/floor/areas')) return json([{ id: 'a1', name: 'Hall' }])
    if (url.includes('/floor/tables')) return json([{ id: 't1', name: 'T1', areaId: 'a1' }, { id: 't2', name: 'T2', areaId: 'a1' }])
    if (url.includes('/menu/categories')) return json([{ id: 'c1', name: 'Drinks' }])
    if (url.includes('/menu/items/i1/variants')) return json([])
    if (url.includes('/menu/items')) return json([{ id: 'i1', name: 'Tea', categoryId: 'c1' }])
    return json([])
  })
}

describe('Price rules page', () => {
  it('shows what each rule does, on which days and whether it is running now', async () => {
    mock({ rules: [rule(), rule({ id: 'r2', name: 'Lunch 10%', scopeType: 'CATEGORY', targetName: 'Drinks', action: 'PERCENT_OFF', price: null, percentOff: '10.00', active: false, activeNow: false })], sent: [] })
    render(<PriceRulesPage />)
    expect(await screen.findByText('Happy hour')).toBeInTheDocument()
    expect(screen.getByText('Running now')).toBeInTheDocument(); expect(screen.getByText('Switched off')).toBeInTheDocument()
    expect(screen.getByText('₹80.00')).toBeInTheDocument(); expect(screen.getByText('10% off')).toBeInTheDocument()
    expect(screen.getAllByRole('img', { name: 'Days: Mon, Tue, Wed, Thu, Fri' })).toHaveLength(2)
    expect(screen.getAllByText(/17:00–19:00 · Dine-in, Takeaway/).length).toBeGreaterThan(0)
  })

  it('adds a rule for an item with the chosen price, days and times', async () => {
    const state = { rules: [] as object[], sent: [] as { url: string; method: string; body?: unknown }[] }
    mock(state)
    render(<PriceRulesPage />)
    expect(await screen.findByText(/No rules yet/)).toBeInTheDocument()
    const form = screen.getByRole('form', { name: 'Add price rule' })
    await userEvent.type(within(form).getByLabelText('Rule name'), 'Tea time')
    await userEvent.selectOptions(within(form).getByLabelText('Item'), 'i1')
    await userEvent.type(within(form).getByLabelText('Price (₹)'), '60')
    await userEvent.click(within(form).getByLabelText('Sat')); await userEvent.click(within(form).getByLabelText('Sun'))
    await userEvent.click(within(form).getByRole('button', { name: 'Add rule' }))
    expect(await screen.findByText('Rule added.')).toBeInTheDocument()
    const post = state.sent.find((s) => s.method === 'POST')!
    expect(post.url).toContain('/price-rules?outletId=o1')
    expect(post.body).toMatchObject({ name: 'Tea time', scopeType: 'ITEM', menuItemId: 'i1', variantId: null, categoryId: null, weekdays: [1, 2, 3, 4, 5], startTime: '17:00', endTime: '19:00', action: 'PRICE_OVERRIDE', price: '60', percentOff: null })
  })

  it('shows the server reason when a rule is refused', async () => {
    mock({ rules: [], sent: [], fail: true })
    render(<PriceRulesPage />)
    const form = await screen.findByRole('form', { name: 'Add price rule' })
    await userEvent.type(within(form).getByLabelText('Rule name'), 'X')
    await userEvent.selectOptions(within(form).getByLabelText('Item'), 'i1')
    await userEvent.type(within(form).getByLabelText('Price (₹)'), '60')
    await userEvent.click(within(form).getByRole('button', { name: 'Add rule' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/has sizes/)
  })

  it('switches a rule off and deletes it after confirming', async () => {
    const state = { rules: [rule()], sent: [] as { url: string; method: string; body?: unknown }[] }
    mock(state); vi.spyOn(window, 'confirm').mockReturnValue(true)
    render(<PriceRulesPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'Switch off' }))
    await screen.findByText('Rule switched off.')
    expect(state.sent[0]).toMatchObject({ method: 'PUT', url: expect.stringContaining('/price-rules/r1'), body: { active: false, name: 'Happy hour', price: '80.00' } })
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))
    await screen.findByText('Rule deleted.')
    expect(state.sent[1]).toMatchObject({ method: 'DELETE' })
  })

  it('tests the price of an item at a day and time', async () => {
    const state = { rules: [rule()], sent: [] as { url: string; method: string; body?: unknown }[] }
    mock(state)
    const spy = vi.spyOn(globalThis, 'fetch')
    render(<PriceRulesPage />)
    const form = await screen.findByRole('form', { name: 'Price tester' })
    await userEvent.selectOptions(within(form).getByLabelText('Item'), 'i1')
    await userEvent.selectOptions(within(form).getByLabelText('Kind of order'), 'TAKEAWAY')
    await userEvent.click(within(form).getByRole('button', { name: 'Check price' }))
    expect(await within(form).findByRole('status')).toHaveTextContent('Tea would cost ₹80.00 because of “Happy hour” (usual price ₹100.00).')
    const called = spy.mock.calls.map((c) => String(c[0])).find((u) => u.includes('/price-rules/check'))!
    expect(called).toContain('menuItemId=i1'); expect(called).toContain('orderType=TAKEAWAY'); expect(called).toContain('outletId=o1'); expect(called).toMatch(/at=\d{4}-\d{2}-\d{2}T\d{2}%3A\d{2}/)
  })

  it('warns when another rule runs at the same time and says which one wins', async () => {
    mock({ rules: [rule({ overlaps: [{ name: 'Evening special', scopeType: 'CATEGORY', winner: 'OTHER' }] })], sent: [] })
    render(<PriceRulesPage />)
    expect(await screen.findByRole('note')).toHaveTextContent('Runs at the same time as “Evening special” (a category rule). “Evening special” wins.')
  })

  it('limits a rule to chosen tables, which makes it dine-in only', async () => {
    const state = { rules: [] as object[], sent: [] as { url: string; method: string; body?: unknown }[] }
    mock(state)
    render(<PriceRulesPage />)
    const form = await screen.findByRole('form', { name: 'Add price rule' })
    await userEvent.type(within(form).getByLabelText('Rule name'), 'Premium tables')
    await userEvent.selectOptions(within(form).getByLabelText('Item'), 'i1')
    await userEvent.selectOptions(within(form).getByLabelText('What it does'), 'PERCENT_MORE')
    await userEvent.type(within(form).getByLabelText('Percent extra'), '10')
    await userEvent.click(within(form).getByLabelText('Table T1'))
    expect(within(form).getByLabelText('Takeaway')).toBeDisabled(); expect(within(form).getByLabelText('Dine-in')).toBeChecked(); expect(within(form).getByLabelText('Dine-in')).toBeDisabled()
    await userEvent.click(within(form).getByRole('button', { name: 'Add rule' }))
    await screen.findByText('Rule added.')
    expect(state.sent[0].body).toMatchObject({ action: 'PERCENT_MORE', percentMore: '10', percentOff: null, price: null, tableIds: ['t1'], areaIds: [], orderTypes: ['DINE_IN'] })
  })

  it('shows which tables and areas a rule is for', async () => {
    mock({ rules: [rule({ action: 'PERCENT_MORE', price: null, percentMore: '10.00', tableIds: ['t1'], areaIds: ['a1'], orderTypes: ['DINE_IN'] })], sent: [] })
    render(<PriceRulesPage />)
    expect(await screen.findByText('10% extra')).toBeInTheDocument()
    expect(screen.getByText('Only for area Hall, table T1')).toBeInTheDocument()
  })

  it('sends the table when testing a dine-in price', async () => {
    mock({ rules: [], sent: [] })
    const spy = vi.spyOn(globalThis, 'fetch')
    render(<PriceRulesPage />)
    const form = await screen.findByRole('form', { name: 'Price tester' })
    await userEvent.selectOptions(within(form).getByLabelText('Item'), 'i1')
    await userEvent.selectOptions(within(form).getByLabelText('Table'), 't2')
    await userEvent.click(within(form).getByRole('button', { name: 'Check price' }))
    await within(form).findByRole('status')
    expect(spy.mock.calls.map((c) => String(c[0])).find((u) => u.includes('/price-rules/check'))).toContain('tableId=t2')
  })

  it('words the effect of a rule', () => {
    expect(effect({ action: 'PERCENT_OFF', percentOff: '12.50', price: null })).toBe('12.5% off')
    expect(effect({ action: 'PERCENT_MORE', percentMore: '10.00', price: null })).toBe('10% extra')
  })

  it('words each way a clash can be decided', () => {
    expect(overlapText({ name: 'Lunch', scopeType: 'ITEM', winner: 'THIS' })).toBe('Runs at the same time as “Lunch” (an item rule). This rule wins.')
    expect(overlapText({ name: 'Lunch', scopeType: 'VARIANT', winner: 'LOWER_PRICE' })).toBe('Runs at the same time as “Lunch” (a size rule). Both have the same priority and kind, so the lower price wins.')
  })
})

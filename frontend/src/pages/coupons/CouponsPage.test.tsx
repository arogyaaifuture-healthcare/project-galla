import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import CouponsPage from './CouponsPage'
import { conditions, offerText, status, toIso, toLocalBox, type Coupon } from './model'

afterEach(() => vi.restoreAllMocks())
const json = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s })
const c = (over: Partial<Coupon> = {}): Coupon => ({ id: 'c1', outletId: null, code: 'DIWALI10', description: 'Festival', discountType: 'PERCENT', value: '10.00', maxDiscount: '50.00', minBill: '300.00', validFrom: null, validTo: null,
  weekdays: [1, 2, 3, 4, 5, 6, 7], orderTypes: ['DINE_IN', 'TAKEAWAY', 'DELIVERY'], usageLimitTotal: null, usageLimitPerCustomer: null, usageLimitPerDay: null, active: true, used: 3, createdAt: '2026-12-01T00:00:00Z', ...over })

describe('coupon model', () => {
  it('words the offer and the conditions plainly', () => {
    expect(offerText(c())).toBe('10% off, up to ₹50'); expect(offerText(c({ discountType: 'AMOUNT', value: '100.00', maxDiscount: null }))).toBe('₹100 off')
    expect(conditions(c())).toEqual(['Bill of ₹300 or more'])
    expect(conditions(c({ minBill: '0.00', weekdays: [6, 7], orderTypes: ['DINE_IN'], usageLimitTotal: 100, usageLimitPerDay: 10, usageLimitPerCustomer: 1 }))).toEqual(['Sat, Sun', 'Dine-in', '100 uses in all', '10 per day', '1 per guest'])
    expect(conditions(c({ minBill: '0.00' }))).toEqual([])
  })
  it('knows when a coupon is not usable', () => {
    const now = Date.parse('2026-12-10T12:00:00Z')
    expect(status(c(), now).label).toBe('Running'); expect(status(c({ active: false }), now).label).toBe('Switched off')
    expect(status(c({ validTo: '2026-12-01T00:00:00Z' }), now).label).toBe('Expired'); expect(status(c({ validFrom: '2026-12-20T00:00:00Z' }), now).label).toBe('Not started')
    expect(status(c({ usageLimitTotal: 3, used: 3 }), now).label).toBe('All used')
  })
  it('converts date boxes both ways and rejects junk', () => {
    expect(toIso('')).toBeNull(); expect(toIso('nonsense')).toBeNull()
    const iso = toIso('2026-12-31T18:30')!; expect(toLocalBox(iso)).toBe('2026-12-31T18:30'); expect(toLocalBox(null)).toBe('')
  })
})

describe('CouponsPage', () => {
  function server(list: Coupon[], sent: { url: string; method: string; body?: Record<string, unknown> }[], fail?: { code: string; message: string }) {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
      const url = String(u).replace(/^.*\/api\/v1/, ''); const method = init?.method ?? 'GET'
      if (method === 'GET') return json(list)
      sent.push({ url, method, body: init?.body ? JSON.parse(String(init.body)) : undefined })
      if (fail) return json({ code: fail.code, title: 'x', detail: fail.message, status: 422 }, 422)
      return json({})
    })
  }
  it('lists coupons with their offer, conditions and use count, and switches one off', async () => {
    const sent: { url: string; method: string; body?: Record<string, unknown> }[] = []
    server([c(), c({ id: 'c2', code: 'WEEKEND', active: false, weekdays: [6, 7], minBill: '0.00', usageLimitTotal: 5, used: 5 })], sent)
    render(<CouponsPage />)
    const row = (await screen.findByText('DIWALI10')).closest('tr')!
    expect(within(row).getByText('10% off, up to ₹50')).toBeInTheDocument(); expect(within(row).getByText('Bill of ₹300 or more')).toBeInTheDocument(); expect(within(row).getByText('Running')).toBeInTheDocument()
    expect(screen.getByText('Switched off')).toBeInTheDocument(); expect(screen.getByText('5 / 5')).toBeInTheDocument()
    await userEvent.click(within(row).getByRole('button', { name: 'Switch off' }))
    expect(sent).toContainEqual({ url: '/coupons/c1/active', method: 'POST', body: { active: false } })
  })
  it('creates a coupon with only what was filled in and keeps the code fixed when changing', async () => {
    const sent: { url: string; method: string; body?: Record<string, unknown> }[] = []
    server([c()], sent)
    render(<CouponsPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'New coupon' }))
    await userEvent.type(screen.getByLabelText('Code'), 'new 25!')            // spaces and symbols are dropped as typed
    expect(screen.getByLabelText('Code')).toHaveValue('new25')
    await userEvent.selectOptions(screen.getByLabelText('Type'), 'AMOUNT'); expect(screen.queryByLabelText(/Most it can take off/)).toBeNull()
    await userEvent.type(screen.getByLabelText('Rupees'), '25'); await userEvent.type(screen.getByLabelText(/Uses per guest/), '2')
    expect(screen.getByText(/needs the guest's phone number/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Save coupon' }))
    const post = sent.find((s) => s.method === 'POST')!
    expect(post.url).toBe('/coupons'); expect(post.body).toMatchObject({ code: 'new25', discountType: 'AMOUNT', value: '25', usageLimitPerCustomer: 2, weekdays: [1, 2, 3, 4, 5, 6, 7] })
    expect(post.body).not.toHaveProperty('maxDiscount'); expect(post.body).not.toHaveProperty('validFrom')
    await userEvent.click(await screen.findByRole('button', { name: 'Change' }))
    expect(screen.getByLabelText('Code')).toBeDisabled()
  })
  it('shows the server message and needs a day and an order kind', async () => {
    const sent: { url: string; method: string; body?: Record<string, unknown> }[] = []
    server([], sent, { code: 'COUPON_VALUE_INVALID', message: 'A percentage cannot be more than 100' })
    render(<CouponsPage />)
    expect(await screen.findByText(/No coupons yet/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'New coupon' }))
    await userEvent.type(screen.getByLabelText('Code'), 'BIG'); await userEvent.type(screen.getByLabelText('Percent'), '150')
    await userEvent.click(screen.getByRole('button', { name: 'Save coupon' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('A percentage cannot be more than 100')
    await userEvent.click(screen.getByLabelText('Mon')); await userEvent.click(screen.getByLabelText('Tue')); await userEvent.click(screen.getByLabelText('Wed')); await userEvent.click(screen.getByLabelText('Thu'))
    await userEvent.click(screen.getByLabelText('Fri')); await userEvent.click(screen.getByLabelText('Sat')); await userEvent.click(screen.getByLabelText('Sun'))
    await userEvent.click(screen.getByRole('button', { name: 'Save coupon' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Choose at least one day')
  })
})

import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import InfoDialog from './InfoDialog'
import PricingPlans from './PricingPlans'
import { cycleCards, type PublicPlan } from './usePublicPlans'

const plan: PublicPlan = { name: 'Standard', priceMonthly: '1000.00', priceQuarterly: '2500.00', priceYearly: '4999.00', trialDays: 30, maxUsers: 10, maxOutlets: 1 }
const ok = (b: unknown) => new Response(JSON.stringify(b), { status: 200, headers: { 'Content-Type': 'application/json' } })
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('pricing', () => {
  it('works out the monthly cost and the saving for each way to pay', () => {
    const [m, q, y] = cycleCards(plan)
    expect([m.price, m.save, m.best]).toEqual([1000, 0, false])
    expect([q.price, q.perMonth, q.save, q.savePct, q.best]).toEqual([2500, 833, 500, 17, false])
    expect([y.price, y.perMonth, y.save, y.savePct, y.best]).toEqual([4999, 417, 7001, 58, true])
  })
  it('leaves out a period with no price and never shows a negative saving', () => {
    expect(cycleCards({ ...plan, priceQuarterly: '0.00' }).map((c) => c.id)).toEqual(['monthly', 'yearly'])
    const dear = cycleCards({ ...plan, priceYearly: '20000.00' }).find((c) => c.id === 'yearly')
    expect(dear?.save).toBe(0); expect(dear?.best).toBe(false)
    expect(cycleCards({ ...plan, priceMonthly: '0.00' }).some((c) => c.save > 0)).toBe(false)
  })
  it('shows the cards with the saving in rupees', () => {
    render(<PricingPlans plans={[plan]} />)
    expect(screen.getByText('Best value')).toBeInTheDocument()
    expect(screen.getByText(/You save ₹7,001 \(58%\)/)).toBeInTheDocument()
    expect(screen.getByText(/Just ₹417 a month/)).toBeInTheDocument()
    expect(screen.getByText('1 outlet · up to 10 team members')).toBeInTheDocument()
  })
  it('loads the real plans into the Pricing pop-up, and asks to call when none is priced', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => ok(String(u).endsWith('/public/plans') ? [plan] : []))
    render(<InfoDialog open={{ tab: 'pricing' }} onClose={() => {}} onAccount={() => {}} />)
    await waitFor(() => expect(screen.getByText('After the free trial')).toBeInTheDocument())
    expect(screen.getByText('₹4,999')).toBeInTheDocument()
    cleanup(); vi.restoreAllMocks()
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => ok([]))
    render(<InfoDialog open={{ tab: 'pricing' }} onClose={() => {}} onAccount={() => {}} />)
    expect(await screen.findByText(/Call or message us for current plans/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /Start free trial/ }))
  })
})

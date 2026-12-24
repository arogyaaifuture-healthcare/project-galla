import { afterEach, describe, expect, it, vi } from 'vitest'
import { render, screen, cleanup } from '@testing-library/react'
import PriceAlerts from './PriceAlerts'
import VarianceReport from './VarianceReport'

const ok = (b: unknown) => new Response(JSON.stringify(b), { status: 200, headers: { 'Content-Type': 'application/json' } })
afterEach(() => { cleanup(); vi.restoreAllMocks() })

describe('price and margin alerts', () => {
  it('lists risen prices with the dishes they affect, and dishes under the chosen margin', async () => {
    const urls: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (u) => { urls.push(String(u)); return ok({ days: 30, minMargin: '60', priceRises: [{ stockItemId: 'i1', name: 'Paneer', perUnit: 'kg', previousPrice: '80.00', latestPrice: '100.00', changePercent: '25.0', boughtOn: '2026-12-20', dishes: ['Paneer Tikka'] }], lowMargin: [{ targetType: 'MENU_ITEM', targetId: 'm1', name: 'Paneer Tikka', price: '200.00', cost: '90.00', marginPercent: '55.0' }] }) })
    render(<PriceAlerts outlet="o1" />)
    expect(await screen.findByText('+25.0%')).toBeInTheDocument()
    expect(screen.getAllByText('Paneer Tikka').length).toBeGreaterThan(1)
    expect(screen.getByText('55.0%')).toBeInTheDocument()
    expect(urls[0]).toContain('/inventory/reports/price-alerts?outletId=o1&days=30&minMargin=60')
  })
})

describe('stock variance', () => {
  it('shows what counts could not explain, in rupees', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => ok({ from: '2026-12-01', to: '2026-12-24', missingValue: '168.00', extraValue: '0.00', rows: [{ stockItemId: 'i1', name: 'Paneer', unit: 'g', opening: '5000', bought: '2000', transfersIn: '0', transfersOut: '-1000', used: '-3000', wasted: '-100', found: '-2000', other: '0', closing: '900', foundValue: '-168.00', foundPercent: '-69.0', needsCheck: true }] }))
    render(<VarianceReport outlet="o1" />)
    expect(await screen.findByText('Check')).toBeInTheDocument()
    expect(screen.getByText(/missing/)).toHaveTextContent('168')
    expect(screen.getByText('-2000 (-69.0%)')).toBeInTheDocument()
  })
})

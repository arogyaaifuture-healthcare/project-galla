import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import TransfersTab from './TransfersTab'
import ProductionTab from './ProductionTab'
import ImportTab, { SAMPLE } from './ImportTab'
import LowStockAlert from './LowStockAlert'
import ReportsTab from './ReportsTab'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
type Call = { path: string; method?: string; body?: unknown }
const spy = (handler: (p: string, init?: RequestInit) => unknown, calls: Call[] = []) =>
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    calls.push({ path: p, method: init?.method, body: init?.body ? JSON.parse(String(init.body)) : undefined })
    return Promise.resolve(handler(p, init) as never)
  })
const stock = [{ id: 's1', name: 'Paneer', baseUnit: 'g', itemKind: 'RAW' }, { id: 's2', name: 'Gravy base', baseUnit: 'g', itemKind: 'PREP' }]

describe('Transfers tab', () => {
  it('creates a transfer and receives it with a shortfall', async () => {
    const calls: Call[] = []
    spy((p, init) => {
      if (p === '/outlets') return [{ id: 'o1', name: 'Main' }, { id: 'o2', name: 'Branch' }]
      if (p === '/inventory/transfers?outletId=o1') return [{ id: 't1', number: 'TRF-000001', status: 'IN_TRANSIT', fromOutletId: 'o2', fromOutletName: 'Branch', toOutletId: 'o1', toOutletName: 'Main', lines: 1, createdAt: '2026-12-18T00:00:00Z' }]
      if (p === '/inventory/transfers/t1') return { id: 't1', number: 'TRF-000001', status: 'IN_TRANSIT', fromOutletId: 'o2', fromOutletName: 'Branch', toOutletId: 'o1', toOutletName: 'Main', createdAt: '', lines: [{ stockItemId: 's1', itemName: 'Paneer', baseUnit: 'g', qtySent: '1000' }] }
      return init?.method === 'POST' ? {} : []
    }, calls)
    render(<TransfersTab outlet="o1" stock={stock} />)
    await userEvent.selectOptions(await screen.findByLabelText('Item 1'), 's1')
    await userEvent.type(screen.getByLabelText('Quantity 1'), '500')
    await userEvent.click(screen.getByRole('button', { name: 'Save transfer' }))
    expect(calls.find((c) => c.method === 'POST' && c.path === '/inventory/transfers')?.body).toEqual({ fromOutletId: 'o1', toOutletId: 'o2', lines: [{ stockItemId: 's1', quantity: 500, unit: 'g' }] })
    await userEvent.click(await screen.findByRole('button', { name: 'Receive TRF-000001' }))
    const box = await screen.findByLabelText(/Paneer \(sent 1000 g\)/)
    await userEvent.clear(box); await userEvent.type(box, '900')
    await userEvent.click(screen.getByRole('button', { name: 'Confirm received' }))
    expect(await screen.findByText(/Say why each short item fell short/)).toBeInTheDocument()   // a shortfall needs a reason
    expect(calls.find((c) => c.path === '/inventory/transfers/t1/receive')).toBeUndefined()
    await userEvent.selectOptions(screen.getByLabelText('Why is Paneer short?'), 'DAMAGED')
    await userEvent.click(screen.getByRole('button', { name: 'Confirm received' }))
    expect(calls.find((c) => c.path === '/inventory/transfers/t1/receive')?.body).toEqual({ arrived: [{ stockItemId: 's1', quantity: 900, unit: 'g' }], reasons: { s1: 'DAMAGED' } })
  })
  it('explains when there is no second outlet', async () => {
    spy((p) => (p === '/outlets' ? [{ id: 'o1', name: 'Main' }] : []))
    render(<TransfersTab outlet="o1" stock={stock} />)
    expect(await screen.findByText(/need a second outlet/)).toBeInTheDocument()
  })
})

describe('Production tab', () => {
  it('saves a prep recipe and records a batch', async () => {
    const calls: Call[] = []
    spy((p) => (p === '/inventory/prep-items' ? [{ id: 's2', name: 'Gravy base', baseUnit: 'g', yieldBase: '1000', lines: [{ stockItemId: 's1', itemName: 'Paneer', baseUnit: 'g', quantityBase: '500' }] }] : []), calls)
    render(<ProductionTab outlet="o1" stock={stock} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Make Gravy base' }))
    await userEvent.clear(screen.getByLabelText('How many batches')); await userEvent.type(screen.getByLabelText('How many batches'), '2')
    await userEvent.click(screen.getByRole('button', { name: 'Record batch' }))
    expect(calls.find((c) => c.path === '/inventory/production' && c.method === 'POST')?.body).toEqual({ outletId: 'o1', prepItemId: 's2', batches: 2 })
    await userEvent.click(await screen.findByRole('button', { name: 'Recipe for Gravy base' }))
    await userEvent.click(screen.getByRole('button', { name: 'Save recipe' }))
    expect(calls.find((c) => c.path === '/inventory/prep-items/s2/recipe')?.body).toEqual({ yieldQuantity: 1000, yieldUnit: 'g', lines: [{ stockItemId: 's1', quantity: 500, unit: 'g' }] })
  })
})

/** The Photo to stock card on this tab also reads its own status and the unit list; those are not spreadsheet imports. */
const imports = (c: Call) => c.path.startsWith('/inventory/import/')

describe('Import tab', () => {
  it('checks first and shows row problems', async () => {
    const calls: Call[] = []
    spy(() => ({ dryRun: true, rows: 2, created: 0, errors: [{ row: 3, message: 'Eggs: pack size is needed' }] }), calls)
    render(<ImportTab outlet="o1" />)
    await userEvent.click(screen.getByRole('button', { name: 'Use an example' }))
    await userEvent.click(screen.getByRole('button', { name: 'Check only' }))
    expect(await screen.findByText(/Row 3: Eggs/)).toBeInTheDocument()
    expect(calls.filter(imports)[0]).toEqual({ path: '/inventory/import/items', method: 'POST', body: { csv: SAMPLE.items, dryRun: true } })
  })
  it('imports opening stock for the outlet', async () => {
    const calls: Call[] = []
    spy(() => ({ dryRun: false, rows: 2, created: 2, errors: [] }), calls)
    render(<ImportTab outlet="o1" />)
    await userEvent.click(screen.getByRole('button', { name: 'Opening stock' }))
    await userEvent.click(screen.getByRole('button', { name: 'Use an example' }))
    await userEvent.click(screen.getByRole('button', { name: 'Import' }))
    expect(await screen.findByText(/Done: 2 row/)).toBeInTheDocument()
    expect(calls.filter(imports)[0].path).toBe('/inventory/import/opening?outletId=o1')
  })
})

describe('Low stock email and food cost', () => {
  it('saves the alert settings', async () => {
    const calls: Call[] = []
    spy((_p, init) => (init?.method ? { enabled: false, recipients: [] } : { enabled: true, recipients: ['a@b.io'] }), calls)
    render(<LowStockAlert outlet="o1" />)
    expect(await screen.findByDisplayValue('a@b.io')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('checkbox'))
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ enabled: false, recipients: ['a@b.io'] })
    await userEvent.click(screen.getByRole('button', { name: 'Send now' }))
    expect(calls.some((c) => c.path === '/inventory/low-stock-alert/send?outletId=o1')).toBe(true)
  })
  it('shows the food cost report', async () => {
    spy(() => [{ targetType: 'MENU_ITEM', targetId: 'm1', name: 'Paneer Tikka', parentName: null, price: '200.00', cost: '8.40', costComplete: true, foodCostPercent: '4.2' }])
    render(<ReportsTab outlet="o1" stock={[]} />)
    await userEvent.click(screen.getByRole('button', { name: 'Food cost' }))
    expect(await screen.findByText('Paneer Tikka')).toBeInTheDocument()
    expect(screen.getByText('4.2%')).toBeInTheDocument()
  })
})

describe('Menu profit', () => {
  const row = (o: object) => ({ targetType: 'MENU_ITEM', targetId: 'x', name: 'D', price: '100.00', cost: '40.00', margin: '60.00', quantity: '10', revenue: '1000.00', profit: '600.00', group: 'STAR', advice: 'Keep it as it is and put it first on the menu.', suggestedPrice: null, sellsBelowCost: false, ...o })
  it('groups dishes, shows advice and filters by group', async () => {
    const calls: Call[] = []
    spy(() => ({ from: '2026-11-22', to: '2026-12-21', days: 30, enoughData: true, averageMargin: '55.00', rows: [
      row({ targetId: 'a', name: 'Paneer Tikka' }),
      row({ targetId: 'b', name: 'Dal', group: 'WORKHORSE', advice: 'Try raising the price by ₹5', suggestedPrice: '105.00' }),
      row({ targetId: 'c', name: 'Mystery', group: 'COST_UNKNOWN', cost: null, margin: null, profit: null, advice: 'Add a recipe with stock costs to see this dish\'s profit.' })] }), calls)
    render(<ReportsTab outlet="o1" stock={[]} />)
    await userEvent.click(screen.getByRole('button', { name: 'Menu profit' }))
    expect(await screen.findByText('Paneer Tikka')).toBeInTheDocument()
    expect(calls.some((c) => c.path === '/inventory/reports/menu-profit?outletId=o1&days=30')).toBe(true)
    expect(screen.getByText(/New price: ₹105\.00/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Cost unknown (1)' }))
    expect(screen.queryByText('Paneer Tikka')).not.toBeInTheDocument()
    expect(screen.getByText('Mystery')).toBeInTheDocument()
  })
  it('explains what is needed when there is too little data', async () => {
    spy(() => ({ from: 'a', to: 'b', days: 30, enoughData: false, averageMargin: null, rows: [] }))
    render(<ReportsTab outlet="o1" stock={[]} />)
    await userEvent.click(screen.getByRole('button', { name: 'Menu profit' }))
    expect(await screen.findByRole('status')).toHaveTextContent('at least 4 dishes')
  })
})

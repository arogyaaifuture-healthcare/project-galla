import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import CountsTab from './CountsTab'
import { csvCell, toCsv } from './ReportsTab'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const line = { stockItemId: 's1', itemName: 'Paneer', baseUnit: 'g', systemQty: '5000', countedQty: null }
const count = (over: object = {}) => ({ id: 'c1', number: 'CNT-000001', status: 'IN_PROGRESS', scope: 'FULL', blind: false, items: 1, counted: 0, varianceValue: '0', lines: [line], ...over })

describe('Counts tab', () => {
  it('starts a count and submits the counted quantity', async () => {
    const calls: { path: string; method?: string; body?: unknown }[] = []
    vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
      calls.push({ path: p, method: init?.method, body: init?.body ? JSON.parse(String(init.body)) : undefined })
      if (p.endsWith('/submit')) return Promise.resolve(count({ status: 'SUBMITTED', varianceValue: '-42.00', lines: [{ ...line, countedQty: '4500', varianceQty: '-500', varianceValue: '-42.00' }] }) as never)
      if (init?.method === 'POST' || p.endsWith('/c1')) return Promise.resolve(count() as never)
      return Promise.resolve([] as never)
    })
    render(<CountsTab outlet="o1" cats={[]} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Start a count' }))
    await userEvent.type(await screen.findByLabelText('Counted Paneer'), '4500')
    await userEvent.click(screen.getByRole('button', { name: 'Submit for approval' }))
    expect(await screen.findByText(/Waiting for approval/)).toBeInTheDocument()
    expect(calls.find((c) => c.path === '/inventory/counts/c1/lines')?.body).toEqual({ lines: [{ stockItemId: 's1', quantity: '4500' }] })
    expect(screen.getByRole('button', { name: 'Approve and correct stock' })).toBeInTheDocument()
  })
  it('hides system quantities on a blind count', async () => {
    vi.spyOn(lib, 'api').mockImplementation((_p: string, init?: RequestInit) => Promise.resolve((init?.method === 'POST' ? count({ blind: true, lines: [{ ...line, systemQty: null }] }) : []) as never))
    render(<CountsTab outlet="o1" cats={[]} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Start a count' }))
    await screen.findByLabelText('Counted Paneer')
    expect(screen.queryByText('In system')).not.toBeInTheDocument()
  })
})

describe('CSV export', () => {
  it('quotes cells and defuses spreadsheet formulas', () => {
    expect(csvCell('a,b')).toBe('"a,b"')
    expect(csvCell('say "hi"')).toBe('"say ""hi"""')
    expect(csvCell('=1+1')).toBe("'=1+1")
    expect(csvCell('@SUM(A1)')).toBe("'@SUM(A1)")
    expect(csvCell(null)).toBe('')
    expect(toCsv(['A', 'B'], [['x', 2]])).toBe('A,B\nx,2')
  })
})

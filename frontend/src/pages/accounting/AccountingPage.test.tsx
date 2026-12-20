import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import AccountingPage from './AccountingPage'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const defaults = { cash: 'Cash', cgst: 'CGST', salesTemplate: 'Sales {rate}%' }
const gst = { from: '2026-12-01', to: '2026-12-19', gstin: '29ABCDE1234F1Z5', b2cByRate: [{ ratePercent: '5', taxable: '100.00', cgst: '2.50', sgst: '2.50', igst: '0.00', otherTax: '0.00', tax: '5.00' }], b2b: [{ date: '2026-12-02', billNumber: 'B-2', buyerGstin: 'X', buyerName: 'Acme', placeOfSupply: '29', taxable: '10.00', tax: '0.50', total: '10.50' }], hsn: [], creditNotes: { count: 1, taxable: '50.00', tax: '2.50', total: '52.50' }, totalTaxable: '100.00', totalTax: '5.00' }
const pay = { from: '2026-12-01', to: '2026-12-19', methods: [{ method: 'CASH', payments: 3, collected: '105.00', tips: '0.00', refunded: '0.00', net: '105.00' }], totalCollected: '105.00', totalTips: '0.00', totalRefunded: '52.50' }
function mock(calls: [string, unknown][] = []) {
  return vi.spyOn(lib, 'api').mockImplementation(async (path: string, init?: RequestInit) => {
    calls.push([path, init?.body ? JSON.parse(String(init.body)) : undefined])
    if (path === '/outlets') return [{ id: 'o1' }] as never
    if (path === '/accounting/settings') return { companyName: init?.body ? JSON.parse(String(init.body)).companyName : '', ledgers: {}, defaults } as never
    if (path.startsWith('/accounting/gst-summary')) return gst as never
    if (path.startsWith('/accounting/payments')) return pay as never
    return {} as never
  })
}

describe('AccountingPage', () => {
  it('shows the summary, the payments and the working-paper notice', async () => {
    mock()
    render(<AccountingPage canExport />)
    expect(await screen.findByText(/not a GST return/)).toBeInTheDocument()
    expect((await screen.findAllByText('₹105.00', { selector: 'td' })).length).toBe(2)
    expect(screen.getByText(/1 business invoice/)).toBeInTheDocument()
    expect(screen.getByText(/1 credit note worth/)).toBeInTheDocument()
  })
  it('downloads a report for the chosen dates and the Tally file', async () => {
    mock()
    const blob = vi.spyOn(lib, 'apiBlob').mockResolvedValue(new Blob(['x']))
    URL.createObjectURL = vi.fn(() => 'blob:x'); URL.revokeObjectURL = vi.fn()
    render(<AccountingPage canExport />)
    await screen.findByText(/not a GST return/)
    await userEvent.click(screen.getByRole('button', { name: 'Download Sales register (CSV)' }))
    expect(blob.mock.calls[0][0]).toMatch(/^\/accounting\/export\/register\.csv\?outletId=o1&from=\d{4}-\d\d-01&to=\d{4}-\d\d-\d\d$/)
    await userEvent.click(screen.getByRole('button', { name: 'Download Tally file' }))
    expect(blob.mock.calls[1][0]).toContain('/accounting/export/tally.xml?')
    expect(await screen.findByText(/Downloaded tally-/)).toBeInTheDocument()
  })
  it('saves the Tally names and can go back to the standard ones', async () => {
    const calls: [string, unknown][] = []; mock(calls)
    render(<AccountingPage canExport />)
    const co = await screen.findByLabelText(/Company name in Tally/)
    await userEvent.type(co, 'Spice Hub')
    await userEvent.clear(screen.getByLabelText('Cash')); await userEvent.type(screen.getByLabelText('Cash'), 'Cash in hand')
    await userEvent.click(screen.getByRole('button', { name: 'Save names' }))
    const put = calls.find(([p, b]) => p === '/accounting/settings' && b)!
    expect(put[1]).toEqual({ companyName: 'Spice Hub', ledgers: { cash: 'Cash in hand', cgst: 'CGST', salesTemplate: 'Sales {rate}%' } })
    expect(await screen.findByText('Tally names saved.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Use standard names' }))
    expect(screen.getByLabelText('Cash')).toHaveValue('Cash')
  })
  it('lets a manager look but not download or rename', async () => {
    mock()
    render(<AccountingPage canExport={false} />)
    await screen.findByText(/not a GST return/)
    expect(screen.getByRole('button', { name: 'Download Tally file' })).toBeDisabled()
    expect(screen.getByLabelText('Cash')).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Save names' })).toBeNull()
  })
  it('stops a backwards date range before asking the server', async () => {
    const calls: [string, unknown][] = []; mock(calls)
    render(<AccountingPage canExport />)
    await screen.findByText(/not a GST return/)
    const before = calls.length
    const to = screen.getByLabelText('To'); await userEvent.clear(to); await userEvent.type(to, '2020-01-01')
    expect(calls.length).toBe(before)
    expect(screen.getByRole('button', { name: 'Download Sales register (CSV)' })).toBeDisabled()
  })
  it('says what went wrong when the server refuses', async () => {
    vi.spyOn(lib, 'api').mockImplementation(async (path: string) => { if (path === '/outlets') return [{ id: 'o1' }] as never; throw new lib.ApiError(403, 'FORBIDDEN', 'Not allowed') })
    render(<AccountingPage canExport />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Not allowed')
  })
})

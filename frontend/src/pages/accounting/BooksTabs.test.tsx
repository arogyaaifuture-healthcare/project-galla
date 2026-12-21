import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import * as lib from '../../lib/api'
import { CashBookTab, ChecksTab, DayBookTab, DuesTab, ExpensesTab, ProfitLossTab } from './BooksTabs'

afterEach(() => vi.restoreAllMocks())
const scope = { outlet: 'o1', from: '2026-12-01', to: '2026-12-31' }

describe('Books tabs', () => {
  it('lists the health-check findings with the worst first', async () => {
    vi.spyOn(lib, 'api').mockResolvedValue({ findings: [{ severity: 'ALERT', title: 'Vendor bills are overdue', detail: '₹1,050 is past its due date.' }, { severity: 'INFO', title: 'Nothing else', detail: 'ok' }] } as never)
    render(<ChecksTab scope={scope} />)
    expect(await screen.findByText('Vendor bills are overdue')).toBeInTheDocument()
    expect(screen.getByText('Needs action')).toBeInTheDocument()
  })

  it('shows the day book as a table and filters by type', async () => {
    vi.spyOn(lib, 'api').mockResolvedValue({ rows: [{ date: '2026-12-02', kind: 'SALE', ref: 'B-1', party: 'Walk-in', note: 'Paid by UPI', amount: '105.00' }, { date: '2026-12-03', kind: 'EXPENSE', ref: '', party: 'Rent', note: 'Rent · by CASH', amount: '1200.00' }], totals: { sales: '105.00', refunds: '0.00', purchases: '0.00', vendorPaid: '0.00', expenses: '1200.00' } } as never)
    render(<DayBookTab scope={scope} />)
    expect(await screen.findByText('B-1')).toBeInTheDocument()
    await userEvent.selectOptions(screen.getByLabelText('Show'), 'EXPENSE')
    expect(screen.queryByText('B-1')).toBeNull()
    expect(screen.getByText('Rent · by CASH')).toBeInTheDocument()
  })

  it('shows profit and loss with a statement table and the change against before', async () => {
    vi.spyOn(lib, 'api').mockResolvedValue({ sales: '10000.00', creditNotes: '0.00', income: '10000.00', purchases: '3000.00', purchaseReturns: '0.00', costOfPurchases: '3000.00', expenses: [{ name: 'Rent', amount: '2000.00' }], expensesTotal: '2000.00', netProfit: '5000.00', marginPercent: '50.0',
      previous: { income: '8000.00', purchases: '3000.00', expenses: '2000.00', profit: '3000.00' }, previousFrom: '2026-11-01', previousTo: '2026-11-30' } as never)
    render(<ProfitLossTab scope={scope} />)
    expect(await screen.findByRole('table', { name: 'Profit and loss statement' })).toBeInTheDocument()
    expect(screen.getByText('Net profit')).toBeInTheDocument()
    expect(screen.getByText('▲ 25% vs before')).toBeInTheDocument()
  })

  it('shows the cash book and the money owed', async () => {
    vi.spyOn(lib, 'api').mockImplementation(async (p: string) => (p.startsWith('/books/cash-book')
      ? { rows: [{ method: 'CASH', collected: '500.00', expenses: '100.00', vendorPaid: '0.00', net: '400.00' }], net: '400.00' }
      : { vendors: [{ vendorId: 'v1', vendor: 'Fresh Veg', billed: '1050.00', paid: '0.00', outstanding: '1050.00', overdue: '1050.00', oldestDue: '2026-12-01' }], vendorTotal: '1050.00', vendorOverdue: '1050.00', customers: [], customerTotal: '0.00' }) as never)
    const { unmount } = render(<CashBookTab scope={scope} />)
    expect(await screen.findByText('Cash')).toBeInTheDocument()
    unmount(); render(<DuesTab outlet="o1" />)
    expect(await screen.findByText('Fresh Veg')).toBeInTheDocument()
    expect(screen.getByText('No customer owes you anything.')).toBeInTheDocument()
  })

  it('saves an expense and refreshes the list; owners can cancel an entry', async () => {
    const calls: string[] = []; let list = [] as unknown[]
    vi.spyOn(lib, 'api').mockImplementation(async (p: string, o?: RequestInit) => {
      if (p === '/books/expenses' && o?.method === 'POST') { calls.push(String(o.body)); list = [{ id: 'e1', date: '2026-12-05', category: 'Rent', vendor: null, amount: '1200.00', gst: '0.00', paidVia: 'CASH', note: null, billRef: null, voided: false, voidReason: null }]; return {} as never }
      if (p.startsWith('/books/expenses/') && p.endsWith('/void')) { calls.push(p + ' ' + String(o?.body)); return {} as never }
      return list as never
    })
    vi.spyOn(window, 'prompt').mockReturnValue('Entered twice')
    render(<ExpensesTab scope={scope} canVoid />)
    await screen.findByText(/No expenses in these dates/)
    await userEvent.type(screen.getByLabelText(/^Amount/), '1200')
    await userEvent.click(screen.getByRole('button', { name: 'Save expense' }))
    expect(await screen.findByText('Expense saved.')).toBeInTheDocument()
    expect(JSON.parse(calls[0])).toMatchObject({ outletId: 'o1', category: 'Rent', amount: '1200', paidVia: 'CASH' })
    await userEvent.click(await screen.findByRole('button', { name: 'Cancel entry' }))
    await waitFor(() => expect(calls[1]).toContain('/books/expenses/e1/void'))
  })
})

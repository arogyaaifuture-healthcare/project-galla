import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import RefundDialog from './RefundDialog'
import CreditNoteSheet, { type CreditNote } from './CreditNoteSheet'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const refundable = { billNumber: 'B-1', grandTotal: '105.00', refundedTotal: '0.00', remainingTotal: '105.00', paidWith: ['UPI'],
  lines: [{ billLineId: 'bl1', lineNo: 1, type: 'ITEM', name: 'Paneer Tikka', quantity: '2', refundedQuantity: '0', remainingQuantity: '2', unitPrice: '50.00', lineTotal: '105.00', refundedTotal: '0.00' },
    { billLineId: 'bl2', lineNo: 2, type: 'ITEM', name: 'Naan', quantity: '1', refundedQuantity: '1', remainingQuantity: '0', unitPrice: '40.00', lineTotal: '42.00', refundedTotal: '42.00' }] }
const note: CreditNote = { id: 'c1', number: 'CN-2026-27-000001', billId: 'b1', billNumber: 'B-1', businessDate: '2026-12-12', reasonCode: 'WRONG_ITEM', reason: 'Wrong dish', refundMethod: 'CASH', taxableTotal: '50.00', taxTotal: '2.50', roundOff: '-0.50', grandTotal: '52.00', approvedBy: 'Asha', createdAt: '2026-12-12T10:00:00Z',
  lines: [{ billLineId: 'bl1', name: 'Paneer Tikka', quantity: '1', gross: '50.00', taxable: '50.00', tax: '2.50', total: '52.50', restock: false }], taxes: [{ name: 'CGST', ratePercent: '2.5', taxable: '50.00', tax: '1.25' }] }

function mock(sent: { path: string; init?: RequestInit }[]) {
  vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
    sent.push({ path, init })
    if (path.endsWith('/refundable')) return Promise.resolve(refundable as never)
    if (path.includes('/reason-codes')) return Promise.resolve([{ id: 'r', code: 'WRONG_ITEM', label: 'Wrong item', active: true }, { id: 'x', code: 'OLD', label: 'Old', active: false }] as never)
    if (path.endsWith('/credit-notes')) return Promise.resolve(note as never)
    if (path.endsWith('/auth/override')) return Promise.resolve({ overrideToken: 'tok1' } as never)
    return Promise.reject(new Error('Unexpected request: ' + path))
  })
}
const fill = async () => {
  await screen.findByText(/Paneer Tikka/)
  await userEvent.type(screen.getByLabelText('Refund quantity for Paneer Tikka'), '1')
  await userEvent.selectOptions(screen.getByLabelText('Why'), 'WRONG_ITEM')
  await userEvent.type(screen.getByLabelText(/Details/), 'Wrong dish')
}

describe('refund dialog', () => {
  it('an owner refunds part of a line; only active reasons are offered, fully refunded lines are locked, and a UPI refund needs its reference', async () => {
    const sent: { path: string; init?: RequestInit }[] = []; mock(sent); const done = vi.fn()
    render(<RefundDialog billId="b1" outletId="o1" role="OWNER" onDone={done} onCancel={vi.fn()} />)
    await fill()
    expect(screen.queryByRole('option', { name: 'Old' })).toBeNull()
    expect(screen.getByLabelText('Refund quantity for Naan')).toBeDisabled()
    expect(screen.getByRole('button', { name: 'UPI' })).toHaveAttribute('aria-pressed', 'true')
    const go = screen.getByRole('button', { name: 'Issue credit note' })
    expect(go).toBeDisabled()
    await userEvent.type(screen.getByLabelText(/Reference of the refund/), 'UTR123')
    expect(go).toBeEnabled()
    await userEvent.click(go)
    await waitFor(() => expect(done).toHaveBeenCalledWith(note))
    const post = sent.find((s) => s.path.endsWith('/credit-notes'))!
    expect(JSON.parse(String(post.init!.body))).toEqual({ reasonCode: 'WRONG_ITEM', reason: 'Wrong dish', refundMethod: 'UPI', refundReference: 'UTR123', lines: [{ billLineId: 'bl1', quantity: '1', restock: false }] })
    expect((post.init!.headers as Record<string, string>)['X-Override-Token']).toBeUndefined()
  })

  it('refuses more than what is left and shows the server message on failure', async () => {
    const sent: { path: string; init?: RequestInit }[] = []; mock(sent)
    render(<RefundDialog billId="b1" outletId="o1" role="OWNER" onDone={vi.fn()} onCancel={vi.fn()} />)
    await fill()
    await userEvent.type(screen.getByLabelText('Refund quantity for Paneer Tikka'), '5')
    expect(screen.getByRole('alert')).toHaveTextContent('Only 2 of Paneer Tikka can be refunded')
    expect(screen.getByRole('button', { name: 'Issue credit note' })).toBeDisabled()
  })

  it('a cashier needs a manager PIN and the token goes with the request', async () => {
    const sent: { path: string; init?: RequestInit }[] = []; mock(sent); const done = vi.fn()
    render(<RefundDialog billId="b1" outletId="o1" role="CASHIER" onDone={done} onCancel={vi.fn()} />)
    await fill()
    await userEvent.click(screen.getByRole('button', { name: 'Cash from drawer' }))
    await userEvent.click(screen.getByRole('button', { name: 'Issue credit note' }))
    await userEvent.type(await screen.findByLabelText('Manager PIN'), '1234')
    await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(done).toHaveBeenCalled())
    const post = sent.find((s) => s.path.endsWith('/credit-notes'))!
    expect((post.init!.headers as Record<string, string>)['X-Override-Token']).toBe('tok1')
    expect(JSON.parse(String(post.init!.body))).not.toHaveProperty('refundReference')
  })

  it('shows an error when the bill cannot be loaded', async () => {
    vi.spyOn(lib, 'api').mockRejectedValue(new lib.ApiError(404, 'NOT_FOUND', 'Bill not found'))
    render(<RefundDialog billId="b1" outletId="o1" role="OWNER" onDone={vi.fn()} onCancel={vi.fn()} />)
    expect(await screen.findByText('Bill not found')).toBeInTheDocument()
  })
})

describe('credit note sheet', () => {
  it('prints the note against the bill, with round-off and a duplicate mark on reprint', () => {
    const { rerender } = render(<CreditNoteSheet note={note} restaurant="Spice Hub" />)
    expect(screen.getByText(/CN-2026-27-000001/)).toBeInTheDocument()
    expect(screen.getByText(/Against bill B-1/)).toBeInTheDocument()
    expect(screen.getByText('Round off')).toBeInTheDocument()
    expect(screen.getByText(/Approved by Asha/)).toBeInTheDocument()
    expect(screen.queryByText(/DUPLICATE/)).toBeNull()
    rerender(<CreditNoteSheet note={note} restaurant="Spice Hub" duplicate />)
    expect(screen.getByText(/DUPLICATE/)).toBeInTheDocument()
  })
})

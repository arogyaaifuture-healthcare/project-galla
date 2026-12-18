import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import BillPanel from './BillPanel'
import TipBox from './TipBox'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const line = { id: 'l1', name: 'Butter Naan', quantity: '1', unitPrice: '40.00', lineTotal: '40.00', notes: null, status: 'ACTIVE', kotId: null, kotNo: null }
const detail = { order: { id: 'ord9', orderNo: 7, orderType: 'DINE_IN', tableId: 't1', tableName: 'T1', status: 'OPEN', subtotal: '40.00', itemCount: 1, createdAt: '2026-12-01T10:00:00Z' }, notes: null, items: [line], kots: [] } as never
const preview = { pricesIncludeTax: false, subtotal: '40.00', discountTotal: '0.00', serviceChargeTotal: '0.00', taxTotal: '2.00', totalBeforeRoundOff: '42.00', roundOff: '0.00', grandTotal: '42.00', lines: [], taxSummary: [] }
const bill = (over: Record<string, unknown> = {}) => ({ ...preview, id: 'b1', orderId: 'ord9', orderNo: 7, billNumber: 'B-1', status: 'GENERATED', generatedAt: '2026-11-30T10:00:00Z', discountReason: null, amountPaid: '0.00', remaining: '42.00', customerName: null, lines: [], payments: [], ...over })

type Sent = { path: string; body: Record<string, unknown> | undefined }
function mock(sent: Sent[], rules: Record<string, (b: Record<string, unknown> | undefined) => unknown>) {
  vi.spyOn(lib, 'api').mockImplementation((path: string, init?: RequestInit) => {
    const body = init?.body ? JSON.parse(String(init.body)) : undefined
    sent.push({ path, body })
    for (const [k, f] of Object.entries(rules)) if (path.includes(k)) { try { return Promise.resolve(f(body) as never) } catch (e) { return Promise.reject(e) } }
    return Promise.reject(new Error('Unexpected request: ' + path))
  })
}
const panel = (role = 'OWNER') => render(<BillPanel order={detail} outletId="o1" restaurant="Spice Hub" role={role} onClose={vi.fn()} onChanged={vi.fn()} />)
const previews = (sent: Sent[]) => sent.filter((s) => s.path.endsWith('/bills/preview'))

describe('coupon on the bill', () => {
  it('applies a code through the preview, locks the manual discount, and can be removed', async () => {
    const sent: Sent[] = []
    mock(sent, { '/bills/preview': (b) => (b?.couponCode ? { ...preview, discountTotal: '10.00', grandTotal: '31.50', couponCode: 'DIWALI' } : preview), '/bills': () => [] })
    panel()
    await screen.findByLabelText('Bill totals')
    await userEvent.type(screen.getByLabelText('Coupon code'), 'diwali')
    await userEvent.click(screen.getByRole('button', { name: 'Apply coupon' }))
    expect(await screen.findByText(/Coupon DIWALI applied/)).toHaveTextContent('₹10.00')
    expect(previews(sent).at(-1)!.body).toMatchObject({ couponCode: 'diwali' })
    expect(screen.getByLabelText('Discount')).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'Remove coupon' }))
    await waitFor(() => expect(screen.queryByText(/Coupon DIWALI applied/)).toBeNull())
    expect(previews(sent).at(-1)!.body).not.toHaveProperty('couponCode')
    expect(screen.getByLabelText('Discount')).toBeEnabled()
  })

  it('says why a coupon is refused and goes back to the normal price', async () => {
    const sent: Sent[] = []
    mock(sent, { '/bills/preview': (b) => { if (b?.couponCode) throw new lib.ApiError(422, 'COUPON_EXPIRED', 'This coupon has expired'); return preview }, '/bills': () => [] })
    panel()
    await screen.findByLabelText('Bill totals')
    await userEvent.type(screen.getByLabelText('Coupon code'), 'OLD')
    await userEvent.click(screen.getByRole('button', { name: 'Apply coupon' }))
    expect(await screen.findByText('This coupon has expired')).toBeInTheDocument()
    await screen.findByLabelText('Bill totals')
    expect(screen.getByRole('button', { name: 'Apply coupon' })).toBeEnabled()
    expect(previews(sent).at(-1)!.body).not.toHaveProperty('couponCode')
  })
})

describe('complimentary bill', () => {
  it('needs a reason before anything is priced, then shows nothing to pay and blocks coupons and discounts', async () => {
    const sent: Sent[] = []
    mock(sent, { '/reason-codes': () => [{ id: 'r1', code: 'STAFF_MEAL', label: 'Staff meal', active: true }, { id: 'r2', code: 'OLD', label: 'Old', active: false }],
      '/bills/preview': (b) => (b?.complimentary ? { ...preview, grandTotal: '0.00', discountTotal: '40.00', taxTotal: '0.00', complimentary: true, ncTaxLiability: '2.00' } : preview), '/bills': () => [] })
    panel('CASHIER')
    await screen.findByLabelText('Bill totals')
    await userEvent.click(screen.getByLabelText(/This bill is free/))
    expect(screen.getByText(/manager's PIN is needed/)).toBeInTheDocument()
    expect(previews(sent).some((p) => p.body?.complimentary)).toBe(false)          // waits for a reason
    expect(screen.getByLabelText('Coupon code')).toBeDisabled(); expect(screen.getByLabelText('Discount')).toBeDisabled()
    const select = await screen.findByLabelText('Why is it free?')
    expect(screen.queryByRole('option', { name: 'Old' })).toBeNull()                // switched-off reasons are not offered
    await userEvent.selectOptions(select, 'STAFF_MEAL')
    expect(await screen.findByText('Complimentary: nothing to pay.')).toBeInTheDocument()
    expect(previews(sent).at(-1)!.body).toMatchObject({ complimentary: true, ncReasonCode: 'STAFF_MEAL' })
    expect(screen.getByText('Tax the restaurant bears')).toBeInTheDocument()
    await userEvent.click(screen.getByLabelText(/This bill is free/))
    await waitFor(() => expect(screen.getByLabelText('Coupon code')).toBeEnabled())
    expect(previews(sent).at(-1)!.body).not.toHaveProperty('complimentary')
  })

  it('asks a cashier for a manager PIN when the server wants one', async () => {
    const sent: Sent[] = []
    mock(sent, { '/reason-codes': () => [{ id: 'r1', code: 'STAFF_MEAL', label: 'Staff meal', active: true }], '/bills/preview': () => ({ ...preview, grandTotal: '0.00', complimentary: true }),
      '/orders/ord9/bills': (b) => { if (b === undefined) return []; throw new lib.ApiError(403, 'OVERRIDE_REQUIRED', 'A manager must approve') } })
    panel('CASHIER')
    await screen.findByLabelText('Bill totals')
    await userEvent.click(screen.getByLabelText(/This bill is free/))
    await userEvent.selectOptions(await screen.findByLabelText('Why is it free?'), 'STAFF_MEAL')
    await screen.findByText('Complimentary: nothing to pay.')
    await userEvent.click(screen.getByRole('button', { name: 'Generate bill' }))
    expect(await screen.findByText(/Giving a bill away needs a manager/)).toBeInTheDocument()
  })
})

describe('tips at payment', () => {
  it('offers quick percentages, counts the tip in the change and sends it with the payment', async () => {
    const sent: Sent[] = []
    const paid = bill({ status: 'PAID', amountPaid: '42.00', remaining: '0.00', tipTotal: '4.00', payments: [{ id: 'p1', method: 'CASH', amount: '42.00', status: 'SUCCESS', createdAt: '', tipAmount: '4.00', changeAmount: '54.00' }] })
    mock(sent, { '/billing-settings': () => ({ tipsEnabled: true }), '/tip-staff': () => [{ id: 'u1', name: 'Ravi', role: 'CAPTAIN' }], '/bills/preview': () => preview,
      '/bills/b1/payments': () => paid, '/bills/b1': () => paid, '/orders/ord9/bills': () => [bill()] })
    panel('CASHIER')
    await userEvent.click(await screen.findByRole('button', { name: 'Take payment' }))
    await userEvent.click(await screen.findByRole('button', { name: /^10% · ₹4\.00/ }))
    await userEvent.selectOptions(await screen.findByLabelText(/Who gets it/), 'u1')
    await userEvent.type(screen.getByLabelText('Cash given'), '100')
    expect(await screen.findByText(/Change to return/)).toHaveTextContent('₹54.00')       // 100 - 42 bill - 4 tip
    await userEvent.click(screen.getByRole('button', { name: 'Record payment' }))
    await screen.findByText(/Paid in full/)
    expect(sent.find((s) => s.path.endsWith('/payments'))!.body).toEqual({ method: 'CASH', amount: '42.00', tenderedAmount: '100', tipAmount: '4', tipStaffId: 'u1' })
    expect(screen.getByText(/\+ tip ₹4\.00/)).toBeInTheDocument()
  })

  it('hides the tip box when the outlet has tips switched off', async () => {
    const sent: Sent[] = []
    mock(sent, { '/billing-settings': () => ({ tipsEnabled: false }), '/bills/preview': () => preview, '/orders/ord9/bills': () => [bill()] })
    panel()
    await userEvent.click(await screen.findByRole('button', { name: 'Take payment' }))
    await screen.findByText(/Still to pay/)
    expect(screen.queryByText('Tip (optional)')).toBeNull()
  })
})

describe('TipBox', () => {
  it('rounds percentages to whole rupees, clears with No tip and rejects bad amounts', async () => {
    const onTip = vi.fn()
    const { rerender } = render(<TipBox base="333.00" tip="" onTip={onTip} staff="" onStaff={vi.fn()} staffList={[]} />)
    await userEvent.click(screen.getByRole('button', { name: /^5%/ })); expect(onTip).toHaveBeenLastCalledWith('17')      // 16.65 -> 17
    await userEvent.click(screen.getByRole('button', { name: /^15%/ })); expect(onTip).toHaveBeenLastCalledWith('50')     // 49.95 -> 50
    rerender(<TipBox base="333.00" tip="5.123" onTip={onTip} staff="" onStaff={vi.fn()} staffList={[]} />)
    expect(screen.getByRole('alert')).toHaveTextContent('at most 2 decimals')
    await userEvent.click(screen.getByRole('button', { name: 'No tip' })); expect(onTip).toHaveBeenLastCalledWith('')
  })
})

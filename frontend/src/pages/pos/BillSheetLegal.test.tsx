import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import BillSheet from './BillSheet'
import type { Bill } from './types'

const bill = { id: 'b', orderId: 'o', orderNo: 3, billNumber: 'B-1', status: 'GENERATED', generatedAt: '2026-01-01T10:00:00Z', pricesIncludeTax: false, subtotal: '100.00', discountTotal: '0.00', serviceChargeTotal: '0.00', taxTotal: '5.00',
  roundOff: '0.00', grandTotal: '105.00', amountPaid: '0', remaining: '105.00', payments: [], taxSummary: [],
  lines: [{ lineNo: 1, orderItemId: 'x', type: 'ITEM', name: 'Tea', quantity: '1', unitPrice: '100.00', gross: '100.00', discount: '0.00', tax: '5.00', total: '105.00', hsn: '2101', taxes: [] }] } as unknown as Bill

describe('BillSheet legal header', () => {
  it('prints the frozen seller details and HSN', () => {
    render(<BillSheet bill={{ ...bill, header: { documentTitle: 'TAX_INVOICE', legalName: 'Spice Hub Pvt Ltd', gstin: '27ABCDE1234F1Z5', fssai: null, stateCode: '27', printHsn: true } }} restaurant="Spice Hub" outlet={{ gstin: '99ZZZZZ9999Z1Z9' }} />)
    expect(screen.getByText('Tax Invoice')).toBeInTheDocument()
    expect(screen.getByText('Spice Hub Pvt Ltd')).toBeInTheDocument()
    expect(screen.getByText(/27ABCDE1234F1Z5/)).toBeInTheDocument()
    expect(screen.queryByText(/99ZZZZZ/)).toBeNull()
    expect(screen.getByText(/HSN 2101/)).toBeInTheDocument()
  })
  it('hides HSN when not enabled and speaks Hindi when asked', () => {
    render(<BillSheet bill={bill} restaurant="Spice Hub" outlet={{ billLanguage: 'hi' }} />)
    expect(screen.queryByText(/2101/)).toBeNull()
    expect(screen.getByText('कुल')).toBeInTheDocument()
  })
})

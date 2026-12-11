import { describe, expect, it } from 'vitest'
import { orderLabel } from './orderLabel'
describe('order label', () => {
  it('shows both numbers once the server has given its own', () => expect(orderLabel({ orderNo: 45, deviceOrderNo: 'C-12' })).toBe('#45 · C-12'))
  it('shows only the counter number until then', () => { expect(orderLabel({ orderNo: 0, deviceOrderNo: 'C-12' })).toBe('C-12'); expect(orderLabel({ deviceOrderNo: 'C-12' })).toBe('C-12') })
  it('shows only the server number for ordinary orders', () => { expect(orderLabel({ orderNo: 45 })).toBe('#45'); expect(orderLabel({ orderNo: 45, deviceOrderNo: null })).toBe('#45') })
  it('never shows an empty label', () => expect(orderLabel({ orderNo: 0 })).toBe('#—'))
})

import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { BillError, allocate, calculate, type CalcLine, type CalcOptions } from './billCalculator'

type Golden = { billCases: { name: string; input: CalcOptions & { lines: CalcLine[] }; expected: { error?: string; subtotal: string; discountTotal: string; taxTotal: string; totalBeforeRoundOff: string; roundOff: string; grandTotal: string;
  lines: { type: string; name: string; gross: string; discount: string; taxable: string; tax: string; total: string; comps: [string, string, string][] }[] } }[] }
const golden = JSON.parse(readFileSync(resolve(process.cwd(), '../tools/reference/golden_bill_vectors.json'), 'utf8')) as Golden
const m = (x: { toFixed: (n: number) => string }) => x.toFixed(2)

describe('billCalculator matches every golden vector (the same file the server is tested against)', () => {
  it('has the plan vectors V1 to V11 and the extras', () => { expect(golden.billCases.length).toBeGreaterThanOrEqual(11) })
  for (const c of golden.billCases) {
    it(c.name, () => {
      if (c.expected.error) { expect(() => calculate(c.input.lines, c.input)).toThrowError(c.expected.error); return }
      const r = calculate(c.input.lines, c.input), e = c.expected
      expect([m(r.subtotal), m(r.discountTotal), m(r.taxTotal), m(r.totalBeforeRoundOff), m(r.roundOff), m(r.grandTotal)]).toEqual([e.subtotal, e.discountTotal, e.taxTotal, e.totalBeforeRoundOff, e.roundOff, e.grandTotal])
      expect(r.lines.map((l) => [l.type, l.name, m(l.gross), m(l.discount), m(l.taxable), m(l.tax), m(l.total)])).toEqual(e.lines.map((l) => [l.type, l.name, l.gross, l.discount, l.taxable, l.tax, l.total]))
      expect(r.lines.map((l) => l.comps.map(([n, rate, tax]) => [n, rate.toString(), m(tax)]))).toEqual(e.lines.map((l) => l.comps.map(([n, rate, tax]) => [n, String(Number(rate)), tax])))
      const rev = calculate([...c.input.lines].reverse(), c.input); expect(m(rev.grandTotal)).toBe(m(r.grandTotal)); expect(m(rev.taxTotal)).toBe(m(r.taxTotal))   // input order never matters
    })
  }
})

describe('billCalculator edges', () => {
  it('reports the same error codes as the server', () => {
    const line: CalcLine = { id: 'a', name: 'A', qty: '1', unitPrice: '50' }
    try { calculate([line], { pricesIncludeTax: false, discount: ['AMOUNT', '50.01'] }) } catch (e) { expect((e as BillError).code).toBe('DISCOUNT_EXCEEDS_SUBTOTAL') }
    expect(() => calculate([line], { pricesIncludeTax: false, discount: ['PERCENT', '0'] })).toThrowError('VALIDATION_ERROR')
    expect(() => calculate([line], { pricesIncludeTax: false, discount: ['PERCENT', '100.01'] })).toThrowError('VALIDATION_ERROR')
    expect(() => calculate([line], { pricesIncludeTax: false, discount: ['AMOUNT', '0'] })).toThrowError('VALIDATION_ERROR')
  })
  it('allocates by largest remainder and always adds up', () => {
    expect(allocate(10, [1000, 1000, 1000])).toEqual([4, 3, 3])
    expect(allocate(0, [5, 5])).toEqual([0, 0]); expect(allocate(7, [0, 0])).toEqual([0, 0])
    for (let t = 1; t < 200; t++) expect(allocate(t, [333, 334, 1, 700]).reduce((a, b) => a + b, 0)).toBe(t)
  })
  it('zero total rate with tax-inclusive pricing adds no tax', () => {
    const r = calculate([{ id: 'a', name: 'A', qty: '1', unitPrice: '100', comps: [['X', '0'], ['Y', '0']] }], { pricesIncludeTax: true })
    expect(m(r.taxTotal)).toBe('0.00'); expect(m(r.grandTotal)).toBe('100.00')
  })
})

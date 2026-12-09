import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { billNumber, businessDate, deviceNo, fiscalYearLabel, MAX_BILL_SEQ } from './deviceRules'

type Rule = { fiscalYear?: { localDate: string; startMonth: number; expected: string }; businessDate?: { instant: string; tz: string; dayStartHour: number; expected: string } }
const golden = JSON.parse(readFileSync(resolve(process.cwd(), '../tools/reference/golden_bill_vectors.json'), 'utf8')) as { deviceRuleCases: Rule[] }

describe('device rules match every golden case (the file the server is tested against)', () => {
  it('has fiscal-year and business-date cases', () => {
    expect(golden.deviceRuleCases.some((c) => c.fiscalYear)).toBe(true); expect(golden.deviceRuleCases.some((c) => c.businessDate)).toBe(true)
  })
  golden.deviceRuleCases.forEach((c, i) => {
    it('case ' + i, () => {
      if (c.fiscalYear) expect(fiscalYearLabel(c.fiscalYear.localDate, c.fiscalYear.startMonth)).toBe(c.fiscalYear.expected)
      if (c.businessDate) expect(businessDate(c.businessDate.instant, c.businessDate.tz, c.businessDate.dayStartHour)).toBe(c.businessDate.expected)
    })
  })
})
describe('legal length', () => {
  it('a one-letter series number is 16 characters, the most GST rule 46 allows', () => { expect(billNumber('C', '2026-27', MAX_BILL_SEQ)).toHaveLength(16); expect(billNumber('C', '2026-27', MAX_BILL_SEQ + 1)).toHaveLength(17) })
  it('formats a bill number', () => { expect(billNumber('C', '2026-27', 41)).toBe('C-2026-27-000041') })
  it('device order numbers', () => { expect(deviceNo('C', 12)).toBe('C-12') })
})

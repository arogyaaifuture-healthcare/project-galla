import { describe, expect, it } from 'vitest'
import { inrGroup, rupees } from './format'
import { t } from './i18n'

describe('inrGroup', () => {
  it('groups the Indian way', () => {
    expect(inrGroup('100000')).toBe('1,00,000')
    expect(inrGroup('1234567.50')).toBe('12,34,567.50')
    expect(inrGroup('999')).toBe('999')
    expect(inrGroup('-12345.6')).toBe('-12,345.6')
    expect(rupees('100000')).toBe('₹1,00,000.00')
  })
})
describe('t', () => {
  it('translates and falls back to English', () => {
    expect(t('hi', 'total')).toBe('कुल')
    expect(t('fr', 'total')).toBe('Total')
    expect(t('hi', 'nope')).toBe('nope')
  })
})

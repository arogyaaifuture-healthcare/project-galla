import { describe, expect, it } from 'vitest'
import { runningRuleFor } from './priceRules'
import type { PosItem, PosPriceRule } from './types'

const item = { id: 'i1', categoryId: 'c1', name: 'Tea', shortCode: null, basePrice: '100.00', foodType: 'VEG', available: true, variants: [{ id: 'v1', name: 'Half', price: '60.00', active: true }], groupIds: [] } as PosItem
const rule = (o: Partial<PosPriceRule>): PosPriceRule => ({ id: 'r', name: 'Happy hour', scopeType: 'ITEM', menuItemId: 'i1', orderTypes: ['DINE_IN'], action: 'PRICE_OVERRIDE', price: '80.00', activeNow: true, ...o })

describe('runningRuleFor', () => {
  it('finds a running rule by item, size or category and the kind of order', () => {
    expect(runningRuleFor(item, [rule({})], 'DINE_IN')?.name).toBe('Happy hour')
    expect(runningRuleFor(item, [rule({ scopeType: 'VARIANT', menuItemId: null, variantId: 'v1' })], 'DINE_IN')).toBeDefined()
    expect(runningRuleFor(item, [rule({ scopeType: 'CATEGORY', menuItemId: null, categoryId: 'c1' })], 'DINE_IN')).toBeDefined()
  })
  it('ignores rules that are not running, are for another order type, or cover other things', () => {
    expect(runningRuleFor(item, [rule({ activeNow: false })], 'DINE_IN')).toBeUndefined()
    expect(runningRuleFor(item, [rule({})], 'DELIVERY')).toBeUndefined()
    expect(runningRuleFor(item, [rule({ menuItemId: 'other' })], 'DINE_IN')).toBeUndefined()
    expect(runningRuleFor(item, undefined, 'DINE_IN')).toBeUndefined()
  })
  it('only tags a table rule at its tables or areas', () => {
    const r = rule({ tableIds: ['t1'], areaIds: ['a1'] })
    expect(runningRuleFor(item, [r], 'DINE_IN', 't1', 'a9')).toBeDefined()
    expect(runningRuleFor(item, [r], 'DINE_IN', 't2', 'a1')).toBeDefined()
    expect(runningRuleFor(item, [r], 'DINE_IN', 't2', 'a2')).toBeUndefined()
    expect(runningRuleFor(item, [r], 'DINE_IN', null, null)).toBeUndefined()
  })
})

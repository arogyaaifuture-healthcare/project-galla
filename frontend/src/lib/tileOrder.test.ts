import { describe, expect, it } from 'vitest'
import { applyOrder, moveBy, moveNear } from './tileOrder'

const D = ['a', 'b', 'c', 'd']
describe('tile order', () => {
  it('uses the default order when nothing is saved', () => { expect(applyOrder(['c', 'a', 'b'], null, D)).toEqual(['a', 'b', 'c']) })
  it('applies a saved order, drops missing tiles and appends new ones', () => { expect(applyOrder(['a', 'b', 'c', 'd'], ['d', 'x', 'b'], D)).toEqual(['d', 'b', 'a', 'c']) })
  it('ignores duplicates in a damaged saved order', () => { expect(applyOrder(['a', 'b'], ['b', 'b', 'a'], D)).toEqual(['b', 'a']) })
  it('moves up and down but not past the ends', () => {
    expect(moveBy(D, 'c', -1)).toEqual(['a', 'c', 'b', 'd']); expect(moveBy(D, 'c', 1)).toEqual(['a', 'b', 'd', 'c'])
    expect(moveBy(D, 'a', -1)).toBe(D); expect(moveBy(D, 'd', 1)).toBe(D)
  })
  it('moves next to a target', () => { expect(moveNear(D, 'd', 'a', false)).toEqual(['d', 'a', 'b', 'c']); expect(moveNear(D, 'a', 'c', true)).toEqual(['b', 'c', 'a', 'd']); expect(moveNear(D, 'a', 'a', true)).toBe(D) })
})

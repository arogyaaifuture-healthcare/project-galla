import { beforeEach, describe, expect, it } from 'vitest'
import { chooseOutlet, chosenFirst, selectedOutlet } from './outlet'

const list = [{ id: 'a' }, { id: 'b' }, { id: 'c' }]
describe('outlet choice', () => {
  beforeEach(() => localStorage.clear())
  it('puts the chosen outlet first and keeps the order of the rest', () => {
    expect(chosenFirst(list, 'c').map((o) => o.id)).toEqual(['c', 'a', 'b'])
    expect(chosenFirst(list, 'a').map((o) => o.id)).toEqual(['a', 'b', 'c'])
  })
  it('ignores an unknown or missing choice', () => {
    expect(chosenFirst(list, 'zzz')).toBe(list); expect(chosenFirst(list, null)).toBe(list)
  })
  it('remembers the choice in the browser', () => {
    expect(selectedOutlet()).toBeNull(); chooseOutlet('b'); expect(selectedOutlet()).toBe('b'); expect(chosenFirst(list)[0].id).toBe('b')
  })
})

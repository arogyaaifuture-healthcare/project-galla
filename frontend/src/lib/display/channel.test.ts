import { describe, expect, it } from 'vitest'
import { displayPath } from './channel'

describe('display route', () => {
  it('matches /display only', () => { expect(displayPath('/display')).toBe(true); expect(displayPath('/display/')).toBe(true); expect(displayPath('/displays')).toBe(false); expect(displayPath('/')).toBe(false) })
})

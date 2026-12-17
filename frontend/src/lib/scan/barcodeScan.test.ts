import { describe, expect, it } from 'vitest'
import { createScanDetector } from './barcodeScan'

const type = (d: ReturnType<typeof createScanDetector>, s: string, start: number, gap: number) => { let t = start; for (const c of s) { d.key(c, t); t += gap } return t }

describe('scan detector', () => {
  it('treats a fast burst ending in Enter as a scan', () => {
    const d = createScanDetector(); const t = type(d, '8901234', 1000, 10)
    expect(d.key('Enter', t)).toBe('8901234')
  })
  it('never treats slow typing as a scan', () => {
    const d = createScanDetector(); const t = type(d, '8901234', 1000, 120)
    expect(d.key('Enter', t)).toBeNull()
  })
  it('ignores bursts shorter than 4 characters', () => {
    const d = createScanDetector(); const t = type(d, '123', 1000, 5)
    expect(d.key('Enter', t)).toBeNull()
  })
  it('a slow start followed by a fast burst scans only the fast part', () => {
    const d = createScanDetector(); d.key('x', 100); const t = type(d, '55512', 5000, 10)
    expect(d.key('Enter', t)).toBe('55512')
  })
  it('resets after each scan', () => {
    const d = createScanDetector(); let t = type(d, '11112', 0, 5); expect(d.key('Enter', t)).toBe('11112')
    t = type(d, '33334', 9000, 5); expect(d.key('Enter', t)).toBe('33334')
  })
})

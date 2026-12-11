import { beforeEach, describe, expect, it } from 'vitest'
import { CLOCK_TOLERANCE_MS, lockMessage, lockState, noteOffline, noteOnline, offlineSince } from './guard'

const H = 3_600_000
beforeEach(() => localStorage.clear())
describe('how long a counter may work offline', () => {
  it('is fine while online and right after going offline', () => { expect(lockState(72, 1_000)).toBe('OK'); noteOffline(1_000); expect(offlineSince()).toBe(1_000); expect(lockState(72, 1_000 + 71 * H)).toBe('OK') })
  it('pauses billing after the limit and lets it go again once the server answers', () => {
    noteOffline(0); expect(lockState(72, 73 * H)).toBe('EXPIRED'); noteOnline(73 * H); expect(offlineSince()).toBeNull(); expect(lockState(72, 74 * H)).toBe('OK')
  })
  it('does not restart the clock on every offline action', () => { noteOffline(0); noteOffline(10 * H); expect(offlineSince()).toBe(0) })
  it('locks when the device clock is set back while offline, but forgives a small drift', () => {
    noteOffline(10 * H); noteOffline(20 * H); expect(lockState(72, 20 * H - CLOCK_TOLERANCE_MS + 1)).toBe('OK'); expect(lockState(72, 15 * H)).toBe('CLOCK_BACK')
  })
  it('stops selling at the subscription end even with offline hours left', () => {
    noteOffline(0); const until = new Date(10 * H).toISOString(); expect(lockState(72, 9 * H, until)).toBe('OK'); expect(lockState(72, 11 * H, until)).toBe('SUBSCRIPTION'); expect(lockState(72, 11 * H, null)).toBe('OK')
  })
  it('does not apply a subscription end while online', () => { expect(lockState(72, 11 * H, new Date(10 * H).toISOString())).toBe('OK') })
  it('explains each case in plain words', () => { expect(lockMessage('EXPIRED', 72)).toContain('72 hours'); expect(lockMessage('CLOCK_BACK', 72)).toContain('clock'); expect(lockMessage('SUBSCRIPTION', 72)).toContain('subscription') })
})

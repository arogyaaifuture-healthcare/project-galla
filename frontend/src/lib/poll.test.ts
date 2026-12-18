import { afterEach, describe, expect, it, vi } from 'vitest'
import { pollEvery } from './poll'

afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks() })
const setVisibility = (v: 'visible' | 'hidden') => { Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => v }) }

describe('pollEvery', () => {
  it('calls on a schedule and stops when told', () => {
    vi.useFakeTimers(); setVisibility('visible'); const fn = vi.fn(); const stop = pollEvery(fn, 1000)
    vi.advanceTimersByTime(3500); expect(fn.mock.calls.length).toBeGreaterThanOrEqual(3); expect(fn.mock.calls.length).toBeLessThanOrEqual(4)
    stop(); const n = fn.mock.calls.length; vi.advanceTimersByTime(5000); expect(fn.mock.calls.length).toBe(n)
  })
  it('asks for nothing while hidden and refreshes when shown again', () => {
    vi.useFakeTimers(); setVisibility('hidden'); const fn = vi.fn(); const stop = pollEvery(fn, 1000)
    vi.advanceTimersByTime(10_000); expect(fn).not.toHaveBeenCalled()
    setVisibility('visible'); document.dispatchEvent(new Event('visibilitychange')); expect(fn).toHaveBeenCalledTimes(1)
    stop()
  })
})

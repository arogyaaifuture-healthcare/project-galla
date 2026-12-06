import { afterEach, describe, expect, it, vi } from 'vitest'
import { disableActionSounds, enableActionSounds, playActionSound } from './actionSounds'

afterEach(() => { disableActionSounds(); vi.restoreAllMocks(); vi.unstubAllGlobals() })

describe('action sounds', () => {
  it('only plays after enabling and stops when muted', async () => {
    const start = vi.fn()
    const stop = vi.fn()
    let fail = false
    class FakeAudio {
      state = 'running'
      currentTime = 0
      destination = {}
      resume = vi.fn().mockResolvedValue(undefined)
      createOscillator() { if (fail) throw new Error('device error'); return { type: '', frequency: { value: 0 }, connect: () => ({ connect: vi.fn() }), start, stop } }
      createGain() { return { gain: { setValueAtTime: vi.fn(), exponentialRampToValueAtTime: vi.fn() } } }
    }
    vi.stubGlobal('AudioContext', FakeAudio)
    playActionSound('payment')
    expect(start).not.toHaveBeenCalled()
    await enableActionSounds()
    playActionSound('payment')
    expect(start).toHaveBeenCalledTimes(3)
    expect(stop).toHaveBeenCalledTimes(3)
    disableActionSounds()
    playActionSound('order')
    expect(start).toHaveBeenCalledTimes(3)
    await enableActionSounds()
    fail = true
    const error = vi.fn()
    window.addEventListener('galla:action-sound-error', error)
    expect(() => playActionSound('order')).not.toThrow()
    expect(error).toHaveBeenCalledTimes(1)
    window.removeEventListener('galla:action-sound-error', error)
  })
})

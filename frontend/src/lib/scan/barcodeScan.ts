/** Keyboard-wedge barcode scanners "type" the code very fast and press Enter. A person never types that fast. */
export const SCAN_MAX_GAP_MS = 35
export const SCAN_MIN_LENGTH = 4

export type ScanDetector = { key: (key: string, now: number) => string | null; reset: () => void }

/** Feed every keydown; returns the code when Enter ends a burst of at least `minLength` characters with gaps of at most `maxGap` ms. */
export function createScanDetector(maxGap = SCAN_MAX_GAP_MS, minLength = SCAN_MIN_LENGTH): ScanDetector {
  let buf = ''
  let last = 0
  const reset = () => { buf = ''; last = 0 }
  return {
    reset,
    key(key, now) {
      if (key === 'Enter') {
        const code = buf.length >= minLength && now - last <= maxGap ? buf : null
        reset()
        return code
      }
      if (key.length !== 1) return null
      if (buf && now - last > maxGap) buf = ''
      buf += key
      last = now
      return null
    },
  }
}

/** Short beep for a successful scan; silent when the browser has no audio. */
export function scanBeep() {
  try {
    const Ctx = window.AudioContext ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
    if (!Ctx) return
    const ctx = new Ctx(); const o = ctx.createOscillator(); const g = ctx.createGain()
    o.frequency.value = 1400; g.gain.value = 0.08; o.connect(g); g.connect(ctx.destination)
    o.start(); o.stop(ctx.currentTime + 0.08); o.onended = () => { void ctx.close() }
  } catch { /* no sound is fine */ }
}

/** Kitchen chimes. Browsers only allow audio after a tap, so sound stays off until enableSound() runs from a click. */
let ctx: AudioContext | null = null
type Win = Window & { webkitAudioContext?: typeof AudioContext }
export function enableSound(): boolean {
  try {
    const C = window.AudioContext ?? (window as Win).webkitAudioContext
    if (!C) return false
    ctx ??= new C(); void ctx.resume(); return true
  } catch { return false }
}
export const soundRunning = () => ctx?.state === 'running'
const SEQ = { new: [[880, 0], [1175, 0.16]], late: [[392, 0], [330, 0.2], [392, 0.4], [330, 0.6]], offer: [[988, 0], [1319, 0.18], [988, 0.5], [1319, 0.68]] } as const
export function chime(kind: 'new' | 'late' | 'offer') {
  if (!ctx || ctx.state !== 'running') return
  const t0 = ctx.currentTime
  for (const [f, at] of SEQ[kind]) {
    const o = ctx.createOscillator(); const g = ctx.createGain()
    o.type = kind === 'late' ? 'square' : 'sine'; o.frequency.value = f
    g.gain.setValueAtTime(0.0001, t0 + at); g.gain.exponentialRampToValueAtTime(0.18, t0 + at + 0.02); g.gain.exponentialRampToValueAtTime(0.0001, t0 + at + 0.18)
    o.connect(g).connect(ctx.destination); o.start(t0 + at); o.stop(t0 + at + 0.2)
  }
}

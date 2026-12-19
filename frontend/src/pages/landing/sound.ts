/** Tiny synthesized sound cues for the landing page (no audio files). Silent until the visitor has clicked or pressed a key once, and it can be switched off. */
export type Cue = 'order' | 'kitchen' | 'bill' | 'pay' | 'menu' | 'tables' | 'staff' | 'reports' | 'online' | 'stock' | 'offers' | 'more' | 'chef'
type Ctx = AudioContext
const KEY = 'galla-landing-sound'
let ctx: Ctx | null = null; let unlocked = false; let last = 0; let on = true
try { on = localStorage.getItem(KEY) !== 'off' } catch { /* storage may be blocked */ }

export const soundOn = () => on
export function setSoundOn(v: boolean) { on = v; try { localStorage.setItem(KEY, v ? 'on' : 'off') } catch { /* ignore */ } }

function make(): Ctx | null {
  if (ctx) return ctx
  const C = (window as unknown as { AudioContext?: typeof AudioContext; webkitAudioContext?: typeof AudioContext }).AudioContext ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
  if (!C) return null
  try { ctx = new C() } catch { ctx = null }
  return ctx
}
/** Browsers only allow sound after a gesture, so the first click, tap or key press unlocks it. */
export function armSound(): () => void {
  const go = () => { unlocked = true; const c = make(); if (c && c.state === 'suspended') void c.resume().catch(() => undefined) }
  const ev = ['pointerdown', 'keydown'] as const
  ev.forEach((e) => window.addEventListener(e, go, { once: true, passive: true }))
  return () => ev.forEach((e) => window.removeEventListener(e, go))
}

function tone(c: Ctx, f: number, t: number, d: number, type: OscillatorType = 'sine', v = 0.16, to?: number) {
  const o = c.createOscillator(); const g = c.createGain()
  o.type = type; o.frequency.setValueAtTime(f, t); if (to) o.frequency.exponentialRampToValueAtTime(to, t + d)
  g.gain.setValueAtTime(0.0001, t); g.gain.exponentialRampToValueAtTime(v, t + 0.01); g.gain.exponentialRampToValueAtTime(0.0001, t + d)
  o.connect(g).connect(c.destination); o.start(t); o.stop(t + d + 0.02)
}
function noise(c: Ctx, t: number, d: number, v = 0.08, hp = 3000) {
  const n = Math.max(1, Math.floor(c.sampleRate * d)); const b = c.createBuffer(1, n, c.sampleRate); const a = b.getChannelData(0)
  for (let i = 0; i < n; i++) a[i] = (Math.random() * 2 - 1) * (1 - i / n)
  const s = c.createBufferSource(); s.buffer = b; const f = c.createBiquadFilter(); f.type = 'highpass'; f.frequency.value = hp
  const g = c.createGain(); g.gain.value = v; s.connect(f).connect(g).connect(c.destination); s.start(t)
}

const PLAY: Record<Cue, (c: Ctx, t: number) => void> = {
  order: (c, t) => { tone(c, 988, t, 0.5, 'sine', 0.14); tone(c, 1319, t + 0.12, 0.6, 'sine', 0.12) },                           // service bell
  kitchen: (c, t) => { noise(c, t, 0.55, 0.07, 2500); tone(c, 1568, t + 0.4, 0.4, 'triangle', 0.1) },                           // sizzle then ding
  bill: (c, t) => { for (let i = 0; i < 7; i++) tone(c, 1700 + (i % 2) * 260, t + i * 0.055, 0.04, 'square', 0.05); tone(c, 2200, t + 0.45, 0.12, 'sine', 0.08) }, // receipt printer
  pay: (c, t) => { tone(c, 1568, t, 0.35, 'triangle', 0.14); tone(c, 2093, t + 0.09, 0.55, 'triangle', 0.14); tone(c, 2637, t + 0.18, 0.7, 'sine', 0.09); noise(c, t + 0.28, 0.25, 0.035, 6000) }, // coins
  menu: (c, t) => { tone(c, 520, t, 0.12, 'sine', 0.16, 900) },                                                                  // pop
  tables: (c, t) => { tone(c, 220, t, 0.09, 'triangle', 0.2, 140); tone(c, 260, t + 0.14, 0.09, 'triangle', 0.16, 160) },       // wood knock
  staff: (c, t) => { tone(c, 659, t, 0.3, 'sine', 0.12); tone(c, 784, t + 0.1, 0.35, 'sine', 0.1) },
  reports: (c, t) => { [523, 659, 784, 1047].forEach((f, i) => tone(c, f, t + i * 0.07, 0.25, 'triangle', 0.1)) },              // rising
  online: (c, t) => { tone(c, 880, t, 0.1, 'square', 0.06); tone(c, 880, t + 0.16, 0.1, 'square', 0.06) },                      // beep beep
  stock: (c, t) => { tone(c, 110, t, 0.18, 'sine', 0.25, 55); noise(c, t, 0.08, 0.04, 800) },                                   // box thud
  offers: (c, t) => { [1568, 2093, 2637, 3136].forEach((f, i) => tone(c, f, t + i * 0.05, 0.3, 'sine', 0.07)) },                // sparkle
  more: (c, t) => { tone(c, 300, t, 0.3, 'sine', 0.08, 900) },
  chef: (c, t) => { tone(c, 988, t, 0.45, 'sine', 0.12); tone(c, 1480, t + 0.1, 0.5, 'sine', 0.09) },
}
/** Play a cue if sound is on, unlocked by a gesture and not played in the last moment (so sweeping the mouse is not noisy). */
export function cue(k: Cue) {
  if (!on || !unlocked) return
  const now = Date.now(); if (now - last < 450) return
  const c = make(); if (!c || c.state !== 'running') return
  last = now
  try { PLAY[k](c, c.currentTime + 0.01) } catch { /* sound is a nicety, never an error */ }
}

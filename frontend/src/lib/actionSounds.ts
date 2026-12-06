type Sound = 'order' | 'kitchen' | 'payment'
type AudioWindow = Window & { webkitAudioContext?: typeof AudioContext }

const notes: Record<Sound, readonly [number, number][]> = {
  order: [[660, 0], [880, 0.13]],
  kitchen: [[520, 0], [660, 0.13], [780, 0.26]],
  payment: [[784, 0], [1047, 0.13], [1319, 0.26]],
}
let audio: AudioContext | null = null
let enabled = false
let pendingOrders = 0
const localOrders = new Set<string>()

export async function enableActionSounds() {
  const Audio = window.AudioContext ?? (window as AudioWindow).webkitAudioContext
  if (!Audio) throw new Error('Sound is not supported by this browser.')
  audio ??= new Audio()
  await audio.resume()
  if (audio.state !== 'running') throw new Error('The browser could not enable sound. Check your device settings.')
  enabled = true
}

export function disableActionSounds() { enabled = false }
export function orderCreationStarted() { pendingOrders++ }
export function orderCreationFinished(id?: string) {
  if (id && enabled) localOrders.add(id)
  pendingOrders = Math.max(0, pendingOrders - 1)
}
export function orderCreationPending() { return pendingOrders > 0 }
export function wasCreatedLocally(id: string) { return localOrders.has(id) }
export function clearLocalOrders() { localOrders.clear() }

export function playActionSound(kind: Sound) {
  if (!enabled) return
  try {
    if (!audio || audio.state !== 'running') throw new Error('Sound paused. Enable it again to hear alerts.')
    const start = audio.currentTime
    for (const [frequency, offset] of notes[kind]) {
      const oscillator = audio.createOscillator()
      const gain = audio.createGain()
      oscillator.type = 'sine'; oscillator.frequency.value = frequency
      gain.gain.setValueAtTime(0.0001, start + offset)
      gain.gain.exponentialRampToValueAtTime(0.10, start + offset + 0.02)
      gain.gain.exponentialRampToValueAtTime(0.0001, start + offset + 0.16)
      oscillator.connect(gain).connect(audio.destination)
      oscillator.start(start + offset); oscillator.stop(start + offset + 0.18)
    }
  } catch {
    enabled = false
    window.dispatchEvent(new CustomEvent('galla:action-sound-error', { detail: 'Sound paused. Enable it again to hear alerts.' }))
  }
}

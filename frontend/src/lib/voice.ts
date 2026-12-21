/** Spoken alerts. Uses the browser's own speech voice, so it works only while Galla is open and the screen is awake; nothing here runs in the background. */
const KEY = 'galla.voice'

export const voiceSupported = () => typeof window !== 'undefined' && 'speechSynthesis' in window && typeof SpeechSynthesisUtterance !== 'undefined'
export function voiceWanted(): boolean { try { return localStorage.getItem(KEY) === '1' } catch { return false } }
export function rememberVoice(on: boolean) { try { if (on) localStorage.setItem(KEY, '1'); else localStorage.removeItem(KEY) } catch { /* private window: stays off next time */ } }

export function speak(text: string) {
  if (!voiceSupported()) return
  try {
    const u = new SpeechSynthesisUtterance(text); u.lang = 'en-IN'; u.rate = 0.95
    window.speechSynthesis.cancel(); window.speechSynthesis.speak(u)
  } catch { /* a voice that cannot start is not worth an error */ }
}
export function stopSpeaking() { if (voiceSupported()) try { window.speechSynthesis.cancel() } catch { /* nothing to stop */ } }

/** What to say when a count goes up. Says nothing when it stays or goes down. */
export function announcement(prev: { online: number; ready: number }, next: { online: number; ready: number }): string | null {
  const parts: string[] = []
  if (next.online > prev.online) parts.push(next.online === 1 ? 'New online order. 1 order is waiting for you.' : `New online order. ${next.online} orders are waiting for you.`)
  if (next.ready > prev.ready) parts.push(next.ready === 1 ? '1 item is ready for pickup.' : `${next.ready} items are ready for pickup.`)
  return parts.length ? parts.join(' ') : null
}

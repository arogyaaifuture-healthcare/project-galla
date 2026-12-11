/**
 * How long a terminal may keep working without the internet (the outlet's "offline hours", default 72, plan 24.7).
 * The clock starts when the connection is first lost and stops when the server answers again. If the device clock is moved backwards while offline,
 * the terminal locks instead of trusting it, because a moved-back clock could hide how long it has really been offline.
 */
export type LockState = 'OK' | 'EXPIRED' | 'CLOCK_BACK' | 'SUBSCRIPTION'
const SINCE = 'galla:offline-since', SEEN = 'galla:last-seen'
export const CLOCK_TOLERANCE_MS = 5 * 60_000
const read = (k: string): number | null => { try { const v = localStorage.getItem(k); return v ? Number(v) : null } catch { return null } }
const write = (k: string, v: number | null) => { try { v === null ? localStorage.removeItem(k) : localStorage.setItem(k, String(v)) } catch { /* private mode: no limit can be kept */ } }

/** The server answered: the offline period is over. */
export function noteOnline(now: number = Date.now()): void { write(SINCE, null); write(SEEN, now) }
/** Work was done without the internet. The first call starts the offline period. */
export function noteOffline(now: number = Date.now()): void { if (read(SINCE) === null) write(SINCE, now); const seen = read(SEEN); write(SEEN, seen === null ? now : Math.max(seen, now)) }
export const offlineSince = (): number | null => read(SINCE)

/** `until` is when the subscription stops allowing sales (from the last billing pack); a counter never keeps selling past it, however much offline time is left. */
export function lockState(maxHours: number, now: number = Date.now(), until?: string | null): LockState {
  const since = read(SINCE); if (since === null) return 'OK'
  const seen = read(SEEN)
  if (seen !== null && now < seen - CLOCK_TOLERANCE_MS) return 'CLOCK_BACK'
  if (until && now >= Date.parse(until)) return 'SUBSCRIPTION'
  return now - since > maxHours * 3_600_000 ? 'EXPIRED' : 'OK'
}
export const lockMessage = (s: LockState, maxHours: number): string => s === 'SUBSCRIPTION'
  ? 'The subscription ended while this counter was offline, so billing is paused. Connect to the internet and renew to continue. Your unsent orders are safe and will still be taken in.'
  : s === 'CLOCK_BACK'
  ? 'This device’s clock was set back while offline, so billing is paused. Connect to the internet to continue. Your unsent orders are safe.'
  : `This counter has been offline for more than ${maxHours} hours, so billing is paused. Connect to the internet to continue. Your unsent orders are safe.`

export type TerminalRow = {
  id: string; outletId: string; name: string; seriesCode: string; status: 'PENDING' | 'ACTIVE' | 'REVOKED'; pairedAt: string | null; timesPaired: number; lastSeenAt: string | null
  online: boolean; pendingCount: number; lastReportedSeq: number | null; lastReportedFiscalYear: string | null; clockSkewSeconds: number | null; appVersion: string | null; pairingExpiresAt: string | null
}
export type NewTerminal = { id: string; name: string; seriesCode: string; pairingCode: string; pairingExpiresAt: string }

/** Series letters the owner can still choose: A to Z without B, and never one already used in this outlet (a switched-off terminal keeps its letter). */
export const SERIES_LETTERS = 'ACDEFGHIJKLMNOPQRSTUVWXYZ'.split('')
export const freeLetters = (rows: TerminalRow[]) => SERIES_LETTERS.filter((l) => !rows.some((r) => r.seriesCode === l))

export function statusText(r: TerminalRow): { text: string; tone: 'now' | 'wait' | 'off' } {
  if (r.status === 'REVOKED') return { text: 'Switched off', tone: 'off' }
  if (r.status === 'PENDING') return { text: 'Waiting to be paired', tone: 'wait' }
  return r.online ? { text: 'Online', tone: 'now' } : { text: 'Not seen lately', tone: 'wait' }
}
/** A device clock more than 5 minutes away from the server's makes bill times wrong; tell the owner. */
export const clockOff = (r: TerminalRow) => r.clockSkewSeconds !== null && Math.abs(r.clockSkewSeconds) > 300

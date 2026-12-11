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

/** What a difference found while an offline order was sent means, in the owner's words. */
export const conflictText = (type: string): string => ({
  TABLE_CONFLICT: 'Two counters opened an order on the same table while offline. Both orders were kept. Please check the table.',
  ITEM_INACTIVE: 'An item that was switched off was sold from the saved menu. The sale was kept.',
  PRICE_CHANGED: 'The price on the counter differed from the price in Galla (for example a price rule or a price change). The counter’s price was kept.',
  NUMBER_GAP: 'Some bill numbers from this counter are missing. They may have been printed on a counter that never reached Galla. Check the Missing bill numbers list below.',
  CLOCK_SKEW: 'The clock on this counter was wrong when the order was made, so the order time may be off. Fix the date and time on that device.',
  USER_DEACTIVATED: 'A bill was made by someone who was switched off by the time it reached Galla. The sale was kept. Please check it.',
  LATE_FOR_CLOSED_DAY: 'A bill reached Galla after its day was already closed. It was kept under its own date. Check the day’s totals.',
  CALC_MISMATCH: 'The bill total on the counter differs from what Galla calculates. The bill was kept as printed. Please check it against the customer’s copy.',
} as Record<string, string>)[type] ?? 'Galla found a difference in an order sent from a counter.'
export const rejectedText = (code: string | null): string => ({
  MENU_ITEM_UNKNOWN: 'An item on this order no longer exists in Galla.',
  SERIES_MISMATCH: 'A bill number did not belong to this counter’s letter.',
  BILL_NUMBER_MALFORMED: 'A bill number was not in the expected form.',
  BILL_NUMBER_DUPLICATE: 'A bill number was already used.',
  PAYMENT_METHOD_INVALID: 'A payment method is not allowed offline.',
  PAYMENT_ACCOUNT_INVALID: 'A UPI payment used a UPI account that does not belong to this restaurant.',
  SHIFT_REQUIRED: 'This restaurant takes payments inside a cash shift, and no shift was open for this cashier at that time.',
  SUBSCRIPTION_INACTIVE: 'This sale was made after the subscription ended, so it was not taken in. It is kept: renew the subscription and press Try again.',
  OFFLINE_DISABLED: 'Offline billing is switched off for this outlet.',
  CREATED_AFTER_SWITCH_OFF: 'This order was made after the counter was switched off, so it was not taken in.',
  PAYLOAD_INVALID: 'The order was incomplete.',
} as Record<string, string>)[code ?? ''] ?? 'Galla could not accept this order.'


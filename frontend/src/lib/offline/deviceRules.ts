// Rules a terminal needs while offline (plan 5.5, 5.6, 24.4). Same results as tools/reference/deviceRules.mjs and the server;
// both are checked against tools/reference/golden_bill_vectors.json (deviceRuleCases).

/** "2026-27" for a financial year starting in April, "2026" when it starts in January. `localDate` is YYYY-MM-DD in the outlet's time zone. */
export function fiscalYearLabel(localDate: string, startMonth: number): string {
  const y = Number(localDate.slice(0, 4)), m = Number(localDate.slice(5, 7))
  if (startMonth === 1) return String(y)
  const s = m >= startMonth ? y : y - 1
  return `${s}-${String((s + 1) % 100).padStart(2, '0')}`
}

/** The restaurant's trading day: the local time minus the hour the day starts, as a calendar date (a 1 am sale with a 4 am day start belongs to yesterday). */
export function businessDate(instantIso: string, timeZone: string, dayStartHour: number): string {
  const t = new Date(instantIso).getTime() - dayStartHour * 3_600_000
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(new Date(t))
  const g = (k: string) => parts.find((p) => p.type === k)!.value
  return `${g('year')}-${g('month')}-${g('day')}`
}

/** `C-2026-27-000041`. A terminal series is one letter so the whole number stays within the 16 characters GST rule 46 allows. */
export const billNumber = (series: string, fiscalYear: string, seq: number) => `${series}-${fiscalYear}-${String(seq).padStart(6, '0')}`
/** The bill series runs to 999999 a year per terminal; one more would make a 17-character number. */
export const MAX_BILL_SEQ = 999_999
/** Order and kitchen-ticket numbers the terminal prints before the server gives its own: `C-12`. */
export const deviceNo = (series: string, n: number) => `${series}-${n}`

export type Coupon = {
  id: string; outletId: string | null; code: string; description: string | null; discountType: 'PERCENT' | 'AMOUNT'; value: string; maxDiscount: string | null; minBill: string
  validFrom: string | null; validTo: string | null; weekdays: number[]; orderTypes: string[]; usageLimitTotal: number | null; usageLimitPerCustomer: number | null; usageLimitPerDay: number | null
  active: boolean; used: number; createdAt: string
}
export const DAY_NAMES = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun']
export const TYPE_NAMES: Record<string, string> = { DINE_IN: 'Dine-in', TAKEAWAY: 'Takeaway', DELIVERY: 'Delivery' }
const trim = (v: string) => (v.includes('.') ? v.replace(/\.?0+$/, '') : v)

/** "10% off, up to ₹50" or "₹100 off". */
export function offerText(c: Pick<Coupon, 'discountType' | 'value' | 'maxDiscount'>): string {
  return c.discountType === 'PERCENT' ? `${trim(c.value)}% off${c.maxDiscount ? `, up to ₹${trim(c.maxDiscount)}` : ''}` : `₹${trim(c.value)} off`
}

/** The conditions worth showing, in the order a cashier would ask about them. Empty when the coupon works any time. */
export function conditions(c: Coupon): string[] {
  const out: string[] = []
  if (Number(c.minBill) > 0) out.push(`Bill of ₹${trim(c.minBill)} or more`)
  if (c.weekdays.length < 7) out.push(c.weekdays.map((d) => DAY_NAMES[d - 1]).join(', '))
  if (c.orderTypes.length < 3) out.push(c.orderTypes.map((t) => TYPE_NAMES[t] ?? t).join(', '))
  if (c.usageLimitTotal) out.push(`${c.usageLimitTotal} uses in all`)
  if (c.usageLimitPerDay) out.push(`${c.usageLimitPerDay} per day`)
  if (c.usageLimitPerCustomer) out.push(`${c.usageLimitPerCustomer} per guest`)
  return out
}

/** A datetime-local box value ("2026-12-31T18:00") to the ISO moment the server wants, or null when empty or not a real date. */
export function toIso(local: string): string | null {
  if (!local) return null
  const d = new Date(local); return Number.isNaN(d.getTime()) ? null : d.toISOString()
}
/** ISO moment back to what a datetime-local box shows, in the browser's own zone. */
export function toLocalBox(iso: string | null): string {
  if (!iso) return ''
  const d = new Date(iso); if (Number.isNaN(d.getTime())) return ''
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`
}
export function status(c: Coupon, now = Date.now()): { label: string; tone: 'ok' | 'muted' | 'warn' } {
  if (!c.active) return { label: 'Switched off', tone: 'muted' }
  if (c.validTo && new Date(c.validTo).getTime() <= now) return { label: 'Expired', tone: 'warn' }
  if (c.validFrom && new Date(c.validFrom).getTime() > now) return { label: 'Not started', tone: 'warn' }
  if (c.usageLimitTotal && c.used >= c.usageLimitTotal) return { label: 'All used', tone: 'warn' }
  return { label: 'Running', tone: 'ok' }
}

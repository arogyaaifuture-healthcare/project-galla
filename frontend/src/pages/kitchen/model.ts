export type Status = 'NEW' | 'PREPARING' | 'READY' | 'SERVED'
export type Item = { id: string; name: string; quantity: string; notes?: string | null; modifiers: string[]; status: Status }
export type Card = { kotId: string; kotNo: number; orderId?: string; orderNo: number; orderType: string; tableName?: string | null; ageMinutes: number; level: 'NORMAL' | 'WARN' | 'LATE' | 'DONE'; items: Item[] }
export type Station = { id?: string | null; name: string; warnMinutes: number; lateMinutes: number; cards: Card[] }
export type Board = { serverTime: string; stations: Station[] }

export const where = (c: { orderType: string; tableName?: string | null }) => (c.orderType === 'DINE_IN' ? `Table ${c.tableName ?? '?'}` : c.orderType === 'TAKEAWAY' ? 'Takeaway' : 'Delivery')
export const levelText = { NORMAL: '', WARN: ' · getting late', LATE: ' · late', DONE: '' } as const
/** Icon next to the minutes, so colour is never the only signal (plan 25.13). */
export const levelIcon = { NORMAL: '⏱', WARN: '⚠', LATE: '🔥', DONE: '✓' } as const
/** The next step for a line, and the quick path for a NEW line (plan 25.13: forward by one, NEW straight to READY, back by one). */
export const NEXT: Record<Status, { to: Status; label: string } | null> = { NEW: { to: 'PREPARING', label: 'Start' }, PREPARING: { to: 'READY', label: 'Ready' }, READY: { to: 'SERVED', label: 'Served' }, SERVED: null }
export const BACK: Record<Status, Status | null> = { NEW: null, PREPARING: 'NEW', READY: 'PREPARING', SERVED: 'READY' }
export const statusText: Record<Status, string> = { NEW: 'New', PREPARING: 'Preparing', READY: 'Ready', SERVED: 'Served' }

/** A ticket is complete when every line is ready or served: it drops below the tickets still being cooked. */
export const isDone = (c: Card) => c.items.length > 0 && c.items.every((i) => i.status === 'READY' || i.status === 'SERVED')
/** Still-cooking tickets first, oldest on top (the next one to make); finished tickets sink to the bottom, newest finished first. */
export const arrange = (cards: Card[]) => [...cards.filter((c) => !isDone(c)).sort((a, b) => b.ageMinutes - a.ageMinutes || a.kotNo - b.kotNo), ...cards.filter(isDone).sort((a, b) => b.kotNo - a.kotNo)]

/** The lines a ticket-level "Recall" moves back one step: the furthest-along ones (served first, then ready, then preparing). */
export function recallTargets(c: Card): Item[] {
  for (const s of ['SERVED', 'READY', 'PREPARING'] as Status[]) { const m = c.items.filter((i) => i.status === s); if (m.length) return m }
  return []
}
/** Total quantity still to make per dish across the given tickets ("all day" count). */
export function toMake(cards: Card[]): { name: string; qty: number }[] {
  const m = new Map<string, number>()
  for (const c of cards) for (const i of c.items) if (i.status === 'NEW' || i.status === 'PREPARING') m.set(i.name, (m.get(i.name) ?? 0) + (Number(i.quantity) || 0))
  return [...m].map(([name, qty]) => ({ name, qty })).sort((a, b) => b.qty - a.qty || a.name.localeCompare(b.name))
}
export type ExpoOrder = { key: string; orderNo: number; where: string; age: number; ready: boolean; served: boolean; tickets: { kotId: string; kotNo: number; station: string; items: Item[] }[] }
/** One entry per order with all its tickets from every station; unfinished orders first (oldest first), finished ones last. */
export function expoOrders(stations: Station[]): ExpoOrder[] {
  const m = new Map<string, ExpoOrder>()
  for (const s of stations) for (const c of s.cards) {
    const key = c.orderId ?? String(c.orderNo)
    const o = m.get(key) ?? { key, orderNo: c.orderNo, where: where(c), age: 0, ready: false, served: false, tickets: [] }
    o.age = Math.max(o.age, c.ageMinutes); o.tickets.push({ kotId: c.kotId, kotNo: c.kotNo, station: s.name, items: c.items }); m.set(key, o)
  }
  const all = [...m.values()]
  for (const o of all) { const it = o.tickets.flatMap((t) => t.items); o.ready = it.length > 0 && it.every((i) => i.status === 'READY' || i.status === 'SERVED') && it.some((i) => i.status === 'READY'); o.served = it.length > 0 && it.every((i) => i.status === 'SERVED') }
  const live = all.filter((o) => !o.ready && !o.served).sort((a, b) => b.age - a.age)
  return [...live, ...all.filter((o) => o.ready), ...all.filter((o) => o.served)]
}

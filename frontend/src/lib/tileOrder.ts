/** Pure helpers for a board of rearrangeable tiles. */

/** Saved order first (ignoring tiles that no longer exist), then any tile the saved order has not seen, in default order. */
export function applyOrder(present: string[], saved: string[] | null, defaults: string[]): string[] {
  const rank = (id: string) => { const i = defaults.indexOf(id); return i < 0 ? defaults.length : i }
  const base = [...present].sort((a, b) => rank(a) - rank(b))
  if (!saved) return base
  const known = saved.filter((id, i) => present.includes(id) && saved.indexOf(id) === i)
  return [...known, ...base.filter((id) => !known.includes(id))]
}

/** Moves one tile earlier (-1) or later (+1); stays put at the ends. */
export function moveBy(order: string[], id: string, delta: -1 | 1): string[] {
  const i = order.indexOf(id); const j = i + delta
  if (i < 0 || j < 0 || j >= order.length) return order
  const next = [...order]; next[i] = order[j]; next[j] = id
  return next
}

/** Puts `id` just before `target` (or just after when `after`). */
export function moveNear(order: string[], id: string, target: string, after: boolean): string[] {
  if (id === target || !order.includes(id) || !order.includes(target)) return order
  const rest = order.filter((x) => x !== id)
  const at = rest.indexOf(target) + (after ? 1 : 0)
  return [...rest.slice(0, at), id, ...rest.slice(at)]
}

export const sameOrder = (a: string[], b: string[]) => a.length === b.length && a.every((x, i) => x === b[i])

/** Whole-paise arithmetic for the payment screens, so splitting a bill never loses or invents a paisa. */
export const toPaise = (s: string): number => Math.round(Number(s) * 100)
export const fromPaise = (p: number): string => (p / 100).toFixed(2)
/** Equal split: everyone pays the same whole-paisa share and the last payer gets the remainder (plan 5.7). */
export function equalShares(total: string, people: number): string[] {
  const t = toPaise(total)
  if (!Number.isInteger(people) || people < 1 || t < 0) return []
  const base = Math.floor(t / people)
  const out = Array.from({ length: people }, () => base)
  out[people - 1] += t - base * people
  return out.map(fromPaise)
}

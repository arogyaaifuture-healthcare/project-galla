/** What GET /price-rules returns (the generated type marks every field optional, so the shape is spelled out here). */
export type Rule = {
  id: string; name: string; scopeType: string; menuItemId?: string | null; variantId?: string | null; categoryId?: string | null; targetName?: string | null
  weekdays: number[]; startTime: string; endTime: string; validFrom?: string | null; validTo?: string | null; orderTypes: string[]
  action: string; price?: string | null; percentOff?: string | null; percentMore?: string | null; tableIds?: string[]; areaIds?: string[]; priority: number; active: boolean; activeNow: boolean; overlaps?: Overlap[]
}

/** Another rule that can match the same order lines at the same time. winner: THIS (the rule it is listed on), OTHER, or LOWER_PRICE. */
export type Overlap = { name: string; scopeType: string; winner: 'THIS' | 'OTHER' | 'LOWER_PRICE' }

const KIND: Record<string, string> = { ITEM: 'an item rule', VARIANT: 'a size rule', CATEGORY: 'a category rule' }
/** One plain sentence for a clash, from the point of view of the rule it is listed on. */
export const overlapText = (o: Overlap) =>
  `Runs at the same time as “${o.name}” (${KIND[o.scopeType] ?? 'a rule'}). ` +
  (o.winner === 'THIS' ? 'This rule wins.' : o.winner === 'OTHER' ? `“${o.name}” wins.` : 'Both have the same priority and kind, so the lower price wins.')

/** The answer from GET /price-rules/check. */
export type Check = { itemName: string; listPrice: string; price: string; ruleId?: string | null; ruleName?: string | null }

export const DAYS = [{ n: 1, label: 'Mon' }, { n: 2, label: 'Tue' }, { n: 3, label: 'Wed' }, { n: 4, label: 'Thu' }, { n: 5, label: 'Fri' }, { n: 6, label: 'Sat' }, { n: 7, label: 'Sun' }] as const
export const ORDER_TYPES = [{ code: 'DINE_IN', label: 'Dine-in' }, { code: 'TAKEAWAY', label: 'Takeaway' }, { code: 'DELIVERY', label: 'Delivery' }] as const

/** What the rule does, in words an owner would say: "₹80", "10% off" or "10% extra". */
export const effect = (r: Pick<Rule, 'action' | 'price' | 'percentOff' | 'percentMore'>) =>
  r.action === 'PRICE_OVERRIDE' ? `₹${r.price}` : r.action === 'PERCENT_MORE' ? `${Number(r.percentMore)}% extra` : `${Number(r.percentOff)}% off`

export const orderTypeLabel = (c: string) => ORDER_TYPES.find((o) => o.code === c)?.label ?? c

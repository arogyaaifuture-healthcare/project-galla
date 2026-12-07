/** What GET /price-rules returns (the generated type marks every field optional, so the shape is spelled out here). */
export type Rule = {
  id: string; name: string; scopeType: string; menuItemId?: string | null; variantId?: string | null; categoryId?: string | null; targetName?: string | null
  weekdays: number[]; startTime: string; endTime: string; validFrom?: string | null; validTo?: string | null; orderTypes: string[]
  action: string; price?: string | null; percentOff?: string | null; priority: number; active: boolean; activeNow: boolean; overlaps?: string[]
}

/** The answer from GET /price-rules/check. */
export type Check = { itemName: string; listPrice: string; price: string; ruleId?: string | null; ruleName?: string | null }

export const DAYS = [{ n: 1, label: 'Mon' }, { n: 2, label: 'Tue' }, { n: 3, label: 'Wed' }, { n: 4, label: 'Thu' }, { n: 5, label: 'Fri' }, { n: 6, label: 'Sat' }, { n: 7, label: 'Sun' }] as const
export const ORDER_TYPES = [{ code: 'DINE_IN', label: 'Dine-in' }, { code: 'TAKEAWAY', label: 'Takeaway' }, { code: 'DELIVERY', label: 'Delivery' }] as const

/** What the rule does, in words an owner would say: "₹80" or "10% off". */
export const effect = (r: Pick<Rule, 'action' | 'price' | 'percentOff'>) => (r.action === 'PRICE_OVERRIDE' ? `₹${r.price}` : `${Number(r.percentOff)}% off`)

export const orderTypeLabel = (c: string) => ORDER_TYPES.find((o) => o.code === c)?.label ?? c

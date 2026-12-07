import type { PosItem, PosPriceRule } from './types'

/**
 * The rule that is running now and would cover this item for this kind of order, for the small tag on the menu card.
 * It is only a hint: the server decides the real price when the item is added.
 */
export function runningRuleFor(item: PosItem, rules: PosPriceRule[] | undefined, orderType: string): PosPriceRule | undefined {
  return (rules ?? []).find((r) => r.activeNow && r.orderTypes.includes(orderType) && (
    (r.scopeType === 'ITEM' && r.menuItemId === item.id) ||
    (r.scopeType === 'VARIANT' && item.variants.some((v) => v.id === r.variantId)) ||
    (r.scopeType === 'CATEGORY' && r.categoryId === item.categoryId)))
}

import type { PosItem, PosPriceRule } from './types'

/**
 * The rule that is running now and would cover this item for this kind of order (and table), for the small tag on the menu card.
 * It is only a hint: the server decides the real price when the item is added.
 */
export function runningRuleFor(item: PosItem, rules: PosPriceRule[] | undefined, orderType: string, tableId?: string | null, areaId?: string | null): PosPriceRule | undefined {
  return (rules ?? []).find((r) => r.activeNow && r.orderTypes.includes(orderType) && coversTable(r, tableId, areaId) && (
    (r.scopeType === 'ITEM' && r.menuItemId === item.id) ||
    (r.scopeType === 'VARIANT' && item.variants.some((v) => v.id === r.variantId)) ||
    (r.scopeType === 'CATEGORY' && r.categoryId === item.categoryId)))
}

/** A rule with no tables or areas covers every order; one with some covers only dine-in orders at those tables or in those areas. */
function coversTable(r: PosPriceRule, tableId?: string | null, areaId?: string | null) {
  const tables = r.tableIds ?? []; const areas = r.areaIds ?? []
  if (tables.length === 0 && areas.length === 0) return true
  return !!tableId && (tables.includes(tableId) || (!!areaId && areas.includes(areaId)))
}

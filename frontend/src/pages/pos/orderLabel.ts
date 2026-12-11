/**
 * How an order number is shown. An order made on a counter without internet has the counter's own number (C-12) until Galla gives it its own (#45);
 * after that both are shown, so the slip in the guest's hand and the screen can always be matched.
 */
export function orderLabel(o: { orderNo?: number | null; deviceOrderNo?: string | null }): string {
  const server = o.orderNo && o.orderNo > 0 ? `#${o.orderNo}` : null
  return server && o.deviceOrderNo ? `${server} · ${o.deviceOrderNo}` : server ?? o.deviceOrderNo ?? '#—'
}

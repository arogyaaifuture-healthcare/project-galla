// The bill arithmetic (plan section 5.3), in TypeScript, so the till can show an exact preview and keep billing offline.
// It must give the same numbers as the server's BillCalculator.java and tools/reference/billCalculator.mjs: both are checked against
// tools/reference/golden_bill_vectors.json. Money is never a JavaScript number here: everything goes through decimal.js.
import DecimalLib from 'decimal.js'

const Decimal = DecimalLib.clone({ precision: 28, rounding: DecimalLib.ROUND_HALF_EVEN })
type Dec = InstanceType<typeof Decimal>
const HALF_UP = Decimal.ROUND_HALF_UP
const D = (x: Dec | string | number) => new Decimal(x)
const ZERO = D('0.00')
const r2 = (x: Dec) => x.toDecimalPlaces(2, HALF_UP)
const toCents = (x: Dec) => x.times(100).toDecimalPlaces(0, Decimal.ROUND_HALF_EVEN).toNumber()
const fromCents = (c: number) => D(c).dividedBy(100).toDecimalPlaces(2, HALF_UP)

export type TaxComp = [name: string, rate: string | Dec]
export type CalcLine = { id: string; name: string; qty: string; unitPrice: string; comps?: TaxComp[] }
export type Extra = { type: string; name: string; amount: string; comps?: TaxComp[] }
export type CalcOptions = {
  pricesIncludeTax: boolean; roundOffMode?: 'NONE' | 'NEAREST_1'; discount?: ['PERCENT' | 'AMOUNT', string] | null
  serviceChargePercent?: string; serviceChargeComps?: TaxComp[]; deliveryCharge?: string; deliveryComps?: TaxComp[]; extraCharges?: Extra[]
}
export type OutLine = { type: string; name: string; gross: Dec; discount: Dec; taxable: Dec; tax: Dec; total: Dec; comps: [string, Dec, Dec][] }
export type CalcResult = { subtotal: Dec; discountTotal: Dec; taxTotal: Dec; totalBeforeRoundOff: Dec; roundOff: Dec; grandTotal: Dec; lines: OutLine[] }

/** Thrown with the same machine codes as the server: VALIDATION_ERROR, DISCOUNT_EXCEEDS_SUBTOTAL. */
export class BillError extends Error { code: string; constructor(code: string) { super(code); this.code = code } }

/** Splits totalCents across weights by largest remainder; ties go to the lower position. The parts always add up to the total. */
export function allocate(totalCents: number, weights: number[]): number[] {
  const wsum = weights.reduce((a, b) => a + b, 0)
  if (wsum === 0 || totalCents === 0) return weights.map(() => 0)
  const exact = weights.map((w) => D(totalCents).times(D(w)).dividedBy(D(wsum)))
  const floors = exact.map((e) => e.floor().toNumber())
  const rest = totalCents - floors.reduce((a, b) => a + b, 0)
  const order = [...weights.keys()].sort((i, j) => { const c = exact[j].minus(floors[j]).comparedTo(exact[i].minus(floors[i])); return c !== 0 ? c : i - j })
  for (const i of order.slice(0, rest)) floors[i] += 1
  return floors
}

function splitTaxByRate(taxCents: number, rates: Dec[]): number[] {
  if (rates.reduce((a, r) => a.plus(r), D(0)).isZero()) return rates.map(() => 0)
  return allocate(taxCents, rates.map((r) => toCents(r)))
}

type Comp = [string, Dec]
const asComps = (c?: TaxComp[]): Comp[] => (c ?? []).map(([n, r]) => [n, D(r)])
type Taxed = { taxable: Dec; tax: Dec; total: Dec; comps: [string, Dec, Dec][] }

function taxLine(net: Dec, comps: Comp[], inclusive: boolean): Taxed {
  if (!comps.length) return { taxable: net, tax: ZERO, comps: [], total: net }
  const totalRate = comps.reduce((a, [, r]) => a.plus(r), D(0))
  if (!inclusive) {
    const taxes = comps.map(([, r]) => r2(net.times(r).dividedBy(100)))
    const t = taxes.reduce((a, b) => a.plus(b), ZERO)
    return { taxable: net, tax: t, comps: comps.map(([n, r], i) => [n, r, taxes[i]] as [string, Dec, Dec]), total: net.plus(t) }
  }
  if (totalRate.isZero()) return { taxable: net, tax: ZERO, comps: comps.map(([n, r]) => [n, r, ZERO] as [string, Dec, Dec]), total: net }
  const taxable = r2(net.times(100).dividedBy(D(100).plus(totalRate)))
  const tax = net.minus(taxable)
  const parts = splitTaxByRate(toCents(tax), comps.map(([, r]) => r))
  return { taxable, tax, comps: comps.map(([n, r], i) => [n, r, fromCents(parts[i])] as [string, Dec, Dec]), total: net }
}

const cmp = (a: string, b: string) => (a < b ? -1 : a > b ? 1 : 0)

export function calculate(rawLines: CalcLine[], opts: CalcOptions): CalcResult {
  const inclusive = !!opts.pricesIncludeTax, roundOffMode = opts.roundOffMode ?? 'NEAREST_1'
  const scp = D(opts.serviceChargePercent ?? 0), dc = D(opts.deliveryCharge ?? 0)
  const lines = [...rawLines].sort((a, b) => cmp(String(a.id), String(b.id)))      // canonical order: the result never depends on input order
  const gross = lines.map((l) => r2(D(l.qty).times(D(l.unitPrice))))
  const subtotal = gross.reduce((a, b) => a.plus(b), ZERO)
  let discTotal = ZERO
  if (opts.discount) {
    const [kind, v] = opts.discount, val = D(v)
    if (kind === 'PERCENT') {
      if (!(val.gt(0) && val.lte(100))) throw new BillError('VALIDATION_ERROR')
      discTotal = r2(subtotal.times(val).dividedBy(100))
    } else {
      if (val.lte(0)) throw new BillError('VALIDATION_ERROR')
      if (val.gt(subtotal)) throw new BillError('DISCOUNT_EXCEEDS_SUBTOTAL')
      discTotal = r2(val)
    }
  }
  const alloc = allocate(toCents(discTotal), gross.map(toCents))
  const out: OutLine[] = lines.map((l, i) => {
    const d = fromCents(alloc[i]), net = gross[i].minus(d)
    return { type: 'ITEM', name: l.name, gross: gross[i], discount: d, ...taxLine(net, asComps(l.comps), inclusive) }
  })
  const pushCharge = (type: string, name: string, amount: Dec, comps: Comp[]) => out.push({ type, name, gross: amount, discount: ZERO, ...taxLine(amount, comps, inclusive) })
  if (scp.gt(0)) { const sc = r2(subtotal.minus(discTotal).times(scp).dividedBy(100)); if (sc.gt(0)) pushCharge('SERVICE_CHARGE', 'Service charge', sc, asComps(opts.serviceChargeComps)) }
  if (dc.gt(0)) pushCharge('DELIVERY_CHARGE', 'Delivery charge', r2(dc), asComps(opts.deliveryComps))
  for (const e of [...(opts.extraCharges ?? [])].sort((a, b) => cmp(a.type, b.type) || cmp(a.name, b.name))) { const amt = D(e.amount); if (amt.gt(0)) pushCharge(e.type, e.name, r2(amt), asComps(e.comps)) }
  const taxTotal = out.reduce((a, l) => a.plus(l.tax), ZERO)
  const before = out.reduce((a, l) => a.plus(l.total), ZERO)
  const grand = roundOffMode === 'NONE' ? before : before.toDecimalPlaces(0, HALF_UP).toDecimalPlaces(2, HALF_UP)
  return { subtotal, discountTotal: discTotal, taxTotal, totalBeforeRoundOff: before, roundOff: grand.minus(before), grandTotal: grand, lines: out }
}

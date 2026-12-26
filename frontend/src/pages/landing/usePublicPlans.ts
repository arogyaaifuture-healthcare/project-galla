import { useEffect, useState } from 'react'
import { api } from '../../lib/api'

export type PublicPlan = { name: string; priceMonthly: string; priceQuarterly: string; priceYearly: string; trialDays: number; maxUsers: number; maxOutlets: number }

/** The plans the Galla team has priced (Platform → Plans). Empty until they load, or when none is priced: the pop-up then asks visitors to call. */
export function usePublicPlans(): PublicPlan[] {
  const [plans, setPlans] = useState<PublicPlan[]>([])
  useEffect(() => {
    let live = true
    api<PublicPlan[]>('/public/plans').then((l) => { if (live && Array.isArray(l)) setPlans(l.filter((p) => p && p.name)) }).catch(() => undefined)
    return () => { live = false }
  }, [])
  return plans
}

export type Cycle = { id: 'monthly' | 'quarterly' | 'yearly'; label: string; per: string; price: number; perMonth: number; save: number; savePct: number; best: boolean }

/** The price cards of one plan: only the periods that have a price, with the monthly equivalent and what the visitor saves against paying month by month. */
export function cycleCards(p: PublicPlan): Cycle[] {
  const m = Number(p.priceMonthly), q = Number(p.priceQuarterly), y = Number(p.priceYearly)
  const mk = (id: Cycle['id'], label: string, per: string, price: number, months: number): Cycle | null => {
    if (!(price > 0)) return null
    const save = m > 0 && months > 1 ? Math.max(0, Math.round(m * months - price)) : 0
    return { id, label, per, price, perMonth: Math.round(price / months), save, savePct: save > 0 ? Math.round((save / (m * months)) * 100) : 0, best: false }
  }
  const list = [mk('monthly', 'Monthly', 'month', m, 1), mk('quarterly', '3 months', '3 months', q, 3), mk('yearly', 'Yearly', 'year', y, 12)].filter((c): c is Cycle => !!c)
  const top = list.reduce<Cycle | null>((a, c) => (c.save > (a?.save ?? 0) ? c : a), null)
  if (top) top.best = true
  return list
}

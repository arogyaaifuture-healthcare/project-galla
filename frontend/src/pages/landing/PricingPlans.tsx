import Ico from './Ico'
import { inrGroup } from '../../lib/format'
import { cycleCards, type PublicPlan } from './usePublicPlans'

const inr = (n: number) => '₹' + inrGroup(n)

/** One plan: a card for each way to pay, with the monthly cost worked out and what is saved by paying for longer. */
export default function PricingPlans({ plans }: { plans: PublicPlan[] }) {
  return (
    <div className="plans-wrap">
      {plans.map((p) => (
        <section key={p.name} className="plan-set" aria-label={`${p.name} plan`}>
          <header><h4>{p.name}</h4><span>{p.maxOutlets} {p.maxOutlets === 1 ? 'outlet' : 'outlets'} · up to {p.maxUsers} team members</span></header>
          <div className="cycle-grid">
            {cycleCards(p).map((c) => (
              <article key={c.id} className={`cycle${c.best ? ' best' : ''}`}>
                {c.best && <span className="ribbon">Best value</span>}
                <h5>{c.label}</h5>
                <p className="cycle-price">{inr(c.price)}<small> / {c.per}</small></p>
                {c.id !== 'monthly' && <p className="cycle-per">Just {inr(c.perMonth)} a month</p>}
                {c.save > 0 && <p className="cycle-save"><Ico name="check" size={14} />You save {inr(c.save)} ({c.savePct}%)</p>}
              </article>))}
          </div>
        </section>))}
    </div>)
}

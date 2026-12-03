import { useEffect, useRef, useState, type PointerEvent, type ReactNode } from 'react'
import { api } from '../../lib/api'
import Logo from '../../components/brand/Logo'
import Scene from './Scene'
import './landing.css'

const STEPS = [
  { icon: '🍳', title: 'Order fires to the kitchen', text: 'Each KOT lands on the right station the moment the captain sends it.' },
  { icon: '🧾', title: 'Bill in a few taps', text: 'GST, discounts and split bills worked out for you, never by hand.' },
  { icon: '📲', title: 'Guest pays by UPI', text: 'A QR on the bill. Money straight into your account.' },
  { icon: '😊', title: 'Table turns, guest smiles', text: 'Faster tables, fewer mistakes, happier guests.' },
]
// [icon, title, text, status]. "Soon" marks what is on the roadmap but not in the product yet, so the page never promises more than the app does.
const FEATURES = [
  ['⚡', 'Fast billing', 'Dine-in, takeaway and delivery on one screen, built for a busy counter.', 'live'],
  ['🍽️', 'Tables & KOT', 'Live floor view, kitchen tickets, transfer and merge tables.', 'live'],
  ['🇮🇳', 'GST done right', 'Tax profiles, CGST/SGST, invoice numbering and registers.', 'live'],
  ['📲', 'UPI QR payments', 'Show a QR, get paid, reconcile without the guesswork.', 'live'],
  ['📶', 'Works offline', 'Keep billing when the internet drops. Syncs when it returns.', 'soon'],
  ['💬', 'WhatsApp bills', 'Send the bill to the guest’s phone instead of printing.', 'soon'],
  ['📦', 'Inventory', 'Know what is running low before the rush finds out.', 'soon'],
  ['📊', 'Reports', 'Sales, taxes and staff activity, clear every morning.', 'soon'],
] as const

/** A feature card: a soft spotlight follows the pointer and the card leans toward it. Pure decoration; touch and reduced-motion users just see the card. */
function FeatureCard({ icon, title, text, status, i }: { icon: string; title: string; text: string; status: 'live' | 'soon'; i: number }) {
  const ref = useRef<HTMLElement>(null)
  const move = (e: PointerEvent<HTMLElement>) => {
    const el = ref.current; if (!el || e.pointerType === 'touch') return
    const r = el.getBoundingClientRect(); const x = (e.clientX - r.left) / r.width; const y = (e.clientY - r.top) / r.height
    el.style.setProperty('--mx', `${x * 100}%`); el.style.setProperty('--my', `${y * 100}%`)
    el.style.setProperty('--rx', `${(0.5 - y) * 8}deg`); el.style.setProperty('--ry', `${(x - 0.5) * 8}deg`)
  }
  const leave = () => { const el = ref.current; if (!el) return; ['--mx', '--my', '--rx', '--ry'].forEach((k) => el.style.removeProperty(k)) }
  return (
    <article ref={ref} className="feat" data-status={status} style={{ ['--i' as string]: i }} onPointerMove={move} onPointerLeave={leave}>
      <span className="feat-icon" aria-hidden="true">{icon}</span>
      {status === 'soon' && <span className="feat-soon">Soon</span>}
      <h3>{title}</h3><p>{text}</p>
    </article>)
}

/** Public landing page: story + sign-in. The form is passed in so the page does not care whether it is the restaurant or platform sign-in. */
export default function Landing({ children }: { children: ReactNode }) {
  const [env, setEnv] = useState<string | null>(null)
  useEffect(() => { api<{ env: string }>('/public/config').then((c) => setEnv(c?.env ?? null)).catch(() => undefined) }, [])
  return (
    <main className="stage landing">
      <div className="aurora" aria-hidden="true"><i /><i /><i /></div>
      <header className="land-top"><Logo size={40} />{env && env !== 'prod' && <span className="env-badge" role="note">{env.toUpperCase()} environment</span>}</header>
      <section className="land-hero">
        <div className="land-copy">
          <p className="eyebrow">Restaurant billing, made for India</p>
          <h2 className="land-title">From the first order to the <span className="grad">last smile</span>.</h2>
          <p className="land-sub">Galla turns a busy counter into a calm one: orders reach the kitchen, bills are right the first time, and guests pay in seconds.</p>
          <ul className="chips" aria-label="Highlights"><li>30-day free trial</li><li>No card needed</li><li>UPI ready</li></ul>
        </div>
        <div className="land-art"><Scene /></div>
        <div className="land-form">{children}</div>
      </section>
      <section className="land-steps" aria-label="How a table goes with Galla">
        {STEPS.map((s, i) => (
          <article key={s.title} className="step" style={{ ['--i' as string]: i }}>
            <span className="step-n" aria-hidden="true">{i + 1}</span><span className="step-icon" aria-hidden="true">{s.icon}</span>
            <h3>{s.title}</h3><p>{s.text}</p>
          </article>))}
      </section>
      <section className="land-features" aria-label="What you get">
        <h2>Everything a restaurant counter needs</h2>
        <div className="feat-grid">
          {FEATURES.map(([icon, title, text, status], i) => <FeatureCard key={title} icon={icon} title={title} text={text} status={status} i={i} />)}
        </div>
      </section>
      <footer className="land-foot"><Logo size={26} /> <span className="muted">© Galla · Billing for restaurants</span></footer>
    </main>)
}

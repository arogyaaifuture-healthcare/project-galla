import { useEffect, useState, type ReactNode } from 'react'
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
const FEATURES = [
  ['⚡', 'Fast billing', 'Dine-in, takeaway and delivery on one screen, built for a busy counter.'],
  ['🍽️', 'Tables & KOT', 'Live floor view, kitchen tickets, transfer and merge tables.'],
  ['🇮🇳', 'GST done right', 'Tax profiles, CGST/SGST, invoice numbering and registers.'],
  ['📲', 'UPI QR payments', 'Show a QR, get paid, reconcile without the guesswork.'],
  ['📶', 'Works offline', 'Keep billing when the internet drops. Syncs when it returns.'],
  ['💬', 'WhatsApp bills', 'Send the bill to the guest’s phone instead of printing.'],
  ['📦', 'Inventory', 'Know what is running low before the rush finds out.'],
  ['📊', 'Reports', 'Sales, taxes and staff activity, clear every morning.'],
] as const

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
          {FEATURES.map(([icon, title, text], i) => (
            <article key={title} className="feat" style={{ ['--i' as string]: i }}><span className="feat-icon" aria-hidden="true">{icon}</span><h3>{title}</h3><p>{text}</p></article>))}
        </div>
      </section>
      <footer className="land-foot"><Logo size={26} /> <span className="muted">© Galla · Billing for restaurants</span></footer>
    </main>)
}

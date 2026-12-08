import { useEffect, useRef, useState, type PointerEvent, type ReactNode } from 'react'
import { api } from '../../lib/api'
import Logo from '../../components/brand/Logo'
import Scene from './Scene'
import { CONTACT } from '../../lib/contact'
import './landing.css'

// What really happens when a new restaurant signs up: registration is approved by the Galla team, who then email the owner.
const START = [
  { icon: '📝', title: 'Create your account', text: 'Tell us the restaurant name and your email. It takes a minute.' },
  { icon: '✅', title: 'We approve it', text: 'We look at every new restaurant personally and email you as soon as it is ready.' },
  { icon: '🚀', title: 'Start billing', text: 'Add your menu and tables, then take your first order. The first 30 days are free.' },
] as const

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
  ['👨‍🍳', 'Kitchen board', 'Tickets by station with item status: preparing, ready, served.', 'live'],
  ['🇮🇳', 'GST done right', 'Tax profiles, CGST/SGST and invoice numbering.', 'live'],
  ['📲', 'UPI QR payments', 'Show a QR, get paid, reconcile without the guesswork.', 'live'],
  ['🖨️', 'Bills & KOT printing', 'Print bills and kitchen tickets, with an optional print agent for thermal printers.', 'live'],
  ['🏷️', 'Price rules', 'Happy hour, lunch prices and table-wise prices that switch on by themselves.', 'live'],
  ['🕒', 'Breakfast, lunch & dinner menus', 'Serve parts of your menu only at the hours you choose.', 'live'],
  ['📊', 'Reports & day close', 'Daily sales, payments, items and cashier collections, then close the day.', 'live'],
  ['👥', 'Staff roles & activity log', 'Owner, manager, cashier, captain and more, with a record of who did what.', 'live'],
  ['🛵', 'Online orders', 'One inbox for delivery orders. A direct Zomato and Swiggy connection is on the way.', 'soon'],
  ['📶', 'Works offline', 'Keep billing when the internet drops. Syncs when it returns.', 'soon'],
  ['💬', 'WhatsApp bills & ordering', 'Send the bill to the guest’s phone, and take orders on WhatsApp.', 'soon'],
  ['📦', 'Inventory', 'Know what is running low before the rush finds out.', 'soon'],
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
      <header className="land-top">
        <Logo size={40} />{env && env !== 'prod' && <span className="env-badge" role="note">{env.toUpperCase()} environment</span>}
        <nav className="land-nav" aria-label="Page sections">
          <a href="#features">Features</a><a href="#start">How to start</a><a href="#contact">Contact us</a>
          <a className="land-call" href={CONTACT.phoneHref} aria-label={`Call us on ${CONTACT.phoneDisplay}`}>📞 <span>{CONTACT.phoneDisplay}</span></a>
        </nav>
      </header>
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
      <section className="land-features" id="features" aria-label="What you get">
        <h2>Everything a restaurant counter needs</h2>
        <div className="feat-grid">
          {FEATURES.map(([icon, title, text, status], i) => <FeatureCard key={title} icon={icon} title={title} text={text} status={status} i={i} />)}
        </div>
      </section>
      <section className="land-start" id="start" aria-label="How to get started">
        <h2>Up and running in three steps</h2>
        <ol className="start-grid">
          {START.map((s, i) => (
            <li key={s.title} className="step" style={{ ['--i' as string]: i }}>
              <span className="step-n" aria-hidden="true">{i + 1}</span><span className="step-icon" aria-hidden="true">{s.icon}</span>
              <h3>{s.title}</h3><p>{s.text}</p>
            </li>))}
        </ol>
      </section>
      <section className="land-contact" id="contact" aria-label="Contact us">
        <h2>Talk to us</h2>
        <p className="land-sub">Want to use Galla in your restaurant, or have a question first? Call, message us on WhatsApp or write to us. We are happy to help.</p>
        <div className="contact-grid">
          <article className="contact-card">
            <span className="feat-icon" aria-hidden="true">📞</span><h3>Call us</h3><p className="contact-value">{CONTACT.phoneDisplay}</p>
            <a className="btn primary" href={CONTACT.phoneHref}>Call now</a>
          </article>
          <article className="contact-card">
            <span className="feat-icon" aria-hidden="true">💬</span><h3>WhatsApp</h3><p className="contact-value">{CONTACT.phoneDisplay}</p>
            <a className="btn wa" href={CONTACT.whatsappHref} target="_blank" rel="noopener noreferrer">Chat on WhatsApp<span className="sr-only"> (opens in a new tab)</span></a>
          </article>
          <article className="contact-card">
            <span className="feat-icon" aria-hidden="true">✉️</span><h3>Email</h3><p className="contact-value">{CONTACT.email}</p>
            <a className="btn" href={CONTACT.emailHref}>Write to us</a>
          </article>
        </div>
      </section>
      <footer className="land-foot">
        <Logo size={26} /> <span className="muted">© Galla · Billing for restaurants</span>
        <span className="foot-links"><a href={CONTACT.phoneHref}>{CONTACT.phoneDisplay}</a><a href={CONTACT.emailHref}>{CONTACT.email}</a></span>
      </footer>
    </main>)
}

import { useEffect, useRef, useState, type PointerEvent, type ReactNode } from 'react'
import { api } from '../../lib/api'
import Logo from '../../components/brand/Logo'
import { Modal } from '../../components/ui/Modal'
import { CONTACT } from '../../lib/contact'
import './landing.css'

// What really happens when a new restaurant signs up: registration is approved by the Galla team, who then email the owner.
const START = [
  { icon: '📝', title: 'Create your account', text: 'Tell us the restaurant name and your email. It takes a minute.' },
  { icon: '✅', title: 'We approve it', text: 'We look at every new restaurant personally and email you as soon as it is ready.' },
  { icon: '🚀', title: 'Start billing', text: 'Add your menu and tables, then take your first order. The first 30 days are free.' },
] as const

const STEPS = [
  { image: '/landing-step-order.jpg', title: 'Take Order', text: 'Dine-in, takeaway and delivery in one place.' },
  { image: '/landing-step-kitchen.jpg', title: 'Kitchen Sync', text: 'Send kitchen tickets to the right station.' },
  { image: '/landing-step-bill.jpg', title: 'Billing', text: 'Prepare bills with taxes and discounts.' },
  { image: '/landing-step-payment.jpg', title: 'Payments', text: 'Accept payments, including UPI QR.' },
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
export default function Landing({ children, onAccountClose }: { children: (mode: 'login' | 'register') => ReactNode; onAccountClose?: () => void }) {
  const [env, setEnv] = useState<string | null>(null)
  const [account, setAccount] = useState<'login' | 'register' | null>(null)
  const closeAccount = () => { setAccount(null); onAccountClose?.() }
  useEffect(() => { api<{ env: string }>('/public/config').then((c) => setEnv(c?.env ?? null)).catch(() => undefined) }, [])
  return (
    <main className="stage landing" id="home">
      <header className="land-top">
        <a className="land-brand" href="#home" aria-label="Galla home"><Logo size={44} /><small>Restaurant POS</small></a>{env && env !== 'prod' && <span className="env-badge" role="note">{env.toUpperCase()} environment</span>}
        <nav className="land-nav" aria-label="Page sections">
          <a href="#home">⌂ Home</a><a href="#features">★ Features</a><a href="#journey">▶ How it works</a><a href="#pricing">◆ Pricing</a><a href="#testimonials">♟ Testimonials</a><a href="#contact">✉ Contact us</a>
        </nav>
        <div className="land-top-actions"><a className="land-call" href={CONTACT.phoneHref} aria-label={`Call us on ${CONTACT.phoneDisplay}`}>☎ {CONTACT.phoneDisplay}</a><button type="button" className="land-button" onClick={() => setAccount('login')}>Sign in →</button></div>
      </header>
      <section className="land-hero">
        <div className="land-copy">
          <p className="eyebrow">Restaurant billing, made for India 🇮🇳</p>
          <h2 className="land-title">From the first order to the <span className="grad">last smile</span>.</h2>
          <p className="land-sub">Galla turns a busy counter into a calm one: orders reach the kitchen, bills are right the first time, and guests pay in seconds.</p>
          <ul className="chips" aria-label="Highlights"><li>⚡ 30-day free trial</li><li>🛡️ No card needed</li><li>🚀 UPI ready</li></ul>
          <div className="land-hero-actions"><button type="button" className="land-button" onClick={() => setAccount('register')}>Get started free →</button><a className="land-secondary" href="#journey">▶ How it works</a></div>
        </div>
        <div className="land-art" aria-hidden="true">
          <div className="land-chef"><img src="/landing-chef.jpg" alt="" /></div>
          <div className="land-pos"><img src="/landing-pos.jpg" alt="" /></div>
          <div className="land-offline">📶 Offline billing<br /><small>Coming soon</small></div>
        </div>
      </section>
      <section className="land-journey" id="journey" aria-label="How a table goes with Galla">
        <h2><span>✦</span> From Order to All Done <span>✦</span></h2>
        <div className="land-steps">{STEPS.map((s, i) => (
          <article key={s.title} className="step" style={{ ['--i' as string]: i }}>
            <span className="step-n" aria-hidden="true">{i + 1}</span><span className="step-icon step-picture" aria-hidden="true"><img src={s.image} alt="" /></span>
            <h3>{s.title}</h3><p>{s.text}</p>
          </article>))}</div>
      </section>
      <section className="land-overview">
        <div><h2>Everything a restaurant counter <span>needs</span></h2><p>A complete restaurant management system for your busy counter.</p><a className="land-button" href="#features">Explore all features →</a></div>
        <div className="overview-grid" aria-label="Galla highlights">
          {['🍽️|Menu management', '🪑|Tables & KOT', '👥|Staff roles', '📊|Reports', '🛵|Online orders (soon)', '🖨️|Printing', '🏷️|Price rules', '✨|And much more'].map((item) => { const [icon, text] = item.split('|'); return <a key={text} href="#features"><span aria-hidden="true">{icon}</span>{text}</a> })}
        </div>
        <div className="overview-note" id="testimonials"><span aria-hidden="true">❝</span><h3>Made for busy restaurants.</h3><p>From the first order to the last bill, Galla helps your team keep service moving.</p><a href="#contact">Share your experience →</a></div>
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
        <p className="land-pricing" id="pricing">Looking for pricing? Contact us for current plans and details.</p>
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
        <div><Logo size={40} /><p>Smart. Simple. Powerful.</p></div>
        <div><strong>Quick links</strong><a href="#home">Home</a><a href="#features">Features</a><a href="#start">How to start</a><a href="#pricing">Pricing</a><a href="#contact">Contact us</a></div>
        <div><strong>Get in touch</strong><a href={CONTACT.phoneHref}>{CONTACT.phoneDisplay}</a><a href={CONTACT.emailHref}>{CONTACT.email}</a><a href={CONTACT.whatsappHref} target="_blank" rel="noopener noreferrer">WhatsApp<span className="sr-only"> (opens in a new tab)</span></a></div>
        <div><strong>Restaurant billing</strong><p>Made for restaurants in India.</p><button type="button" className="land-foot-signin" onClick={() => setAccount('login')}>Sign in →</button></div>
        <p className="land-copyright">© Galla · Billing for restaurants <span>Made with ♥ in India 🇮🇳</span></p>
      </footer>
      {account && <Modal title="Your Galla account" size="md" onClose={closeAccount}>
        <button type="button" className="land-modal-close" aria-label="Close account dialog" onClick={closeAccount}>×</button>
        <p className="land-modal-intro">Restaurant billing, made simple.</p>
        <div className="land-form">{children(account)}</div>
      </Modal>}
    </main>)
}

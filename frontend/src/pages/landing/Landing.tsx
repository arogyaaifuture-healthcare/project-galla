import { useEffect, useState, type ReactNode } from 'react'
import { api } from '../../lib/api'
import { Modal } from '../../components/ui/Modal'
import { CONTACT } from '../../lib/contact'
import Ico from './Ico'
import InfoDialog, { type Open, type Tab } from './InfoDialog'
import ReviewCarousel from './ReviewCarousel'
import { OVERVIEW, REVIEWS, STEPS } from './landingContent'
import './landing.css'

const NAV: [string, string, Tab | 'home'][] = [['Home', 'home', 'home'], ['Features', 'star', 'features'], ['How it Works', 'play', 'how'], ['Pricing', 'tag', 'pricing'], ['Testimonials', 'users', 'reviews'], ['Contact Us', 'mail', 'contact']]

/** Public landing page. Features, how it works, pricing, reviews and contact open in a 3D pop-up instead of a long scroll. The account form is passed in so the page does not care whether it is the restaurant or platform sign-in. */
export default function Landing({ children, onAccountClose }: { children: (mode: 'login' | 'register') => ReactNode; onAccountClose?: () => void }) {
  const [env, setEnv] = useState<string | null>(null)
  const [account, setAccount] = useState<'login' | 'register' | null>(null)
  const [info, setInfo] = useState<Open | null>(null)
  const closeAccount = () => { setAccount(null); onAccountClose?.() }
  const show = (tab: Tab, feature?: string) => setInfo({ tab, feature })
  const toAccount = (m: 'login' | 'register') => { setInfo(null); setAccount(m) }
  useEffect(() => { api<{ env: string }>('/public/config').then((c) => setEnv(c?.env ?? null)).catch(() => undefined) }, [])
  return (
    <main className="stage landing" id="home">
      <div className="land-scene">
        <div className="land-scene-in">
          <div className="land-art" aria-hidden="true">
            <img src="/landing/hero.jpg" alt="" width="900" height="378" />
            <div className="land-badge"><Ico name="wifi" size={34} /><span>Works<br />Offline Too!</span></div>
          </div>
          <header className="land-top">
            <a className="land-brand" href="#home" aria-label="Galla home"><img src="/landing/logo-chef.jpg" alt="Galla" width="70" height="72" /><span><b>Galla</b><small>Restaurant POS</small></span></a>
            {env && env !== 'prod' && <span className="env-badge" role="note">{env.toUpperCase()} environment</span>}
            <nav className="land-nav" aria-label="Page sections">
              {NAV.map(([label, ico, target]) => (
                <button key={label} type="button" className={target === 'home' ? 'on' : ''} aria-haspopup={target === 'home' ? undefined : 'dialog'} onClick={() => (target === 'home' ? window.scrollTo({ top: 0, behavior: 'smooth' }) : show(target))}><Ico name={ico} size={17} />{label}</button>))}
            </nav>
            <div className="land-top-actions">
              <a className="land-call" href={CONTACT.phoneHref} aria-label={`Call us on ${CONTACT.phoneDisplay}`}><Ico name="phone" size={17} />{CONTACT.phoneDisplay}</a>
              <button type="button" className="land-button" onClick={() => setAccount('login')}><Ico name="user" size={17} />Sign in →</button>
            </div>
          </header>
          <section className="land-hero" aria-label="Galla restaurant billing">
            <div className="land-copy">
              <p className="eyebrow">Restaurant Billing, Made for India 🇮🇳</p>
              <h1 className="land-title">From the first order to the <span className="grad">last smile.</span></h1>
              <p className="land-sub">Galla turns a busy counter into a calm one: orders reach the kitchen, bills are right the first time, and guests pay in seconds.</p>
              <ul className="chips" aria-label="Highlights"><li><Ico name="bolt" size={26} /><span>30-day<br />Free Trial</span></li><li><Ico name="shield" size={26} /><span>No Card<br />Needed</span></li><li><Ico name="rocket" size={26} /><span>UPI Ready</span></li></ul>
              <div className="land-hero-actions"><button type="button" className="land-button big" onClick={() => setAccount('register')}>Get Started Free →</button><button type="button" className="land-demo" aria-haspopup="dialog" onClick={() => show('how')}><span className="play"><Ico name="play" size={18} /></span>Watch Demo</button></div>
            </div>
          </section>
        </div>
      </div>
      <section className="land-journey" id="journey" aria-label="How a table goes with Galla">
        <h2><i aria-hidden="true">—</i> From Order to All Done <i aria-hidden="true">—</i></h2>
        <div className="land-steps">{STEPS.map((s, i) => (
          <article key={s.title} className="step" style={{ ['--i' as string]: i }}>
            <span className="step-picture" aria-hidden="true"><img src={s.image} alt="" /></span>
            <span className="step-n" aria-hidden="true">{i + 1}</span>
            <h3><button type="button" aria-haspopup="dialog" onClick={() => show('features', s.id)}>{s.title}</button></h3><p>{s.text}</p>
          </article>))}</div>
      </section>
      <section className="land-overview" aria-label="What Galla covers">
        <div className="ov-intro"><img className="ov-plate" src="/landing/plate.jpg" alt="" aria-hidden="true" /><h2>Everything a restaurant counter <span>needs</span></h2><p>A complete restaurant management system for today’s fast-paced business.</p><button type="button" className="land-button" aria-haspopup="dialog" onClick={() => show('features')}>Explore All Features →</button></div>
        <div className="overview-grid" role="list" aria-label="Galla highlights">
          {OVERVIEW.map(([id, text, icon]) => <button key={id} type="button" role="listitem" aria-haspopup="dialog" onClick={() => show('features', id === 'more' ? undefined : id)}><img src={icon} alt="" aria-hidden="true" />{text}</button>)}
        </div>
        <div className="overview-note" id="testimonials">
          {REVIEWS.length > 0
            ? <><ReviewCarousel reviews={REVIEWS} compact /><button type="button" className="note-link" onClick={() => show('reviews')}>All reviews →</button></>
            : <><span className="note-mark" aria-hidden="true">❝</span><h3>Made for busy restaurants.</h3><p>From the first order to the last bill, Galla helps your team keep service moving.</p><button type="button" className="note-link" onClick={() => setAccount('register')}>Try it free for 30 days →</button></>}
        </div>
      </section>
      <footer className="land-foot">
        <div className="foot-brand"><a className="land-brand" href="#home" aria-label="Galla home"><img src="/landing/logo-chef.jpg" alt="" width="70" height="72" /><span><b>Galla</b><small>Restaurant POS</small></span></a><p>Smart. Simple. Powerful.</p></div>
        <div><strong>Quick Links</strong><button type="button" onClick={() => window.scrollTo({ top: 0, behavior: 'smooth' })}>Home</button><button type="button" onClick={() => show('features')}>Features</button><button type="button" onClick={() => show('pricing')}>Pricing</button><button type="button" onClick={() => show('contact')}>Contact Us</button></div>
        <div><strong>Get in Touch</strong><a href={CONTACT.phoneHref}><Ico name="phone" size={15} />{CONTACT.phoneDisplay}</a><a href={CONTACT.emailHref}><Ico name="mail" size={15} />{CONTACT.email}</a><a href={CONTACT.whatsappHref} target="_blank" rel="noopener noreferrer">WhatsApp<span className="sr-only"> (opens in a new tab)</span></a></div>
        <div><strong>Restaurant billing</strong><p>Made for restaurants in India.</p><button type="button" className="land-foot-signin" onClick={() => setAccount('login')}>Sign in →</button></div>
        <img className="foot-sky" src="/landing/skyline.jpg" alt="" aria-hidden="true" />
        <p className="land-copyright">© {new Date().getFullYear()} Galla Restaurant POS. All rights reserved. <span>Made with <b aria-hidden="true">♥</b> in India 🇮🇳</span></p>
      </footer>
      {info && <InfoDialog open={info} onClose={() => setInfo(null)} onAccount={toAccount} />}
      {account && <Modal title="Your Galla account" size="md" onClose={closeAccount}>
        <button type="button" className="land-modal-close" aria-label="Close account dialog" onClick={closeAccount}>×</button>
        <p className="land-modal-intro">Restaurant billing, made simple.</p>
        <div className="land-form">{children(account)}</div>
      </Modal>}
    </main>)
}

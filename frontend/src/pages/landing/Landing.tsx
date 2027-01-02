import { useEffect, useState, type PointerEvent as PtrEvent, type ReactNode } from 'react'
import { api } from '../../lib/api'
import { Modal } from '../../components/ui/Modal'
import { CONTACT } from '../../lib/contact'
import Ico from './Ico'
import InfoDialog, { type Open, type Tab } from './InfoDialog'
import ReviewCarousel from './ReviewCarousel'
import { OVERVIEW, STEPS, STEP_CUE } from './landingContent'
import { usePublicReviews } from './usePublicReviews'
import { armSound, cue, setSoundOn, soundOn, type Cue } from './sound'
import './landing.css'

const NAV: [string, string, Tab | 'home'][] = [['Home', 'home', 'home'], ['Features', 'star', 'features'], ['How it Works', 'play', 'how'], ['Pricing', 'tag', 'pricing'], ['Testimonials', 'users', 'reviews'], ['Contact Us', 'mail', 'contact']]

/** Hover (mouse or pen only) plays the matching sound cue; touch just opens things. */
const hear = (k: Cue) => ({ onPointerEnter: (e: PtrEvent) => { if (e.pointerType !== 'touch') cue(k) } })
const SAY = ['Table 4 · 2 Butter Naan!', 'Order’s up! 🍽️', 'Bill ready ✓', 'Paid by UPI ✓', 'Kitchen: one more minute!']
const FLY = ['🧾', '🍛', '₹', '⭐', '🥘', '✨']

/** Public landing page. Features, how it works, pricing, reviews and contact open in a 3D pop-up instead of a long scroll. The account form is passed in so the page does not care whether it is the restaurant or platform sign-in. */
export default function Landing({ children, onAccountClose }: { children: (mode: 'login' | 'register') => ReactNode; onAccountClose?: () => void }) {
  const reviews = usePublicReviews()
  const [env, setEnv] = useState<string | null>(null)
  const [account, setAccount] = useState<'login' | 'register' | null>(null)
  const [info, setInfo] = useState<Open | null>(null)
  const closeAccount = () => { setAccount(null); onAccountClose?.() }
  const show = (tab: Tab, feature?: string, play?: boolean) => setInfo({ tab, feature, play })
  const toAccount = (m: 'login' | 'register') => { setInfo(null); setAccount(m) }
  const [sound, setSound] = useState(soundOn())
  const [say, setSay] = useState(0)
  const flip = () => { const v = !sound; setSoundOn(v); setSound(v); if (v) cue('order') }
  useEffect(() => armSound(), [])
  useEffect(() => { const t = window.setInterval(() => setSay((n) => (n + 1) % SAY.length), 3600); return () => window.clearInterval(t) }, [])
  // sections fade and rise as they scroll into view; with no IntersectionObserver (or reduced motion) everything just shows
  useEffect(() => {
    const els = Array.from(document.querySelectorAll<HTMLElement>('.land-journey, .land-overview, .land-foot'))
    if (typeof IntersectionObserver === 'undefined' || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
    const io = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting) { e.target.classList.add('in'); io.unobserve(e.target) } }), { threshold: 0.12 })
    els.forEach((el) => { el.classList.add('reveal'); io.observe(el) })
    return () => { io.disconnect(); els.forEach((el) => el.classList.remove('reveal', 'in')) }
  }, [])
  useEffect(() => { api<{ env: string }>('/public/config').then((c) => setEnv(c?.env ?? null)).catch(() => undefined) }, [])
  return (
    <main className="stage landing" id="home">
      <div className="land-scene">
        <div className="land-scene-in">
          <div className="land-art" aria-hidden="true" {...hear('chef')}>
            <img className="chef-img" src="/landing/hero.jpg" alt="" width="900" height="378" />
            <i className="steam s1" /><i className="steam s2" /><i className="steam s3" />
            <span className="chef-say" key={say}>{SAY[say]}</span>
            {FLY.map((f, n) => <b key={f} className="fly" style={{ ['--n' as string]: n }}>{f}</b>)}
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
              <button type="button" className="land-sound" aria-pressed={sound} aria-label={sound ? 'Sound effects on' : 'Sound effects off'} title={sound ? 'Sound on' : 'Sound off'} onClick={flip}>{sound ? '🔊' : '🔇'}</button><button type="button" className="land-button" onClick={() => setAccount('login')}><Ico name="user" size={17} />Sign in →</button>
            </div>
          </header>
          <section className="land-hero" aria-label="Galla restaurant billing">
            <div className="land-copy">
              <p className="eyebrow">Restaurant Billing, Made for India 🇮🇳</p>
              <h1 className="land-title">Galla: <span className="grad">Restaurant POS &amp; KOT</span> Billing Software for India</h1>
              <p className="land-sub">GST billing, KOT kitchen tickets and table QR ordering for restaurants, cafes, cloud kitchens and dhabas. Orders reach the kitchen, bills are right the first time, and guests pay in seconds.</p>
              <ul className="chips" aria-label="Highlights"><li><Ico name="bolt" size={26} /><span>30-day<br />Free Trial</span></li><li><Ico name="shield" size={26} /><span>No Card<br />Needed</span></li><li><Ico name="rocket" size={26} /><span>UPI Ready</span></li></ul>
              <div className="land-hero-actions"><button type="button" className="land-button big" onClick={() => setAccount('register')}>Get Started Free →</button><button type="button" className="land-demo" aria-haspopup="dialog" onClick={() => show('how', undefined, true)}><span className="play"><Ico name="play" size={18} /></span>Watch Demo</button></div>
            </div>
          </section>
        </div>
      </div>
      <section className="land-journey" id="journey" aria-label="How a table goes with Galla">
        <h2><i aria-hidden="true">—</i> From Order to All Done <i aria-hidden="true">—</i></h2>
        <div className="land-steps">{STEPS.map((s, i) => (
          <article key={s.title} className="step" data-cue={STEP_CUE[s.id]} style={{ ['--i' as string]: i }} {...hear(STEP_CUE[s.id] as Cue)}>
            <span className="step-picture" aria-hidden="true"><img src={s.image} alt="" /></span>
            <span className="step-n" aria-hidden="true">{i + 1}</span>
            <h3><button type="button" aria-haspopup="dialog" onClick={() => show('features', s.id)}>{s.title}</button></h3><p>{s.text}</p>
          </article>))}</div>
      </section>
      <section className="land-overview" aria-label="What Galla covers">
        <div className="ov-intro"><img className="ov-plate" src="/landing/plate.jpg" alt="" aria-hidden="true" /><h2>Everything a restaurant counter <span>needs</span></h2><p>GST billing, KOT, stock and reports for restaurants, cafes, cloud kitchens and dhabas.</p><button type="button" className="land-button" aria-haspopup="dialog" onClick={() => show('features')}>Explore All Features →</button></div>
        <div className="overview-grid" role="list" aria-label="Galla highlights">
          {OVERVIEW.map(([id, text, icon]) => <button key={id} type="button" role="listitem" data-cue={id} aria-haspopup="dialog" {...hear(id as Cue)} onClick={() => show('features', id === 'more' ? undefined : id)}><img src={icon} alt="" aria-hidden="true" />{text}</button>)}
        </div>
        <div className="overview-note" id="testimonials">
          {reviews.length > 0
            ? <><ReviewCarousel reviews={reviews} compact /><button type="button" className="note-link" onClick={() => show('reviews')}>All reviews →</button></>
            : <><span className="note-mark" aria-hidden="true">❝</span><h3>Made for busy restaurants.</h3><p>From the first order to the last bill, Galla helps your team keep service moving.</p><button type="button" className="note-link" onClick={() => setAccount('register')}>Try it free for 30 days →</button></>}
        </div>
      </section>
      <section className="land-hindi" lang="hi" aria-label="हिंदी में जानकारी">
        <h2>रेस्टोरेंट, कैफ़े और ढाबे के लिए जीएसटी बिलिंग सॉफ्टवेयर</h2>
        <p>गल्ला एक आसान रेस्टोरेंट बिलिंग और KOT सॉफ्टवेयर है। जीएसटी बिलिंग, किचन में ऑर्डर (KOT), टेबल पर क्यूआर ऑर्डर, स्टॉक और अकाउंट्स, सब एक ही जगह। रेस्टोरेंट, कैफ़े, क्लाउड किचन और ढाबे के लिए बना है। पहले 30 दिन मुफ़्त, कार्ड की ज़रूरत नहीं।</p>
        <p><a href={CONTACT.phoneHref}>{CONTACT.phoneDisplay}</a> · <a href={CONTACT.emailHref}>{CONTACT.email}</a></p>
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

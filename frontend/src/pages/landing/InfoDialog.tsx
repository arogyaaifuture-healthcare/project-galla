import { useEffect, useRef, useState, type PointerEvent } from 'react'
import Ico from './Ico'
import ReviewCarousel from './ReviewCarousel'
import VideoBox from './VideoBox'
import { CONTACT } from '../../lib/contact'
import { DEMO_VIDEOS, FEATURES, START, STEPS, type DemoLang } from './landingContent'
import PricingPlans from './PricingPlans'
import { usePublicPlans } from './usePublicPlans'
import { usePublicReviews } from './usePublicReviews'
import { useDemoLanguage } from './useDemoLanguage'

export type Tab = 'features' | 'how' | 'pricing' | 'reviews' | 'contact'
export type Open = { tab: Tab; feature?: string; play?: boolean }
const TABS: [Tab, string, string][] = [['features', 'Features', 'star'], ['how', 'How it works', 'play'], ['pricing', 'Pricing', 'tag'], ['reviews', 'Reviews', 'users'], ['contact', 'Contact us', 'mail']]
const FOCUSABLE = 'a[href],button:not([disabled]),[tabindex]:not([tabindex="-1"])'

/** The demo video, in Hindi or English. The visitor picks the language first (never guessed from their place), and can switch later. */
function DemoVideo({ play }: { play: boolean }) {
  const [lang, choose] = useDemoLanguage()
  const [picked, setPicked] = useState(false)
  const pick = (l: DemoLang) => { setPicked(true); choose(l) }
  if (!lang) return (
    <div className="demo-box">
      <p className="muted" style={{ textAlign: 'center', margin: '8px 0' }}>Watch the demo in · डेमो किस भाषा में देखें</p>
      <div className="demo-lang" role="group" aria-label="Video language">
        {(['hi', 'en'] as const).map((l) => <button key={l} type="button" lang={l} onClick={() => pick(l)}>{DEMO_VIDEOS[l].label}</button>)}
      </div>
    </div>)
  const v = DEMO_VIDEOS[lang]
  return (
    <div className="demo-box">
      <div className="demo-lang" role="group" aria-label="Video language">
        {(['hi', 'en'] as const).map((l) => <button key={l} type="button" className={l === lang ? 'on' : ''} aria-pressed={l === lang} lang={l} onClick={() => pick(l)}>{DEMO_VIDEOS[l].label}</button>)}
      </div>
      <VideoBox key={lang} src={v.src} poster={v.poster} title={v.title} autoPlay={play || picked} />
    </div>)
}

/** The 3D pop-up: features, how it works, pricing, reviews and contact, so visitors never have to scroll the page for them. */
export default function InfoDialog({ open, onClose, onAccount }: { open: Open; onClose: () => void; onAccount: (m: 'login' | 'register') => void }) {
  const reviews = usePublicReviews()
  const plans = usePublicPlans()
  const [tab, setTab] = useState<Tab>(open.tab)
  const [fid, setFid] = useState(open.feature ?? FEATURES[0].id)
  const [dir, setDir] = useState(1)
  const box = useRef<HTMLDivElement>(null); const stage = useRef<HTMLDivElement>(null)
  useEffect(() => { setTab(open.tab); if (open.feature) setFid(open.feature) }, [open])
  useEffect(() => {
    const prev = document.activeElement as HTMLElement | null
    box.current?.querySelector<HTMLElement>('[role=tab][aria-selected=true]')?.focus()
    return () => { prev?.focus?.() }
  }, [])
  const idx = Math.max(0, FEATURES.findIndex((f) => f.id === fid)); const f = FEATURES[idx]
  const pick = (k: number) => { const n = (k + FEATURES.length) % FEATURES.length; setDir(n >= idx ? 1 : -1); setFid(FEATURES[n].id) }
  const tilt = (e: PointerEvent<HTMLDivElement>) => {
    const el = stage.current; if (!el || e.pointerType === 'touch') return
    const r = el.getBoundingClientRect(); const x = (e.clientX - r.left) / r.width - 0.5; const y = (e.clientY - r.top) / r.height - 0.5
    el.style.setProperty('--ry', `${x * 10}deg`); el.style.setProperty('--rx', `${-y * 8}deg`)
  }
  const flat = () => { stage.current?.style.removeProperty('--ry'); stage.current?.style.removeProperty('--rx') }
  const onKey = (e: React.KeyboardEvent) => {
    if (e.key === 'Escape') { e.stopPropagation(); onClose(); return }
    if (e.key === 'Tab' && box.current) {
      const items = [...box.current.querySelectorAll<HTMLElement>(FOCUSABLE)]; if (!items.length) return
      const a = items[0], z = items[items.length - 1]
      if (e.shiftKey && document.activeElement === a) { e.preventDefault(); z.focus() } else if (!e.shiftKey && document.activeElement === z) { e.preventDefault(); a.focus() }
    }
  }
  const tabKey = (e: React.KeyboardEvent, k: number) => {
    if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return
    e.preventDefault(); const n = (k + (e.key === 'ArrowRight' ? 1 : -1) + TABS.length) % TABS.length
    setTab(TABS[n][0]); requestAnimationFrame(() => box.current?.querySelector<HTMLElement>(`#info-tab-${TABS[n][0]}`)?.focus())
  }
  return (
    <div className="info-overlay" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose() }}>
      <div ref={box} className="info-dialog" role="dialog" aria-modal="true" aria-label="About Galla" onKeyDown={onKey}>
        <div className="info-head">
          <div className="info-tabs" role="tablist" aria-label="About Galla">
            {TABS.map(([k, label, ico], n) => <button key={k} id={`info-tab-${k}`} role="tab" type="button" aria-selected={tab === k} aria-controls="info-panel" tabIndex={tab === k ? 0 : -1} className={tab === k ? 'on' : ''} onClick={() => setTab(k)} onKeyDown={(e) => tabKey(e, n)}><Ico name={ico} size={16} />{label}</button>)}
          </div>
          <button type="button" className="info-close" aria-label="Close" onClick={onClose}><Ico name="close" size={20} /></button>
        </div>
        <div id="info-panel" role="tabpanel" aria-labelledby={`info-tab-${tab}`} className="info-body" key={tab}>
          {tab === 'features' && (
            <div className="feat-layout">
              <ul className="feat-rail" aria-label="All features">
                {FEATURES.map((x, k) => <li key={x.id}><button type="button" className={x.id === fid ? 'on' : ''} aria-current={x.id === fid ? 'true' : undefined} onClick={() => pick(k)}><span aria-hidden="true">{x.icon}</span>{x.title}</button></li>)}
              </ul>
              <div className="feat-stage" ref={stage} onPointerMove={tilt} onPointerLeave={flat}>
                <article key={f.id} className={`feat-card ${dir > 0 ? 'from-right' : 'from-left'}`} aria-label={f.title}>
                  <div className="feat-hero">
                    <div className="feat-3d" aria-hidden="true"><span className="face">{f.art ? <img src={f.art} alt="" /> : f.icon}</span><span className="shadow" /></div>
                    <div><h3>{f.title}</h3><p className="feat-tag">{f.tagline}</p></div>
                  </div>
                  <p className="feat-text">{f.text}</p>
                  {f.video && <VideoBox src={f.video} title={`How ${f.title} works`} />}
                  <h4>How it works</h4>
                  <ol className="feat-how">{f.how.map((s, k) => <li key={s} style={{ ['--i' as string]: k }}><span>{k + 1}</span>{s}</li>)}</ol>
                  <ul className="feat-points" aria-label="Highlights">{f.points.map((p) => <li key={p}><Ico name="check" size={14} />{p}</li>)}</ul>
                  {f.soon && <p className="feat-soonnote"><b>Good to know:</b> {f.soon}</p>}
                </article>
                <div className="feat-nav"><button type="button" className="land-secondary" onClick={() => pick(idx - 1)}>← Previous</button><span>{idx + 1} of {FEATURES.length}</span><button type="button" className="land-secondary" onClick={() => pick(idx + 1)}>Next →</button></div>
              </div>
            </div>)}
          {tab === 'how' && (
            <div className="how-wrap">
              <h3 className="info-title">From Order to All Done</h3>
              <DemoVideo play={!!open.play} />
              <ol className="how-steps">{STEPS.map((s, k) => (
                <li key={s.title} style={{ ['--i' as string]: k }}><span className="how-n">{k + 1}</span><img src={s.image} alt="" /><div><h4>{s.title}</h4><p>{s.long}</p></div></li>))}</ol>
              <h3 className="info-title">Up and running in three steps</h3>
              <ol className="start-steps">{START.map((s, k) => <li key={s.title} style={{ ['--i' as string]: k }}><span aria-hidden="true">{s.icon}</span><div><h4>{s.title}</h4><p>{s.text}</p></div></li>)}</ol>
              <p className="info-cta"><button type="button" className="land-button" onClick={() => onAccount('register')}>Get started free →</button></p>
            </div>)}
          {tab === 'pricing' && (
            <div className="price-wrap">
              <h3 className="info-title">Simple pricing, 30 days free</h3>
              <div className="price-grid">
                <article className="plan trial"><h4>Free trial</h4><p className="plan-price">30 days</p><ul>{['Every feature included', 'No card needed', 'We set you up and answer your questions'].map((p) => <li key={p}><Ico name="check" size={14} />{p}</li>)}</ul><button type="button" className="land-button" onClick={() => onAccount('register')}>Start free trial →</button></article>
              </div>
              {plans.length > 0 && <><h3 className="info-title plans-title">After the free trial</h3><PricingPlans plans={plans} /></>}
              {plans.length === 0 && <p className="info-note">After the trial you choose a monthly or a yearly plan. Call or message us for current plans and details.</p>}
              <p className="info-cta"><a className="land-secondary" href={CONTACT.phoneHref}>☎ {CONTACT.phoneDisplay}</a><a className="land-secondary" href={CONTACT.whatsappHref} target="_blank" rel="noopener noreferrer">WhatsApp us<span className="sr-only"> (opens in a new tab)</span></a></p>
            </div>)}
          {tab === 'reviews' && (
            <div className="rev-wrap">
              <h3 className="info-title">What restaurants say</h3>
              {reviews.length > 0 ? <ReviewCarousel reviews={reviews} />
                : <p className="info-note">Reviews from our first restaurants will appear here. Want to try Galla and tell us how it goes? Start your free trial or call us.</p>}
              {reviews.length === 0 && <p className="info-cta"><button type="button" className="land-button" onClick={() => setTab('contact')}>Talk to us →</button></p>}
            </div>)}
          {tab === 'contact' && (
            <div className="contact-wrap">
              <h3 className="info-title">Talk to us</h3>
              <p className="info-note">Want to use Galla in your restaurant, or have a question first? Call, message us on WhatsApp or write to us. We are happy to help.</p>
              <div className="contact-grid">
                <article className="contact-card"><span className="feat-icon" aria-hidden="true">📞</span><h4>Call us</h4><p className="contact-value">{CONTACT.phoneDisplay}</p><a className="land-button" href={CONTACT.phoneHref}>Call now</a></article>
                <article className="contact-card"><span className="feat-icon" aria-hidden="true">💬</span><h4>WhatsApp</h4><p className="contact-value">{CONTACT.phoneDisplay}</p><a className="land-button" href={CONTACT.whatsappHref} target="_blank" rel="noopener noreferrer">Chat on WhatsApp<span className="sr-only"> (opens in a new tab)</span></a></article>
                <article className="contact-card"><span className="feat-icon" aria-hidden="true">✉️</span><h4>Email</h4><p className="contact-value">{CONTACT.email}</p><a className="land-button" href={CONTACT.emailHref}>Write to us</a></article>
              </div>
            </div>)}
        </div>
      </div>
    </div>)
}

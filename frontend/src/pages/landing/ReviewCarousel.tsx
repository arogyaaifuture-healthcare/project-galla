import { useEffect, useState } from 'react'
import Ico from './Ico'
import VideoBox from './VideoBox'
import type { Review } from './landingContent'

/** One review at a time with Previous / Next, numbered dots and an optional video. Real reviews only: it renders nothing for an empty list. */
export default function ReviewCarousel({ reviews, compact = false }: { reviews: Review[]; compact?: boolean }) {
  const [i, setI] = useState(0)
  const [hold, setHold] = useState(false)
  const count = reviews.length
  // turns by itself every few seconds; stops while the visitor is pointing at it, and for people who prefer less motion
  useEffect(() => {
    if (count < 2 || hold || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
    const t = window.setInterval(() => setI((v) => (v + 1) % count), 6500)
    return () => window.clearInterval(t)
  }, [count, hold])
  if (reviews.length === 0) return null
  const n = reviews.length; const at = Math.min(i, n - 1); const r = reviews[at]
  const go = (d: number) => setI((at + d + n) % n)
  return (
    <div className={`rev${compact ? ' compact' : ''}`} role="group" aria-roledescription="carousel" aria-label="Customer reviews" onPointerEnter={() => setHold(true)} onPointerLeave={() => setHold(false)} onFocus={() => setHold(true)} onBlur={() => setHold(false)}>
      <article key={at} className="rev-card" aria-live="polite">
        <span className="rev-mark" aria-hidden="true">❝</span>{r.sample && <span className="rev-sample">Sample review</span>}
        <p className="rev-quote">{r.quote}</p>
        <p className="rev-stars" role="img" aria-label={`${r.stars ?? 5} out of 5 stars`}>{'★'.repeat(r.stars ?? 5)}</p>
        <div className="rev-who">{r.photo && <img src={r.photo} alt="" />}<div><strong>{r.name}</strong><span>{r.role}</span></div></div>
        {r.video && !compact && <VideoBox src={r.video} title={`Video review from ${r.name}`} />}
      </article>
      {n > 1 && (
        <div className="rev-ctl">
          <button type="button" className="rev-btn" aria-label="Previous review" onClick={() => go(-1)}><Ico name="left" size={18} /></button>
          <ol className="rev-dots">{reviews.map((x, k) => <li key={x.name + k}><button type="button" aria-label={`Review ${k + 1} of ${n}`} aria-current={k === at ? 'true' : undefined} className={k === at ? 'on' : ''} onClick={() => setI(k)}>{k + 1}</button></li>)}</ol>
          <button type="button" className="rev-btn" aria-label="Next review" onClick={() => go(1)}><Ico name="right" size={18} /></button>
        </div>)}
    </div>)
}

import { useState } from 'react'
import Qr from '../../ui/Qr'

/** Printable "Order direct" cards for tables and counters, and small stickers for delivery bags. Print, or save as PDF from the print window. */
export default function OrderDirectCards({ link, restaurant }: { link: string; restaurant: string }) {
  const [shop, setShop] = useState(restaurant); const [offer, setOffer] = useState(''); const [kind, setKind] = useState<'card' | 'sticker'>('card')
  const n = kind === 'card' ? 4 : 12
  return (
    <section className="panel stack" aria-label="Order direct cards">
      <h3>Order-direct cards and stickers</h3>
      <p className="muted">Put these on tables, at the counter and on every delivery bag so customers order from you directly next time, with no commission.</p>
      <div className="row wrap no-print">
        <label>Name on the card<input value={shop} maxLength={60} onChange={(e) => setShop(e.target.value)} /></label>
        <label>One line offer (optional)<input value={offer} maxLength={60} placeholder="Only if you really offer it" onChange={(e) => setOffer(e.target.value)} /></label>
        <label>Print<select value={kind} onChange={(e) => setKind(e.target.value as 'card' | 'sticker')}><option value="card">Cards (4 per page)</option><option value="sticker">Small stickers (12 per page)</option></select></label>
        <button type="button" className="btn primary small direct-print" onClick={() => window.print()}>Print or save as PDF</button>
      </div>
      <div className={'direct-sheet print-invoice ' + kind} aria-label="Preview">
        {Array.from({ length: n }, (_, i) => (
          <div key={i} className="direct-card">
            <strong className="direct-title">{shop ? `Order direct from ${shop}` : 'Order direct'}</strong>
            <Qr value={link} size={kind === 'card' ? 150 : 80} label="QR code to order directly" />
            <span>Scan to order. Pay the restaurant directly.</span>
            {offer.trim() && <em>{offer.trim()}</em>}
            <small>{link.replace(/^https?:\/\//, '')}</small>
          </div>))}
      </div>
    </section>)
}

import { useEffect, useState } from 'react'
import { listenDisplay, type DisplayMessage } from '../lib/display/channel'
import { rupees } from '../lib/format'

const IDLE: DisplayMessage = { type: 'cart', state: 'IDLE', outletName: '', lines: [], subtotal: '0' }

/** Plan 25.15: the second-screen view for the customer. Read-only; shows the items and the subtotal, nothing personal. */
export default function DisplayPage() {
  const [m, setM] = useState<DisplayMessage>(IDLE)
  useEffect(() => listenDisplay(setM), [])
  const idle = m.state === 'IDLE' || (m.state === 'ORDERING' && m.lines.length === 0)
  return (
    <main className="display-page" aria-live="polite" style={{ minHeight: '100vh', padding: '32px', background: '#101820', color: '#fff', fontSize: '1.4rem' }}>
      <h1 style={{ margin: 0 }}>{m.outletName || 'Welcome'}</h1>
      {m.state === 'THANKS' ? <p style={{ fontSize: '2.4rem' }}>Thank you! Visit again.</p>
        : idle ? <p style={{ fontSize: '2rem' }}>Welcome. Your order will appear here.</p>
        : (<>
          <table style={{ width: '100%', margin: '24px 0', borderCollapse: 'collapse' }}>
            <thead><tr><th align="left">Item</th><th align="right">Qty</th><th align="right">Amount</th></tr></thead>
            <tbody>{m.lines.map((l, i) => <tr key={i}><td>{l.name}</td><td align="right">{l.qty}</td><td align="right">{rupees(l.amount)}</td></tr>)}</tbody>
          </table>
          <p style={{ fontSize: '2.2rem', fontWeight: 700 }}>Subtotal {rupees(m.subtotal)}</p>
          <p style={{ opacity: 0.75, fontSize: '1rem' }}>{m.state === 'PAYING' ? 'Taxes and any discount are added on your bill.' : 'Taxes are added on your bill.'}</p>
        </>)}
    </main>
  )
}

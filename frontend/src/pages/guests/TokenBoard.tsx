import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import type { TokenRow } from './types'

/** Takeaway token display: put it on a screen facing the counter. Preparing on the left, ready to collect on the right. */
export default function TokenBoard() {
  const [rows, setRows] = useState<TokenRow[] | null>(null); const [error, setError] = useState<string | null>(null)
  useEffect(() => {
    let live = true; let timer: ReturnType<typeof setTimeout>
    async function tick() {
      try {
        const o = await api<{ id: string }[]>('/outlets')
        if (o[0]) { const r = await api<TokenRow[]>('/kitchen/tokens?outletId=' + o[0].id); if (live) { setRows(r); setError(null) } }
      } catch (e) { if (live) setError(e instanceof ApiError ? e.message : 'Cannot reach the server. Trying again…') }
      if (live) timer = setTimeout(() => void tick(), 5000)
    }
    void tick()
    return () => { live = false; clearTimeout(timer) }
  }, [])
  const col = (state: TokenRow['state']) => (rows ?? []).filter((r) => r.state === state)
  const full = () => { try { void document.documentElement.requestFullscreen?.() } catch { /* not allowed here */ } }
  return (
    <div className="workspace-page tokens" aria-label="Token display">
      <div className="row between"><h2>Takeaway tokens</h2><button type="button" className="btn small" onClick={full}>⛶ Full screen</button></div>
      {error && <div role="alert" className="alert">{error}</div>}
      {rows === null && !error && <p>Loading…</p>}
      {rows && (
        <div className="tok-cols">
          <section className="tok-col prep" aria-label="Preparing"><h3><span aria-hidden="true">🍳</span> Preparing</h3>
            <div className="tok-grid">{col('PREPARING').map((r) => <span key={r.orderId} className="tok">{r.label}</span>)}</div>
            {col('PREPARING').length === 0 && <p className="muted">Nothing being prepared.</p>}</section>
          <section className="tok-col ready" aria-label="Ready to collect"><h3><span aria-hidden="true">✅</span> Ready to collect</h3>
            <div className="tok-grid">{col('READY').map((r) => <span key={r.orderId} className="tok ok">{r.label}</span>)}</div>
            {col('READY').length === 0 && <p className="muted">Nothing ready yet.</p>}</section>
        </div>)}
    </div>
  )
}

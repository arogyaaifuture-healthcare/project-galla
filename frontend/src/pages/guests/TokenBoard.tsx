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
  return (
    <div className="workspace-page" aria-label="Token display">
      <h2>Takeaway tokens</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      {rows === null && !error && <p>Loading…</p>}
      {rows && (
        <div className="row wrap" style={{ alignItems: 'flex-start', gap: 32 }}>
          <section className="grow" aria-label="Preparing"><h3>Preparing</h3><div className="row wrap">{col('PREPARING').map((r) => <span key={r.orderId} className="panel" style={{ fontSize: '2rem', padding: '12px 20px' }}>{r.label}</span>)}{col('PREPARING').length === 0 && <p className="muted">Nothing being prepared.</p>}</div></section>
          <section className="grow" aria-label="Ready to collect"><h3>Ready to collect</h3><div className="row wrap">{col('READY').map((r) => <span key={r.orderId} className="panel ok" style={{ fontSize: '2.4rem', padding: '12px 24px', fontWeight: 700 }}>{r.label}</span>)}{col('READY').length === 0 && <p className="muted">Nothing ready yet.</p>}</div></section>
        </div>)}
    </div>
  )
}

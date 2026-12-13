import { useEffect, useState } from 'react'
import { api, ApiError } from '../lib/api'

type Status = { available: boolean; autoSend: boolean }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

/** Switch for sending bills on WhatsApp by themselves. The server must be connected to WhatsApp first (docs/WHATSAPP_META_SETUP.md). */
export default function WhatsappAutoCard({ outletId }: { outletId: string }) {
  const [st, setSt] = useState<Status | null>(null); const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  useEffect(() => { api<Status>('/whatsapp/status?outletId=' + outletId).then((s) => setSt(s && typeof s.available === 'boolean' ? s : null)).catch((e) => setErr(msg(e))) }, [outletId])
  async function change(on: boolean) {
    setBusy(true); setErr(null)
    try { setSt(await api<Status>(`/outlets/${outletId}/whatsapp-auto`, { method: 'PUT', body: JSON.stringify({ enabled: on }) })) } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  return (
    <section className="panel stack" aria-label="Automatic WhatsApp bills">
      <h3>Automatic WhatsApp bills</h3>
      <p className="muted">Send the bill to the guest's WhatsApp by itself, after the cashier confirms the guest agrees. Until you switch it on, the cashier shares the bill by hand as before.</p>
      {err && <div role="alert" className="alert">{err}</div>}
      {st && !st.available && <p role="status">Not connected yet. WhatsApp has to be set up on the server first (Meta business account and an approved message template). Ask your Galla support to complete the setup.</p>}
      {st?.available && <label className="row"><input type="checkbox" checked={st.autoSend} disabled={busy} onChange={(e) => void change(e.target.checked)} /> <span>Send bills automatically from this outlet</span></label>}
    </section>
  )
}

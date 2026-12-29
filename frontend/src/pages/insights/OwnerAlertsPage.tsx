import { type FormEvent, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { when } from '../../lib/format'
import { Table } from '../../components/ui/Table'

type Settings = { alertsEnabled: boolean; digestEnabled: boolean; digestHour: number; voidEnabled: boolean; voidAmount: string | number; discountEnabled: boolean; discountPercent: string | number; refundEnabled: boolean; refundAmount: string | number; cashEnabled: boolean; cashDifference: string | number }
type SettingsView = { settings: Settings; whatsappConnected: boolean; whatsappTemplates: boolean }
type Person = { userId: string; name: string; role: string; email: string; emailOn: boolean; whatsappOn: boolean; consent: boolean; hasPhone: boolean; phoneMasked: string }
type Recipients = { configured: boolean; whatsappConnected: boolean; whatsappTemplates: boolean; people: Person[] }
type Choice = { emailOn: boolean; whatsappOn: boolean; consent: boolean }
type LogRow = { kind: string; summary: string; at: string }
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const hourLabel = (h: number) => `${h % 12 === 0 ? 12 : h % 12}:00 ${h < 12 ? 'am' : 'pm'}`
const KIND: Record<string, string> = { DIGEST: 'Daily summary', VOID: 'Bill voided', OWN_WAIT: 'Own-link order waiting', REPEAT_VOID: 'Many voids', ONLINE_WAIT: 'Online order waiting', DISCOUNT: 'Big discount', REFUND: 'Refund', CASH: 'Cash difference', CAP: 'Held back' }

/** Insights → Owner alerts: what is sent to the owner's phone and inbox, and to whom. Owners change it; managers can look. */
export default function OwnerAlertsPage({ isOwner }: { isOwner: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [view, setView] = useState<SettingsView | null>(null)
  const [s, setS] = useState<Settings | null>(null)
  const [rec, setRec] = useState<Recipients | null>(null)
  const [choice, setChoice] = useState<Record<string, Choice>>({})
  const [log, setLog] = useState<LogRow[]>([])
  const [ok, setOk] = useState<string | null>(null); const [err, setErr] = useState<string | null>(null); const [busy, setBusy] = useState(false)

  const loadRecipients = (r: Recipients) => { setRec(r); setChoice(Object.fromEntries(r.people.map((p) => [p.userId, { emailOn: p.emailOn, whatsappOn: p.whatsappOn, consent: p.consent }]))) }
  useEffect(() => {
    let live = true
    api<{ id: string }[]>('/outlets').then(async (l) => {
      const o = l[0]?.id; if (!o || !live) return
      setOutlet(o)
      const [v, r, g] = await Promise.all([api<SettingsView>(`/owner-alerts/settings?outletId=${o}`), api<Recipients>('/owner-alerts/recipients'), api<LogRow[]>('/owner-alerts/log')])
      if (!live) return
      setView(v); setS(v.settings); loadRecipients(r); setLog(g)
    }).catch((e) => { if (live) setErr(msg(e)) })
    return () => { live = false }
  }, [])

  if (err && !s) return <section className="panel stack"><h2>Owner alerts</h2><div role="alert" className="alert">{err}</div></section>
  if (!s || !view || !rec || !outlet) return <p role="status" className="muted">Loading…</p>
  const cur: Settings = s, people = rec.people
  const set = <K extends keyof Settings>(k: K, v: Settings[K]) => setS({ ...s, [k]: v })
  const num = (k: 'voidAmount' | 'discountPercent' | 'refundAmount' | 'cashDifference', label: string) =>
    <input type="number" min="0" step="any" aria-label={label} disabled={!isOwner} value={s[k]} onChange={(e) => set(k, e.target.value)} />
  const pick = (id: string, patch: Partial<Choice>) => setChoice({ ...choice, [id]: { ...choice[id], ...patch } })

  async function save(e: FormEvent) {
    e.preventDefault(); setBusy(true); setErr(null); setOk(null)
    try {
      const body = { ...cur, voidAmount: String(cur.voidAmount), discountPercent: String(cur.discountPercent), refundAmount: String(cur.refundAmount), cashDifference: String(cur.cashDifference) }
      const v = await api<SettingsView>(`/owner-alerts/settings?outletId=${outlet}`, { method: 'PUT', body: JSON.stringify(body) })
      const chosen = people.filter((p) => choice[p.userId]?.emailOn || choice[p.userId]?.whatsappOn).map((p) => ({ userId: p.userId, ...choice[p.userId] }))
      const r = await api<Recipients>('/owner-alerts/recipients', { method: 'PUT', body: JSON.stringify({ people: chosen }) })
      setView(v); setS(v.settings); loadRecipients(r); setOk('Saved.')
    } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }
  async function test() {
    setBusy(true); setErr(null); setOk(null)
    try { const r = await api<{ note: string }>(`/owner-alerts/test?outletId=${outlet}`, { method: 'POST', body: '{}' }); setOk(r.note); setLog(await api<LogRow[]>('/owner-alerts/log')) } catch (x) { setErr(msg(x)) } finally { setBusy(false) }
  }

  return (
    <div className="workspace-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">🔔</span><div><p className="workspace-eyebrow">INSIGHTS</p><h2>Owner alerts</h2>
        <p>Know what happened at your counter without opening Galla: a short summary every night, and a message the moment something looks wrong.</p></div></header>
      <dl className="stat-row" aria-label="Alert status">
        <div className="stat"><dt>Alerts</dt><dd>{s.alertsEnabled ? <span className="tag ok">On</span> : <span className="tag bad">Off</span>}</dd></div>
        <div className="stat"><dt>Daily summary</dt><dd>{s.alertsEnabled && s.digestEnabled ? hourLabel(s.digestHour) : <span className="tag">Off</span>}</dd></div>
        <div className="stat"><dt>Email</dt><dd>{people.filter((p) => choice[p.userId]?.emailOn).length || 'All owners'}</dd></div>
        <div className="stat"><dt>WhatsApp</dt><dd>{!view.whatsappConnected ? <span className="tag warn">Not connected</span> : !view.whatsappTemplates ? <span className="tag warn">Waiting for approval</span> : <span className="tag ok">Ready</span>}</dd></div>
      </dl>
      {!view.whatsappConnected
        ? <p role="status" className="banner info">Email works now. WhatsApp messages start once Galla is connected to your WhatsApp Business account.</p>
        : !view.whatsappTemplates && <p role="status" className="banner info">WhatsApp is connected, but the message templates are not approved yet, so alerts go by email for now.</p>}
      <form className="panel stack" onSubmit={(e) => void save(e)} aria-label="Owner alert settings">
        <label className="row"><input type="checkbox" disabled={!isOwner} checked={s.alertsEnabled} onChange={(e) => set('alertsEnabled', e.target.checked)} /> <strong>Send me alerts and the daily summary</strong></label>
        <fieldset className="stack" disabled={!isOwner || !s.alertsEnabled}>
          <legend>Daily summary</legend>
          <label className="row"><input type="checkbox" checked={s.digestEnabled} onChange={(e) => set('digestEnabled', e.target.checked)} /> Send a summary of the day at
            <select aria-label="Summary time" value={s.digestHour} onChange={(e) => set('digestHour', Number(e.target.value))}>{Array.from({ length: 24 }, (_, h) => <option key={h} value={h}>{hourLabel(h)}</option>)}</select></label>
          <legend>Alert me when</legend>
          <label className="row"><input type="checkbox" checked={s.voidEnabled} onChange={(e) => set('voidEnabled', e.target.checked)} /> a bill of ₹ {num('voidAmount', 'Void amount')} or more is voided</label>
          <label className="row"><input type="checkbox" checked={s.discountEnabled} onChange={(e) => set('discountEnabled', e.target.checked)} /> a bill has a discount of {num('discountPercent', 'Discount percent')} % or more</label>
          <label className="row"><input type="checkbox" checked={s.refundEnabled} onChange={(e) => set('refundEnabled', e.target.checked)} /> a refund of ₹ {num('refundAmount', 'Refund amount')} or more is given</label>
          <label className="row"><input type="checkbox" checked={s.cashEnabled} onChange={(e) => set('cashEnabled', e.target.checked)} /> a cash drawer is off by ₹ {num('cashDifference', 'Cash difference')} or more at shift close</label>
        </fieldset>
        <h3>Who gets them</h3>
        <p className="muted">If nobody is chosen, every owner gets the email. WhatsApp needs the person's mobile number in Staff and their agreement.</p>
        <div className="table-wrap"><table className="table" aria-label="Who gets alerts"><thead><tr><th>Person</th><th>Email</th><th>WhatsApp</th></tr></thead><tbody>
          {rec.people.map((p) => {
            const c = choice[p.userId] ?? { emailOn: false, whatsappOn: false, consent: false }
            return <tr key={p.userId}><td>{p.name}<br /><small className="muted">{p.role === 'OWNER' ? 'Owner' : 'Manager'} · {p.email}</small></td>
              <td><input type="checkbox" disabled={!isOwner} aria-label={`Email ${p.name}`} checked={c.emailOn} onChange={(e) => pick(p.userId, { emailOn: e.target.checked })} /></td>
              <td>{p.hasPhone
                ? <><label className="row"><input type="checkbox" disabled={!isOwner} aria-label={`WhatsApp ${p.name}`} checked={c.whatsappOn} onChange={(e) => pick(p.userId, { whatsappOn: e.target.checked })} /> {p.phoneMasked}</label>
                  {c.whatsappOn && <label className="row"><input type="checkbox" disabled={!isOwner} aria-label={`${p.name} agrees to WhatsApp messages`} checked={c.consent} onChange={(e) => pick(p.userId, { consent: e.target.checked })} /> {p.name} agrees to receive WhatsApp messages from Galla</label>}</>
                : <small className="muted">Add a mobile number in Staff first</small>}</td></tr>
          })}
        </tbody></table></div>
        {err && <div role="alert" className="alert">{err}</div>}{ok && <p role="status" className="ok">{ok}</p>}
        {isOwner ? <div className="row"><button className="btn primary" type="submit" disabled={busy}>Save</button><button className="btn" type="button" disabled={busy} onClick={() => void test()}>Send me a test</button></div>
          : <p className="muted">Only the owner can change these settings.</p>}
      </form>
      <section className="panel stack" aria-label="Recent alerts"><h3>Recent alerts</h3>
        <Table<LogRow> rows={log} rowKey={(r) => r.at + r.kind + r.summary} pageSize={8} emptyMessage="Nothing yet. Alerts you receive will be listed here. Use “Send me a test” to check that they reach you."
          columns={[
            { key: 'at', header: 'When', render: (r) => when(r.at), sortValue: (r) => r.at },
            { key: 'kind', header: 'Type', render: (r) => <span className={`tag ${r.kind === 'DIGEST' ? 'info' : r.kind === 'CAP' ? 'warn' : 'bad'}`}>{KIND[r.kind] ?? r.kind}</span> },
            { key: 'what', header: 'What happened', render: (r) => r.summary },
          ]} />
      </section>
    </div>)
}

import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
import { printHtml, type PrintResult } from '../lib/printing'

type Agent = { id: string; name: string; active: boolean; online: boolean; lastSeenAt?: string | null }
type Job = { id: string; printer: string; docType: string; status: string; attempts: number; lastError?: string | null; createdAt: string }
type Printer = { id: string; name: string; purpose: 'BILL' | 'KOT'; paperWidthMm: number; connection: 'BROWSER' | 'AGENT'; deviceAddress?: string | null; stationId?: string | null; active: boolean }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')

/** Settings → Printers (plan 8.5 and 8.6). Browser printers print through the browser's print dialog; agent printers are filled in by the print agent. */
export default function PrintersCard() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [list, setList] = useState<Printer[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [ok, setOk] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [agents, setAgents] = useState<Agent[]>([]); const [jobs, setJobs] = useState<Job[]>([]); const [token, setToken] = useState<string | null>(null); const [conn, setConn] = useState<'BROWSER' | 'AGENT'>('BROWSER')

  const load = useCallback(async (o: string) => {
    try { const [p, a, j] = await Promise.all([api<Printer[]>('/printers?outletId=' + o), api<Agent[]>('/print-agents?outletId=' + o), api<Job[]>('/print-jobs?outletId=' + o)]); setList(p); setAgents(a); setJobs(j) } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutlet(l[0].id); return load(l[0].id) } setList([]) }).catch((e) => setError(msg(e))) }, [load])

  async function run(fn: () => Promise<unknown>, done: string) {   // a string returned by fn replaces the default message
    setBusy(true); setError(null); setOk(null)
    try { const said = await fn(); setOk(typeof said === 'string' ? said : done); if (outlet) await load(outlet); return true } catch (e) { setError(msg(e)); return false } finally { setBusy(false) }
  }
  async function add(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const form = e.currentTarget; const f = new FormData(form)
    const saved = await run(() => api('/printers', { method: 'POST', body: JSON.stringify({ outletId: outlet, name: String(f.get('name')).trim(), purpose: f.get('purpose'), paperWidthMm: f.get('paperWidthMm'), connection: conn,
      ...(conn === 'AGENT' ? { agentId: f.get('agentId'), deviceAddress: String(f.get('deviceAddress') ?? '').trim() } : {}) }) }), 'Printer added.')
    if (saved) form.reset()
  }
  const test = (p: Printer) => run(async () => { const r = await api<PrintResult>(`/printers/${p.id}/test`, { method: 'POST', body: '{}' }); if (r.mode === 'HTML' && r.html) { printHtml(r.html); return 'Opened the print dialog.' } return 'Test page sent to the printer.' }, 'Done.')
  async function addAgent(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const form = e.currentTarget; const name = String(new FormData(form).get('agentName') ?? '').trim()
    await run(async () => { const c = await api<{ token: string }>('/print-agents', { method: 'POST', body: JSON.stringify({ outletId: outlet, name }) }); setToken(c.token); form.reset() }, 'Print agent created. Copy its token now: it is shown only once.')
  }
  const toggleAgent = (a: Agent) => run(() => api(`/print-agents/${a.id}`, { method: 'PATCH', body: JSON.stringify({ active: !a.active }) }), a.active ? 'Print agent switched off.' : 'Print agent switched on.')
  const retry = (j: Job) => run(() => api(`/print-jobs/${j.id}/retry`, { method: 'POST', body: '{}' }), 'Queued again.')
  const toggle = (p: Printer) => run(() => api(`/printers/${p.id}`, { method: 'PATCH', body: JSON.stringify({ active: !p.active }) }), p.active ? 'Printer switched off.' : 'Printer switched on.')

  return (
    <section className="panel stack" aria-label="Printers"><h2>Printers</h2>
      <p className="muted">With no printer set up, bills and kitchen tickets open the browser print dialog on an 80 mm page. Add a printer to choose the paper width (58 or 80 mm) and to separate bill and kitchen printers.</p>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <p role="status">{ok}</p>}
      {!list && !error && <p role="status">Loading…</p>}
      {list && (list.length === 0 ? <p className="muted">No printers yet.</p> :
        <table className="grid"><thead><tr><th>Name</th><th>Used for</th><th>Paper</th><th>Connection</th><th>Status</th><th /></tr></thead>
          <tbody>{list.map((p) => <tr key={p.id}><td>{p.name}</td><td>{p.purpose === 'BILL' ? 'Bills' : 'Kitchen tickets'}</td><td>{p.paperWidthMm} mm</td>
            <td>{p.connection === 'BROWSER' ? 'Browser' : `Print agent${p.deviceAddress ? ' · ' + p.deviceAddress : ''}`}</td><td>{p.active ? 'On' : 'Off'}</td>
            <td className="row"><button className="btn" disabled={busy || !p.active} onClick={() => void test(p)}>Test print</button><button className="btn" disabled={busy} onClick={() => void toggle(p)}>{p.active ? 'Switch off' : 'Switch on'}</button></td></tr>)}</tbody></table>)}
      <form onSubmit={(e) => void add(e)} className="inline" aria-label="Add printer">
        <label>Name<input name="name" required maxLength={60} placeholder="e.g. Front desk" /></label>
        <label>Used for<select name="purpose" defaultValue="BILL"><option value="BILL">Bills</option><option value="KOT">Kitchen tickets</option></select></label>
        <label>Paper<select name="paperWidthMm" defaultValue="80"><option value="80">80 mm</option><option value="58">58 mm</option></select></label>
        <label>Connection<select name="connection" value={conn} onChange={(e) => setConn(e.target.value as 'BROWSER' | 'AGENT')}><option value="BROWSER">Browser print dialog</option><option value="AGENT">Print agent (no dialog)</option></select></label>
        {conn === 'AGENT' && <><label>Print agent<select name="agentId" required><option value="">Choose…</option>{agents.filter((a) => a.active).map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}</select></label>
          <label>Printer address<input name="deviceAddress" required placeholder="tcp://192.168.1.50:9100" /></label></>}
        <button className="btn primary" disabled={busy || !outlet}>Add printer</button>
      </form>
      <h3>Print agents</h3>
      <p className="muted">A print agent is a small program on the counter PC that prints without the browser dialog and prints kitchen tickets automatically. Setup steps are in <code>tools/print-agent/README.md</code>.</p>
      {token && <div role="status" className="alert ok"><p>Agent token (copy it now, it is shown only once):</p><code>{token}</code> <button className="btn" onClick={() => { void navigator.clipboard?.writeText(token) }}>Copy</button> <button className="btn" onClick={() => setToken(null)}>Done</button></div>}
      {agents.length > 0 && <ul className="plain">{agents.map((a) => <li key={a.id} className="row"><strong>{a.name}</strong><span className="muted">{!a.active ? 'Off' : a.online ? 'Online' : 'Not connected'}</span><button className="btn" disabled={busy} onClick={() => void toggleAgent(a)}>{a.active ? 'Switch off' : 'Switch on'}</button></li>)}</ul>}
      <form onSubmit={(e) => void addAgent(e)} className="inline" aria-label="Add print agent"><label>Agent name<input name="agentName" required maxLength={60} placeholder="e.g. Counter PC" /></label><button className="btn" disabled={busy || !outlet}>Add print agent</button></form>
      {jobs.some((j) => j.status !== 'PRINTED') && <><h3>Print queue</h3><ul className="plain">{jobs.filter((j) => j.status !== 'PRINTED').map((j) => <li key={j.id} className="row">{j.docType === 'KOT' ? 'Kitchen ticket' : j.docType === 'BILL' ? 'Bill' : 'Test page'} → {j.printer} · {j.status.toLowerCase()}{j.status === 'FAILED' && j.lastError ? ` (${j.lastError})` : ''}{j.status === 'FAILED' && <button className="btn" disabled={busy} onClick={() => void retry(j)}>Retry</button>}</li>)}</ul></>}
    </section>)
}

import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
import { printHtml, type PrintResult } from '../lib/printing'

type Printer = { id: string; name: string; purpose: 'BILL' | 'KOT'; paperWidthMm: number; connection: 'BROWSER' | 'AGENT'; deviceAddress?: string | null; stationId?: string | null; active: boolean }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')

/** Settings → Printers (plan 8.5 and 8.6). Browser printers print through the browser's print dialog; agent printers are filled in by the print agent. */
export default function PrintersCard() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [list, setList] = useState<Printer[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [ok, setOk] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const load = useCallback(async (o: string) => { try { setList(await api<Printer[]>('/printers?outletId=' + o)) } catch (e) { setError(msg(e)) } }, [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) { setOutlet(l[0].id); return load(l[0].id) } setList([]) }).catch((e) => setError(msg(e))) }, [load])

  async function run(fn: () => Promise<unknown>, done: string) {   // a string returned by fn replaces the default message
    setBusy(true); setError(null); setOk(null)
    try { const said = await fn(); setOk(typeof said === 'string' ? said : done); if (outlet) await load(outlet) } catch (e) { setError(msg(e)) } finally { setBusy(false) }
  }
  async function add(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const form = e.currentTarget; const f = new FormData(form)
    await run(() => api('/printers', { method: 'POST', body: JSON.stringify({ outletId: outlet, name: String(f.get('name')).trim(), purpose: f.get('purpose'), paperWidthMm: f.get('paperWidthMm'), connection: 'BROWSER' }) }), 'Printer added.')
    form.reset()
  }
  const test = (p: Printer) => run(async () => { const r = await api<PrintResult>(`/printers/${p.id}/test`, { method: 'POST', body: '{}' }); if (r.mode === 'HTML' && r.html) { printHtml(r.html); return 'Opened the print dialog.' } return 'Test page sent to the printer.' }, 'Done.')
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
        <button className="btn primary" disabled={busy || !outlet}>Add printer</button>
      </form>
    </section>)
}

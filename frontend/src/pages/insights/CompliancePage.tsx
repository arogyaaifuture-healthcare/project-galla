import { type FormEvent, useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { when } from '../../lib/format'

type Last = { done: boolean; value: string | null; outOfRange: boolean; note: string | null; by: string | null; at: string }
type Task = { id: string; name: string; kind: 'CHECK' | 'TEMP'; minTemp: string | null; maxTemp: string | null; loggedToday: boolean; last: Last | null }
type Doc = { id: string; name: string; number: string | null; expiresOn: string; daysLeft: number; state: 'OK' | 'SOON' | 'EXPIRED' }
type Today = { date: string; tasks: Task[]; documents: Doc[] }
type Row = { date: string; task: string; kind: string; done: boolean; value: string | null; outOfRange: boolean; note: string | null; by: string | null; at: string }
type Report = { from: string; to: string; entries: number; outOfRange: number; rows: Row[]; documents: Doc[] }
type Lang = 'en' | 'hi'

const S = {
  en: { title: 'Food safety log', intro: 'Keep daily food-safety records: tick the checks, write down fridge temperatures and watch for licences that are about to expire. This is a record for you and for inspections. It is not an FSSAI certificate.',
    today: 'Today', done: 'Done', mark: 'Mark done', temp: 'Temperature (°C)', save: 'Save reading', safe: 'Safe range', action: 'What did you do about it?', actionHelp: 'The reading is outside the safe range. Write the action you took.',
    none: 'No checks yet.', noneOwner: 'Add your first check below, or pick from the suggestions.', docs: 'Licences and documents', noDocs: 'No documents yet.', expired: 'Expired', soon: 'Expires soon', ok: 'Valid', days: 'days left',
    addCheck: 'Add a check', name: 'Name', kind: 'Type', tick: 'Tick (done / not done)', tempKind: 'Temperature', min: 'Lowest safe °C', max: 'Highest safe °C', add: 'Add', remove: 'Remove', suggest: 'Suggestions (edit them to match your kitchen)',
    addDoc: 'Add a document', docName: 'Document (e.g. FSSAI licence)', docNo: 'Number (optional)', expires: 'Expires on', report: 'Inspection report', from: 'From', to: 'To', show: 'Show report', print: 'Print or save as PDF',
    entries: 'entries', outOf: 'outside the safe range', loggedBy: 'by', lang: 'हिन्दी', empty: 'Nothing was logged in this period.', note: 'This is record-keeping only. It does not certify that the restaurant meets FSSAI rules.', no: 'Not done' },
  hi: { title: 'खाद्य सुरक्षा रजिस्टर', intro: 'रोज़ की खाद्य-सुरक्षा जाँच दर्ज करें: जाँच पर टिक करें, फ्रिज का तापमान लिखें और ख़त्म होने वाले लाइसेंस पर नज़र रखें। यह आपके और निरीक्षण के लिए रिकॉर्ड है। यह FSSAI का प्रमाणपत्र नहीं है।',
    today: 'आज', done: 'हो गया', mark: 'हो गया लिखें', temp: 'तापमान (°C)', save: 'रीडिंग सहेजें', safe: 'सुरक्षित सीमा', action: 'आपने इसके लिए क्या किया?', actionHelp: 'रीडिंग सुरक्षित सीमा से बाहर है। जो कदम उठाया वह लिखें।',
    none: 'अभी कोई जाँच नहीं है।', noneOwner: 'नीचे अपनी पहली जाँच जोड़ें, या सुझावों में से चुनें।', docs: 'लाइसेंस और दस्तावेज़', noDocs: 'अभी कोई दस्तावेज़ नहीं।', expired: 'समाप्त', soon: 'जल्द समाप्त', ok: 'मान्य', days: 'दिन बाकी',
    addCheck: 'जाँच जोड़ें', name: 'नाम', kind: 'प्रकार', tick: 'टिक (हुआ / नहीं हुआ)', tempKind: 'तापमान', min: 'सबसे कम सुरक्षित °C', max: 'सबसे ज़्यादा सुरक्षित °C', add: 'जोड़ें', remove: 'हटाएँ', suggest: 'सुझाव (अपनी रसोई के हिसाब से बदलें)',
    addDoc: 'दस्तावेज़ जोड़ें', docName: 'दस्तावेज़ (जैसे FSSAI लाइसेंस)', docNo: 'नंबर (वैकल्पिक)', expires: 'समाप्ति की तारीख', report: 'निरीक्षण रिपोर्ट', from: 'से', to: 'तक', show: 'रिपोर्ट दिखाएँ', print: 'प्रिंट करें या PDF सहेजें',
    entries: 'प्रविष्टियाँ', outOf: 'सुरक्षित सीमा से बाहर', loggedBy: 'द्वारा', lang: 'English', empty: 'इस अवधि में कुछ दर्ज नहीं हुआ।', note: 'यह सिर्फ़ रिकॉर्ड रखने के लिए है। यह प्रमाणित नहीं करता कि रेस्टोरेंट FSSAI नियमों का पालन करता है।', no: 'नहीं हुआ' },
}
const SUGGEST: { en: string; hi: string; kind: 'CHECK' | 'TEMP'; min?: string; max?: string }[] = [
  { en: 'Staff washed hands and wore clean aprons', hi: 'स्टाफ ने हाथ धोए और साफ़ एप्रन पहना', kind: 'CHECK' },
  { en: 'Kitchen surfaces and chopping boards cleaned', hi: 'रसोई की सतह और चॉपिंग बोर्ड साफ़ किए', kind: 'CHECK' },
  { en: 'Raw and cooked food stored separately', hi: 'कच्चा और पका खाना अलग रखा', kind: 'CHECK' },
  { en: 'Dustbins emptied and covered', hi: 'कूड़ेदान खाली और ढके हुए', kind: 'CHECK' },
  { en: 'Fridge temperature', hi: 'फ्रिज का तापमान', kind: 'TEMP', min: '0', max: '5' },
  { en: 'Freezer temperature', hi: 'फ्रीज़र का तापमान', kind: 'TEMP', min: '-25', max: '-18' },
]
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`   // the person's own date, not UTC's

/** Insights → Food safety: a daily checklist and temperature log, expiring documents, and a printable inspection report. Record-keeping only. */
export default function CompliancePage({ isBoss }: { isBoss: boolean }) {
  const [lang, setLang] = useState<Lang>('en'); const s = S[lang]
  const [outlet, setOutlet] = useState<string | null>(null); const [d, setD] = useState<Today | null>(null); const [err, setErr] = useState<string | null>(null)
  const load = useCallback((o: string) => api<Today>(`/compliance/today?outletId=${o}`).then(setD).catch((e) => setErr(msg(e))), [])
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { const o = l[0]?.id ?? null; setOutlet(o); if (o) void load(o) }).catch((e) => setErr(msg(e))) }, [load])
  const reload = () => { if (outlet) void load(outlet) }
  if (err && !d) return <section className="panel stack"><h2>{s.title}</h2><div role="alert" className="alert">{err}</div></section>
  if (!d || !outlet) return <p role="status" className="muted">Loading…</p>
  return (
    <div className="workspace-page compliance">
      <div className="row"><h2 style={{ margin: 0, flex: 1 }}>{s.title}</h2><button className="btn" onClick={() => setLang(lang === 'en' ? 'hi' : 'en')}>{s.lang}</button></div>
      <p className="muted">{s.intro}</p>
      {err && <p role="alert" className="alert">{err}</p>}
      <section className="panel stack" aria-label={s.today}>
        <h3 style={{ margin: 0 }}>{s.today} · {d.date}</h3>
        {d.tasks.length === 0 ? <p className="muted">{s.none} {isBoss ? s.noneOwner : ''}</p> :
          <ul className="plain stack">{d.tasks.map((t) => <TaskRow key={t.id} t={t} s={s} isBoss={isBoss} onChange={reload} onError={setErr} />)}</ul>}
      </section>
      <section className="panel stack" aria-label={s.docs}>
        <h3 style={{ margin: 0 }}>{s.docs}</h3>
        {d.documents.length === 0 ? <p className="muted">{s.noDocs}</p> : <ul className="plain stack">{d.documents.map((x) => <DocRow key={x.id} x={x} s={s} isBoss={isBoss} onChange={reload} onError={setErr} />)}</ul>}
      </section>
      {isBoss && <Setup outlet={outlet} s={s} lang={lang} onChange={reload} onError={setErr} />}
      {isBoss && <ReportBox outlet={outlet} s={s} onError={setErr} />}
      <p className="muted">{s.note}</p>
    </div>)
}

function TaskRow({ t, s, isBoss, onChange, onError }: { t: Task; s: typeof S.en; isBoss: boolean; onChange: () => void; onError: (m: string | null) => void }) {
  const [value, setValue] = useState(''); const [note, setNote] = useState(''); const [needNote, setNeedNote] = useState(false); const [busy, setBusy] = useState(false)
  const temp = t.kind === 'TEMP'
  const outside = temp && value !== '' && (Number(value) < Number(t.minTemp) || Number(value) > Number(t.maxTemp))
  async function send(e?: FormEvent) {
    e?.preventDefault(); setBusy(true); onError(null)
    try { await api(`/compliance/tasks/${t.id}/log`, { method: 'POST', body: JSON.stringify({ done: true, value: temp ? value : undefined, note: note.trim() || undefined }) }); setValue(''); setNote(''); setNeedNote(false); onChange() }
    catch (x) { if (x instanceof ApiError && x.code === 'CORRECTIVE_ACTION_REQUIRED') setNeedNote(true); else onError(msg(x)) } finally { setBusy(false) }
  }
  async function remove() { try { await api(`/compliance/tasks/${t.id}`, { method: 'DELETE' }); onChange() } catch (x) { onError(msg(x)) } }
  const l = t.last
  return (
    <li className="stack" style={{ borderBottom: '1px solid rgba(0,0,0,.08)', paddingBottom: 10 }}>
      <div className="row wrap"><strong style={{ flex: 1 }}>{t.name}</strong>
        {l && <span className={l.outOfRange ? 'alert' : 'ok'} role="status">{temp ? `${l.value}°C` : s.done}{l.outOfRange ? ' ⚠' : ' ✓'} · {when(l.at)}{l.by ? ` ${s.loggedBy} ${l.by}` : ''}</span>}</div>
      {temp && <p className="muted" style={{ margin: 0 }}>{s.safe}: {t.minTemp} to {t.maxTemp} °C</p>}
      {l?.note && <p className="muted" style={{ margin: 0 }}>{l.note}</p>}
      <form className="row wrap" onSubmit={(e) => void send(e)}>
        {temp ? <label>{s.temp}<input type="number" step="0.1" inputMode="decimal" value={value} onChange={(e) => setValue(e.target.value)} required /></label> : null}
        {(needNote || outside) && <label style={{ flex: 1 }}>{s.action}<input value={note} onChange={(e) => setNote(e.target.value)} maxLength={500} required /></label>}
        <button className="btn primary" disabled={busy}>{temp ? s.save : s.mark}</button>
        {isBoss && <button type="button" className="btn" onClick={() => void remove()} aria-label={`${s.remove} ${t.name}`}>{s.remove}</button>}
      </form>
      {(needNote || outside) && <p role="alert" className="alert">{s.actionHelp}</p>}
    </li>)
}

function DocRow({ x, s, isBoss, onChange, onError }: { x: Doc; s: typeof S.en; isBoss: boolean; onChange: () => void; onError: (m: string | null) => void }) {
  const label = x.state === 'EXPIRED' ? s.expired : x.state === 'SOON' ? s.soon : s.ok
  async function remove() { try { await api(`/compliance/documents/${x.id}`, { method: 'DELETE' }); onChange() } catch (e) { onError(msg(e)) } }
  return <li className="row wrap"><strong style={{ flex: 1 }}>{x.name}{x.number ? ` · ${x.number}` : ''}</strong>
    <span className={x.state === 'OK' ? 'ok' : 'alert'}>{label} · {x.expiresOn}{x.state !== 'EXPIRED' ? ` · ${x.daysLeft} ${s.days}` : ''}</span>
    {isBoss && <button className="btn" onClick={() => void remove()} aria-label={`${s.remove} ${x.name}`}>{s.remove}</button>}</li>
}

function Setup({ outlet, s, lang, onChange, onError }: { outlet: string; s: typeof S.en; lang: Lang; onChange: () => void; onError: (m: string | null) => void }) {
  const [name, setName] = useState(''); const [kind, setKind] = useState<'CHECK' | 'TEMP'>('CHECK'); const [min, setMin] = useState(''); const [max, setMax] = useState('')
  const [dn, setDn] = useState(''); const [dno, setDno] = useState(''); const [dexp, setDexp] = useState('')
  async function addTask(body: object) { onError(null); try { await api(`/compliance/tasks?outletId=${outlet}`, { method: 'POST', body: JSON.stringify(body) }); onChange(); return true } catch (x) { onError(msg(x)); return false } }
  async function submit(e: FormEvent) { e.preventDefault(); if (await addTask({ name, kind, minTemp: kind === 'TEMP' ? min : undefined, maxTemp: kind === 'TEMP' ? max : undefined })) { setName(''); setMin(''); setMax('') } }
  async function submitDoc(e: FormEvent) {
    e.preventDefault(); onError(null)
    try { await api(`/compliance/documents?outletId=${outlet}`, { method: 'POST', body: JSON.stringify({ name: dn, number: dno || undefined, expiresOn: dexp }) }); setDn(''); setDno(''); setDexp(''); onChange() } catch (x) { onError(msg(x)) }
  }
  return (<>
    <form className="panel stack" onSubmit={(e) => void submit(e)} aria-label={s.addCheck}>
      <h3 style={{ margin: 0 }}>{s.addCheck}</h3>
      <label>{s.name}<input value={name} onChange={(e) => setName(e.target.value)} maxLength={120} required /></label>
      <label>{s.kind}<select value={kind} onChange={(e) => setKind(e.target.value as 'CHECK' | 'TEMP')}><option value="CHECK">{s.tick}</option><option value="TEMP">{s.tempKind}</option></select></label>
      {kind === 'TEMP' && <div className="row wrap"><label>{s.min}<input type="number" step="0.1" value={min} onChange={(e) => setMin(e.target.value)} required /></label><label>{s.max}<input type="number" step="0.1" value={max} onChange={(e) => setMax(e.target.value)} required /></label></div>}
      <button className="btn primary">{s.add}</button>
      <details><summary>{s.suggest}</summary>
        <ul className="plain stack">{SUGGEST.map((g) => <li key={g.en} className="row wrap"><span style={{ flex: 1 }}>{g[lang]}{g.kind === 'TEMP' ? ` (${g.min} to ${g.max} °C)` : ''}</span>
          <button type="button" className="btn" onClick={() => void addTask({ name: g[lang], kind: g.kind, minTemp: g.min, maxTemp: g.max })}>{s.add}</button></li>)}</ul></details>
    </form>
    <form className="panel stack" onSubmit={(e) => void submitDoc(e)} aria-label={s.addDoc}>
      <h3 style={{ margin: 0 }}>{s.addDoc}</h3>
      <label>{s.docName}<input value={dn} onChange={(e) => setDn(e.target.value)} maxLength={120} required /></label>
      <label>{s.docNo}<input value={dno} onChange={(e) => setDno(e.target.value)} maxLength={60} /></label>
      <label>{s.expires}<input type="date" value={dexp} onChange={(e) => setDexp(e.target.value)} required /></label>
      <button className="btn primary">{s.add}</button>
    </form></>)
}

function ReportBox({ outlet, s, onError }: { outlet: string; s: typeof S.en; onError: (m: string | null) => void }) {
  const [from, setFrom] = useState(() => iso(new Date(Date.now() - 29 * 864e5))); const [to, setTo] = useState(() => iso(new Date())); const [r, setR] = useState<Report | null>(null)
  async function show(e: FormEvent) { e.preventDefault(); onError(null); try { setR(await api<Report>(`/compliance/report?outletId=${outlet}&from=${from}&to=${to}`)) } catch (x) { onError(msg(x)) } }
  return (
    <section className="panel stack" aria-label={s.report}>
      <h3 style={{ margin: 0 }}>{s.report}</h3>
      <form className="row wrap no-print" onSubmit={(e) => void show(e)}>
        <label>{s.from}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} required /></label>
        <label>{s.to}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} required /></label>
        <button className="btn primary">{s.show}</button>
        {r && <button type="button" className="btn" onClick={() => window.print()}>{s.print}</button>}
      </form>
      {r && <div aria-label="Report" className="print-invoice">
        <p><strong>{r.from} → {r.to}</strong> · {r.entries} {s.entries} · {r.outOfRange} {s.outOf}</p>
        {r.rows.length === 0 ? <p className="muted">{s.empty}</p> : <table className="table"><thead><tr><th>Date</th><th>Check</th><th>Result</th><th>Note</th><th>{s.loggedBy}</th></tr></thead>
          <tbody>{r.rows.map((x, i) => <tr key={i}><td>{x.date}</td><td>{x.task}</td><td>{x.kind === 'TEMP' ? `${x.value}°C${x.outOfRange ? ' ⚠' : ''}` : x.done ? s.done : s.no}</td><td>{x.note ?? '—'}</td><td>{x.by ?? '—'}</td></tr>)}</tbody></table>}
        {r.documents.length > 0 && <><h4>{s.docs}</h4><ul className="plain">{r.documents.map((x) => <li key={x.id}>{x.name}{x.number ? ` · ${x.number}` : ''} — {x.expiresOn} ({x.state === 'EXPIRED' ? s.expired : x.state === 'SOON' ? s.soon : s.ok})</li>)}</ul></>}
        <p className="muted">{s.note}</p></div>}
    </section>)
}

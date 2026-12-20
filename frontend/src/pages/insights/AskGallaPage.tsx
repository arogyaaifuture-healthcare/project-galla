import { useEffect, useRef, useState } from 'react'
import { api, ApiError } from '../../lib/api'

type Quick = { id: string; label: string }
type Status = { aiReady: boolean; askedToday: number; dailyLimit: number; quick: Quick[] }
type Row = Record<string, unknown>
type Step = { tool: string; title: string; rows: Row[] }
type Answer = { ai: boolean; text: string; steps: Step[]; note?: string | null }
type Recognition = { lang: string; interimResults: boolean; onresult: ((e: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null; onend: (() => void) | null; onerror: (() => void) | null; start: () => void; stop: () => void }

const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
const MONEY = new Set(['amount', 'sales', 'discounts', 'collected'])
const head = (k: string) => k.replace(/([A-Z])/g, ' $1').replace(/^./, (c) => c.toUpperCase())
const LOOK: Record<string, [string, string]> = {
  today: ['📊', 'Aaj ki sale batao'], yesterday: ['🕘', 'Kal ki sale kitni thi?'], week: ['📅', 'Pichhle 7 din ka hisaab'], month: ['🗓️', 'Is mahine ab tak kitna hua?'],
  top_items: ['🏆', 'Sabse zyada kya bika?'], payments: ['💳', 'Cash, UPI ya card?'], discounts: ['🏷️', 'Kitna discount diya?'], voids: ['🚫', 'Kaunse bill cancel hue?'], hours: ['⏰', 'Kaunsa time sabse busy?'],
}
const EXAMPLES = ['Which item sold the most this week?', 'Kal ki sale kitni thi?', 'Who gave the most discounts this month?', 'Which hour is busiest today?']

function speech(): (new () => Recognition) | null {
  const w = window as unknown as { SpeechRecognition?: new () => Recognition; webkitSpeechRecognition?: new () => Recognition }
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null
}

function Table({ step }: { step: Step }) {
  if (step.rows.length === 0) return <p className="muted">{step.title}: nothing found for these dates.</p>
  const cols = Object.keys(step.rows[0])
  return (
    <div style={{ overflowX: 'auto' }}>
      <div className="table-wrap"><table className="table"><caption className="muted">{step.title}</caption>
        <thead><tr>{cols.map((c) => <th key={c}>{head(c)}</th>)}</tr></thead>
        <tbody>{step.rows.map((r, i) => <tr key={i}>{cols.map((c) => <td key={c}>{MONEY.has(c) && String(r[c]).match(/^\d/) ? '₹' + String(r[c]) : String(r[c] ?? '')}</td>)}</tr>)}</tbody></table></div>
    </div>
  )
}

/** Insights → Ask Galla: ready-made questions that always work, and free-text questions (English, Hindi, Hinglish) once AI is switched on. */
export default function AskGallaPage() {
  const [outlet, setOutlet] = useState<string | null>(null)
  const [status, setStatus] = useState<Status | null>(null)
  const [q, setQ] = useState('')
  const [answer, setAnswer] = useState<Answer | null>(null)
  const [busy, setBusy] = useState(false); const [err, setErr] = useState<string | null>(null); const [copied, setCopied] = useState(false)
  const [lang, setLang] = useState<'en-IN' | 'hi-IN'>('en-IN'); const [listening, setListening] = useState(false)
  const rec = useRef<Recognition | null>(null)
  const Voice = speech()

  const loadStatus = (o: string) => api<Status>(`/insights/status?outletId=${o}`).then(setStatus)
  useEffect(() => {
    let live = true
    api<{ id: string }[]>('/outlets').then(async (l) => { const o = l[0]?.id; if (!o || !live) return; setOutlet(o); await loadStatus(o) }).catch((e) => { if (live) setErr(msg(e)) })
    return () => { live = false; rec.current?.stop() }
  }, [])

  const run = async (path: string, init?: RequestInit) => {
    setBusy(true); setErr(null); setAnswer(null); setCopied(false)
    try { setAnswer(await api<Answer>(path, init)); if (outlet) void loadStatus(outlet).catch(() => undefined) } catch (e) { setErr(msg(e)) } finally { setBusy(false) }
  }
  const ask = () => { if (outlet && q.trim()) void run('/insights/ask', { method: 'POST', body: JSON.stringify({ outletId: outlet, question: q.trim() }) }) }
  const listen = () => {
    if (!Voice) return
    if (listening) { rec.current?.stop(); return }
    const r = new Voice(); r.lang = lang; r.interimResults = false
    r.onresult = (e) => { const t = e.results[0]?.[0]?.transcript; if (t) setQ(t) }
    r.onend = () => setListening(false); r.onerror = () => { setListening(false); setErr('The microphone could not be used. You can type the question instead.') }
    rec.current = r; setListening(true); r.start()
  }
  const copy = async () => {
    if (!answer) return
    const lines = [answer.text, ...answer.steps.flatMap((s) => [s.title, ...s.rows.map((r) => Object.values(r).join(' | '))])].join('\n')
    try { await navigator.clipboard.writeText(lines); setCopied(true) } catch { setErr('Copy is not available in this browser.') }
  }

  if (err && !status) return <section className="panel stack"><h2>Ask Galla</h2><div role="alert" className="alert">{err}</div></section>
  if (!status || !outlet) return <p role="status" className="muted">Loading…</p>
  return (
    <div className="stack">
      <section className="panel stack">
        <h2>Ask Galla</h2>
        <p className="muted">Ask about your own sales. Answers come only from your bills and reports, and only totals are shared with the assistant, never customer names, phones or emails.</p>
        <div className="qchips" role="group" aria-label="Quick questions">
          {status.quick.map((k) => { const [e, h] = LOOK[k.id] ?? ['❓', '']; return (
            <button key={k.id} type="button" className="qchip" aria-label={k.label} disabled={busy} onClick={() => void run(`/insights/quick/${k.id}?outletId=${outlet}`)}>
              <span className="qe" aria-hidden="true">{e}</span><span className="qt"><b>{k.label}</b>{h && <small>{h}</small>}</span></button>) })}
        </div>
        {status.aiReady ? (
          <div className="stack">
            <label>Your question<textarea rows={2} maxLength={400} value={q} placeholder={EXAMPLES[0]} onChange={(e) => setQ(e.target.value)} /></label>
            <div className="row" style={{ gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
              <button type="button" className="btn primary" disabled={busy || !q.trim()} onClick={ask}>{busy ? 'Working…' : 'Ask'}</button>
              {Voice && <>
                <label>Speak in <select value={lang} onChange={(e) => setLang(e.target.value as 'en-IN' | 'hi-IN')}><option value="en-IN">English</option><option value="hi-IN">हिन्दी</option></select></label>
                <button type="button" className="btn" onClick={listen} aria-pressed={listening}>{listening ? 'Stop listening' : '🎤 Speak'}</button></>}
              <span className="muted">{status.askedToday} of {status.dailyLimit} questions used in the last 24 hours</span>
            </div>
            <div className="inline" role="group" aria-label="Example questions">{EXAMPLES.map((x) => <button key={x} type="button" className="btn small ghost" onClick={() => setQ(x)}>{x}</button>)}</div>
          </div>
        ) : (
          <p className="muted" role="note">Typing your own question needs the assistant to be switched on for your Galla. The quick questions above work now and use no AI.</p>
        )}
        {err && <div role="alert" className="alert">{err}</div>}
      </section>

      {answer && (
        <section className="panel stack" aria-label="Answer">
          <p style={{ fontSize: '1.05rem' }}>{answer.text}</p>
          {answer.note && <p className="muted">{answer.note}</p>}
          {answer.steps.length > 0 && (
            <details open><summary>How this was worked out</summary>
              <p className="muted">{answer.ai ? 'The assistant picked these reports from your bills. The figures below are exact.' : 'These figures are straight from your bills.'}</p>
              {answer.steps.map((s, i) => <Table key={i} step={s} />)}
            </details>)}
          <div className="row" style={{ gap: 8 }}><button type="button" className="btn small" onClick={() => void copy()}>{copied ? 'Copied' : 'Copy'}</button></div>
        </section>)}
    </div>
  )
}

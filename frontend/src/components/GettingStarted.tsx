import { useEffect, useState } from 'react'
import { api } from '../lib/api'
import './gettingStarted.css'

type Step = { id: string; title: string; help: string; done: boolean; go: string; button: string }
const KEY = 'galla.gettingStarted.hidden'
const hidden = () => { try { return localStorage.getItem(KEY) === '1' } catch { return false } }
const iso = (d: Date) => { const p = (n: number) => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}` }

/** A short "what next" list for a new restaurant. Every tick comes from what is really saved. It disappears once everything is done, or when the owner hides it. */
export default function GettingStarted({ onGo }: { onGo?: (page: string) => void }) {
  const [steps, setSteps] = useState<Step[] | null>(null); const [off, setOff] = useState(hidden)
  useEffect(() => {
    if (off) return
    let live = true
    ;(async () => {
      const outlets = await api<{ id: string }[]>('/outlets'); const o = outlets[0]?.id; if (!o) return
      const today = new Date(); const back = new Date(); back.setDate(back.getDate() - 60)
      const [items, tax, tables, users, orders] = await Promise.all([
        api<unknown[]>(`/menu/items?outletId=${o}`), api<unknown[]>('/tax-profiles'), api<unknown[]>(`/floor/tables?outletId=${o}`), api<unknown[]>('/users'),
        api<unknown[]>(`/reports/orders?outletId=${o}&from=${iso(back)}&to=${iso(today)}`)])
      if (!live) return
      setSteps([
        { id: 'menu', title: 'Add your menu', help: 'Type your dishes in, import a sheet, or read a photo of your printed menu.', done: items.length > 0, go: 'menu', button: 'Open Menu' },
        { id: 'tax', title: 'Set your tax', help: 'Open the Tax tab below and add the GST profile your bills should use.', done: tax.length > 0, go: 'setup', button: 'Stay on Setup' },
        { id: 'tables', title: 'Add your tables', help: 'Open the Floor tab below. Only needed if you serve at tables; takeaway-only restaurants can skip this.', done: tables.length > 0, go: 'setup', button: 'Stay on Setup' },
        { id: 'staff', title: 'Add your staff', help: 'Give cashiers, captains and the kitchen their own sign-in.', done: users.length > 1, go: 'staff', button: 'Open Staff' },
        { id: 'order', title: 'Take your first order', help: 'Try a test order and see the bill.', done: orders.length > 0, go: 'pos', button: 'Open Tables' }])
    })().catch(() => undefined)
    return () => { live = false }
  }, [off])
  if (off || !steps || steps.every((s) => s.done)) return null
  const done = steps.filter((s) => s.done).length
  const hide = () => { try { localStorage.setItem(KEY, '1') } catch { /* it will show again next visit */ } setOff(true) }
  return (
    <section className="gs" aria-label="Getting started">
      <div className="gs-head"><div><strong>Getting started</strong><span className="muted"> · {done} of {steps.length} done</span></div><button className="btn" onClick={hide}>Hide</button></div>
      <progress max={steps.length} value={done} aria-label="Progress" />
      <ol className="gs-list">{steps.map((s) => (
        <li key={s.id} className={s.done ? 'done' : ''}>
          <span className="gs-tick" aria-hidden="true">{s.done ? '✓' : '○'}</span>
          <div><strong>{s.title}</strong><span className="sr-only">{s.done ? ' (done)' : ' (to do)'}</span><p className="muted">{s.help}</p></div>
          {!s.done && s.id !== 'tax' && s.id !== 'tables' && onGo && <button className="btn primary" onClick={() => onGo(s.go)}>{s.button}</button>}
        </li>))}</ol>
    </section>)
}

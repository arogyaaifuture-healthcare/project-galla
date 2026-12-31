import { rupees } from '../../lib/format'
import type { TipStaff } from './BillPanel'

/** The guest's tip: quick 5/10/15% buttons on the amount being paid, or any amount. A tip is for staff, outside the bill and never taxed. */
export default function TipBox({ base, tip, onTip, staff, onStaff, staffList }: { base: string; tip: string; onTip: (v: string) => void; staff: string; onStaff: (v: string) => void; staffList: TipStaff[] }) {
  const pct = (p: number) => String(Math.round((Number(base || 0) * p) / 100))
  const valid = tip === '' || /^\d{1,10}(\.\d{1,2})?$/.test(tip)
  return (
    <fieldset className="stack tipbox" aria-label="Tip">
      <legend>Tip (optional)</legend>
      <div className="row wrap">
        <button type="button" className={tip === '' ? 'btn on' : 'btn'} aria-pressed={tip === ''} onClick={() => onTip('')}>No tip</button>
        {[5, 10, 15].map((p) => <button key={p} type="button" className={tip === pct(p) ? 'btn on' : 'btn'} aria-pressed={tip === pct(p)} onClick={() => onTip(pct(p))}>{p}% · {rupees(pct(p))}</button>)}
        <label>Other amount<input value={tip} onChange={(e) => onTip(e.target.value.trim())} inputMode="decimal" aria-invalid={!valid} /></label>
      </div>
      {!valid && <p role="alert" className="alert">Tip must be an amount with at most 2 decimals.</p>}
      {tip !== '' && valid && Number(tip) > 0 && staffList.length > 0 && (
        <label>Who gets it? (optional)<select value={staff} onChange={(e) => onStaff(e.target.value)}><option value="">Share among staff</option>{staffList.map((s) => <option key={s.id} value={s.id}>{s.name} · {s.role.toLowerCase()}</option>)}</select></label>)}
      <p className="muted">A tip goes to staff. It is not part of the bill and has no tax.</p>
    </fieldset>
  )
}

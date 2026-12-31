import { rupees } from '../../lib/format'
import type { TipStaff } from './BillPanel'
import { IcGift, IcPeople, IcInfo } from './PayIcons'

/** The guest's tip: quick 5/10/15% buttons on the amount being paid, or any amount. A tip is for staff, outside the bill and never taxed. */
export default function TipBox({ base, tip, onTip, staff, onStaff, staffList }: { base: string; tip: string; onTip: (v: string) => void; staff: string; onStaff: (v: string) => void; staffList: TipStaff[] }) {
  const pct = (p: number) => String(Math.round((Number(base || 0) * p) / 100))
  const valid = tip === '' || /^\d{1,10}(\.\d{1,2})?$/.test(tip)
  return (
    <fieldset className="stack tipbox" aria-label="Tip">
      <legend><span className="pay-h-ico o" aria-hidden="true"><IcGift size={20} /></span>Tip (optional)</legend>
      <div className="tip-chips">
        <button type="button" className={tip === '' ? 'btn on' : 'btn'} aria-pressed={tip === ''} onClick={() => onTip('')}>No tip</button>
        {[5, 10, 15].map((p) => <button key={p} type="button" aria-label={`${p}% · ${rupees(pct(p))}`} className={tip === pct(p) ? 'btn on' : 'btn'} aria-pressed={tip === pct(p)} onClick={() => onTip(pct(p))}><span>{p}%</span><span className="tip-dot"> · </span><span>{rupees(pct(p))}</span></button>)}
        <label className="tip-other">Other amount<input value={tip} onChange={(e) => onTip(e.target.value.trim())} inputMode="decimal" placeholder="Enter amount" aria-invalid={!valid} /></label>
      </div>
      {!valid && <p role="alert" className="alert">Tip must be an amount with at most 2 decimals.</p>}
      {staffList.length > 0 && (
        <div className="tip-who"><h5><span className="pay-h-ico o" aria-hidden="true"><IcPeople size={20} /></span>Who gets it? <span>(optional)</span></h5>
          <label className="sr-only-label">Who gets it? (optional)<select value={staff} disabled={!(tip !== '' && valid && Number(tip) > 0)} onChange={(e) => onStaff(e.target.value)}><option value="">Share among staff</option>{staffList.map((s) => <option key={s.id} value={s.id}>{s.name} · {s.role.toLowerCase()}</option>)}</select></label></div>)}
      <p className="muted tip-info"><span aria-hidden="true"><IcInfo size={22} /></span>A tip goes to staff. It is not part of the bill and has no tax.</p>
    </fieldset>
  )
}

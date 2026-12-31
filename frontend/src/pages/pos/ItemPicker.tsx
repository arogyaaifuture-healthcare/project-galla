import { useMemo, useState } from 'react'
import { rupees } from '../../lib/format'
import type { Group, PosItem } from './types'

/** Variant + modifier chooser. Mirrors the server's rules (a variant when the item has any, min/max per group) so errors show before sending. */
export default function ItemPicker({ item, groups, onAdd, onCancel }: { item: PosItem; groups: Group[]; onAdd: (v: { variantId?: string; modifierIds: string[]; quantity: string; notes?: string }) => void; onCancel: () => void }) {
  const [variant, setVariant] = useState<string | undefined>(item.variants.length === 1 ? item.variants[0].id : undefined)
  const [mods, setMods] = useState<Set<string>>(new Set()); const [qty, setQty] = useState('1'); const [notes, setNotes] = useState('')
  const mine = groups.filter((g) => item.groupIds.includes(g.id))
  const problem = useMemo(() => {
    if (item.variants.length > 0 && !variant) return 'Choose a size'
    for (const g of mine) { const n = g.modifiers.filter((m) => mods.has(m.id)).length; if (n < g.minSelect) return `Choose at least ${g.minSelect} in ${g.name}`; if (n > g.maxSelect) return `Choose at most ${g.maxSelect} in ${g.name}` }
    if (!/^\d{1,4}(\.\d{1,3})?$/.test(qty) || Number(qty) <= 0) return 'Enter a quantity'
    return null
  }, [item, variant, mine, mods, qty])
  const unit = Number(item.variants.find((v) => v.id === variant)?.price ?? item.basePrice) + mine.flatMap((g) => g.modifiers).filter((m) => mods.has(m.id)).reduce((a, m) => a + Number(m.price), 0)
  const toggle = (g: Group, id: string) => setMods((s) => { const n = new Set(s); if (n.has(id)) n.delete(id); else { if (g.maxSelect === 1) g.modifiers.forEach((m) => n.delete(m.id)); n.add(id) } return n })
  return (
    <div className="modal" role="dialog" aria-modal="true" aria-labelledby="pick-title">
      <div className="panel stack">
        <h3 id="pick-title">{item.name}</h3>
        {item.variants.length > 0 && <fieldset className="stack"><legend>Size</legend>{item.variants.map((v) => <label key={v.id} className={'row size-option' + (variant === v.id ? ' on' : '')}><input type="radio" name="variant" checked={variant === v.id} onChange={() => setVariant(v.id)} /><strong>{v.name}</strong><span className="grow" />{rupees(v.price)}</label>)}</fieldset>}
        {mine.map((g) => <fieldset key={g.id} className="stack"><legend>{g.name}{g.minSelect > 0 ? ' (required)' : ''}</legend>
          {g.modifiers.filter((m) => m.active).map((m) => <label key={m.id} className="row"><input type={g.maxSelect === 1 ? 'radio' : 'checkbox'} name={g.id} checked={mods.has(m.id)} onChange={() => toggle(g, m.id)} />{m.name}<span className="grow" />{Number(m.price) > 0 ? '+' + rupees(m.price) : ''}</label>)}</fieldset>)}
        <div className="row wrap"><label>Quantity<input value={qty} onChange={(e) => setQty(e.target.value)} inputMode="decimal" /></label><label>Note for the kitchen<input value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={200} /></label></div>
        {problem && <p className="muted" role="status">{problem}</p>}
        <div className="row"><button className="btn primary" disabled={!!problem} onClick={() => onAdd({ variantId: variant, modifierIds: [...mods], quantity: qty, notes: notes || undefined })}>Add · {rupees((unit * (Number(qty) || 0)).toFixed(2))}</button><button className="btn" onClick={onCancel}>Cancel</button></div>
      </div>
    </div>
  )
}

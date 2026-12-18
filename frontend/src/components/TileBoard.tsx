import { Children, isValidElement, useCallback, useEffect, useMemo, useRef, useState, type ReactElement, type ReactNode } from 'react'
import { applyOrder, moveBy, moveNear, sameOrder } from '../lib/tileOrder'
import './tileboard.css'

export type TileProps = { id: string; title: string; wide?: boolean; children?: ReactNode }
/** A marker: TileBoard reads its props. A tile whose content is `false`/`null` (for example a card the role may not see) is left out. */
export function Tile(_props: TileProps): ReactNode { return null }

const read = (key: string): string[] | null => { try { const v = JSON.parse(localStorage.getItem(key) ?? 'null'); return Array.isArray(v) ? v.filter((x) => typeof x === 'string') : null } catch { return null } }
const write = (key: string, v: string[] | null) => { try { if (v) localStorage.setItem(key, JSON.stringify(v)); else localStorage.removeItem(key) } catch { /* the layout just is not remembered */ } }

/**
 * A responsive board of cards the user can rearrange: drag the grip bar (mouse, finger or pen) or use the up/down buttons / arrow keys.
 * The order is remembered on this device. Cards wrap to the width of the screen, so nothing overflows on a phone.
 */
export function TileBoard({ storageKey, defaultOrder, className, children }: { storageKey: string; defaultOrder: string[]; className?: string; children: ReactNode }) {
  const tiles = useMemo(() => Children.toArray(children).filter((c): c is ReactElement<TileProps> => isValidElement(c) && typeof (c.props as TileProps).id === 'string' && !!(c.props as TileProps).children), [children])
  const present = tiles.map((t) => t.props.id)
  const [saved, setSaved] = useState<string[] | null>(() => read(storageKey))
  const order = useMemo(() => applyOrder(present, saved, defaultOrder), [present.join('|'), saved, defaultOrder]) // eslint-disable-line react-hooks/exhaustive-deps
  const [dragging, setDragging] = useState<string | null>(null)
  const [live, setLive] = useState('')
  const orderRef = useRef(order); orderRef.current = order
  const boardRef = useRef<HTMLDivElement>(null)
  const lastSwap = useRef<string | null>(null)   // the card just swapped with: ignore it until the pointer has left it, or a tall card swaps straight back

  const commit = useCallback((next: string[]) => { setSaved(next); write(storageKey, next) }, [storageKey])
  const byId = new Map(tiles.map((t) => [t.props.id, t]))
  const isDefault = sameOrder(order, applyOrder(present, null, defaultOrder))

  const move = (id: string, delta: -1 | 1) => {
    const next = moveBy(order, id, delta); if (next === order) return
    commit(next); setLive(`${byId.get(id)?.props.title} moved to position ${next.indexOf(id) + 1} of ${next.length}`)
    requestAnimationFrame(() => boardRef.current?.querySelector<HTMLElement>(`[data-tile-id="${id}"] .dash-grip-handle`)?.focus())
  }

  const startDrag = (e: React.PointerEvent, id: string) => {
    if (e.button !== undefined && e.button > 0) return
    e.preventDefault(); lastSwap.current = null; setDragging(id)
  }
  const dragMove = (e: { clientX: number; clientY: number }) => {
    if (!dragging) return
    const box = boardRef.current?.getBoundingClientRect()   // carry the page along when the pointer nears the top or bottom edge
    if (box && boardRef.current) { if (e.clientY < box.top + 48) boardRef.current.scrollBy(0, -16); else if (e.clientY > box.bottom - 48) boardRef.current.scrollBy(0, 16) }
    const hit = document.elementsFromPoint(e.clientX, e.clientY).map((n) => n.closest<HTMLElement>('[data-tile-id]')).find((n) => n && n.dataset.tileId !== dragging)
    if (!hit || !boardRef.current?.contains(hit)) { lastSwap.current = null; return }
    if (hit.dataset.tileId === lastSwap.current) return
    lastSwap.current = null
    const r = hit.getBoundingClientRect(); const target = hit.dataset.tileId as string
    const cur = orderRef.current; const forward = cur.indexOf(dragging) < cur.indexOf(target)
    const mine = boardRef.current.querySelector<HTMLElement>(`[data-tile-id="${dragging}"]`)?.getBoundingClientRect()
    const sameRow = !!mine && Math.abs(mine.top - r.top) < 12
    // Swap once the pointer is a little way into the card it is crossing (at most 90px / 140px in, so tall cards do not need a long drag),
    // in the direction it is travelling, so the cards do not flicker back and forth.
    const dy = Math.min(r.height / 2, 90), dx = Math.min(r.width / 2, 140)
    const crossed = forward ? (sameRow ? e.clientX > r.left + dx : e.clientY > r.top + dy) : (sameRow ? e.clientX < r.right - dx : e.clientY < r.bottom - dy)
    if (!crossed) return
    const next = moveNear(cur, dragging, target, forward)
    if (!sameOrder(next, orderRef.current)) { lastSwap.current = target; setSaved(next) }
  }
  const endDrag = () => { if (dragging) { write(storageKey, orderRef.current); setLive(`${byId.get(dragging)?.props.title} moved to position ${orderRef.current.indexOf(dragging) + 1} of ${orderRef.current.length}`); setDragging(null) } }
  // While dragging, listen on the window: the card's element is moved in the page as the order changes, which would drop capture on the handle.
  const moveRef = useRef(dragMove); moveRef.current = dragMove
  const endRef = useRef(endDrag); endRef.current = endDrag
  useEffect(() => {
    if (!dragging) return
    const m = (ev: PointerEvent) => moveRef.current(ev); const u = () => endRef.current()
    window.addEventListener('pointermove', m); window.addEventListener('pointerup', u); window.addEventListener('pointercancel', u)
    return () => { window.removeEventListener('pointermove', m); window.removeEventListener('pointerup', u); window.removeEventListener('pointercancel', u) }
  }, [dragging])
  useEffect(() => { if (!dragging) return; const f = (ev: KeyboardEvent) => { if (ev.key === 'Escape') setDragging(null) }; window.addEventListener('keydown', f); return () => window.removeEventListener('keydown', f) }, [dragging])

  return (
    <div className={'dash-board ' + (className ?? '')} ref={boardRef}>
      <div className="dash-toolbar">
        <span className="muted">Drag a card by its grip bar, or use the arrows, to put what matters first.</span>
        {!isDefault && <button type="button" className="btn small" onClick={() => { setSaved(null); write(storageKey, null); setLive('Layout reset') }}>Reset layout</button>}
      </div>
      <p className="sr-only" role="status" aria-live="polite">{live}</p>
      {order.map((id, i) => {
        const t = byId.get(id); if (!t) return null
        return (
          <div key={id} data-tile-id={id} className={'dash-tile' + (t.props.wide ? ' wide' : '') + (dragging === id ? ' dragging' : '')}>
            <div className="dash-grip">
              <button type="button" className="dash-grip-handle" aria-label={`Move ${t.props.title}. Drag, or use the up and down arrow keys.`} title="Drag to move"
                onPointerDown={(e) => startDrag(e, id)}
                onKeyDown={(e) => { if (e.key === 'ArrowUp' || e.key === 'ArrowLeft') { e.preventDefault(); move(id, -1) } else if (e.key === 'ArrowDown' || e.key === 'ArrowRight') { e.preventDefault(); move(id, 1) } }}>
                <span aria-hidden="true">⠿</span> <span className="dash-grip-title">{t.props.title}</span>
              </button>
              <span className="dash-grip-arrows">
                <button type="button" className="dash-arrow" aria-label={`Move ${t.props.title} up`} disabled={i === 0} onClick={() => move(id, -1)}>↑</button>
                <button type="button" className="dash-arrow" aria-label={`Move ${t.props.title} down`} disabled={i === order.length - 1} onClick={() => move(id, 1)}>↓</button>
              </span>
            </div>
            {t.props.children}
          </div>
        )
      })}
    </div>
  )
}

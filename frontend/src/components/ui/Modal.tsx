import { useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { Button } from './Button'

const FOCUSABLE = 'a[href],button:not([aria-disabled=true]),input:not([disabled]),select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])'

/** Traps Tab inside `box`, focuses the first field (or first control) on open, restores focus to the trigger on close. */
function useDialogFocus(box: React.RefObject<HTMLElement | null>) {
  useEffect(() => {
    const trigger = document.activeElement as HTMLElement | null
    const el = box.current
    const first = el?.querySelector<HTMLElement>('input:not([disabled]),select,textarea') ?? el?.querySelector<HTMLElement>(FOCUSABLE)
    first?.focus()
    return () => { trigger?.focus?.() }
  }, [box])
  return (e: React.KeyboardEvent) => {
    if (e.key !== 'Tab' || !box.current) return
    const items = [...box.current.querySelectorAll<HTMLElement>(FOCUSABLE)]
    if (!items.length) return
    const a = items[0], z = items[items.length - 1]
    if (e.shiftKey && document.activeElement === a) { e.preventDefault(); z.focus() }
    else if (!e.shiftKey && document.activeElement === z) { e.preventDefault(); a.focus() }
  }
}

export type ModalProps = { title: string; size?: 'sm' | 'md' | 'lg'; onClose: () => void; dirty?: boolean; isForm?: boolean; children: ReactNode }

export function Modal({ title, size = 'md', onClose, dirty = false, isForm = false, children }: ModalProps) {
  const box = useRef<HTMLDivElement>(null)
  const onKey = useDialogFocus(box)
  const [asking, setAsking] = useState(false)
  const first = useRef(true)
  useEffect(() => { // keep focus inside the dialog when the discard prompt opens or closes (the focused button unmounts)
    if (first.current) { first.current = false; return }
    box.current?.querySelector<HTMLElement>(asking ? 'button' : 'input:not([disabled]),select,textarea,button')?.focus()
  }, [asking])
  const attemptClose = () => { if (dirty) setAsking(true); else onClose() }
  return (
    <div className="ui-overlay" onMouseDown={(e) => { if (e.target === e.currentTarget && !isForm) attemptClose() }}>
      <div ref={box} role="dialog" aria-modal="true" aria-label={title} className={`ui-modal ${size}`}
        onKeyDown={(e) => { if (e.key === 'Escape') { e.stopPropagation(); attemptClose() } else onKey(e) }}>
        <h2 style={{ margin: 0 }}>{title}</h2>
        {asking ? (
          <div role="alertdialog" aria-label="Discard changes?" className="ui-state">
            <p>Discard changes?</p>
            <div className="inline"><Button variant="secondary" onClick={() => setAsking(false)}>Keep editing</Button><Button variant="danger" onClick={onClose}>Discard</Button></div>
          </div>
        ) : children}
      </div>
    </div>
  )
}

export function Drawer({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const box = useRef<HTMLDivElement>(null)
  const onKey = useDialogFocus(box)
  return (
    <div className="ui-drawer-wrap" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose() }}>
      <aside ref={box} role="dialog" aria-modal="true" aria-label={title} className="ui-drawer" onKeyDown={(e) => { if (e.key === 'Escape') onClose(); else onKey(e) }}>
        <div className="bar"><h2 style={{ margin: 0 }}>{title}</h2><Button variant="ghost" size="sm" aria-label="Close" onClick={onClose}>✕</Button></div>
        {children}
      </aside>
    </div>
  )
}

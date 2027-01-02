import './delivery.css'
import { useEffect, type ReactNode } from 'react'
import { createPortal } from 'react-dom'

/** A simple pop-up: closes with the X, the Escape key or a click on the dark background. It is drawn straight into the page body so the top menu can never cover it. */
export default function Overlay({ title, onClose, wide, children }: { title: string; onClose: () => void; wide?: boolean; children: ReactNode }) {
  useEffect(() => { const k = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose() }; document.addEventListener('keydown', k); return () => document.removeEventListener('keydown', k) }, [onClose])
  return createPortal(
    <div className="dl-overlay" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose() }}>
      <div className={'dl-dialog' + (wide ? ' wide' : '')} role="dialog" aria-modal="true" aria-label={title}>
        <div className="dl-dialog-head"><h3>{title}</h3><button type="button" className="dl-x" aria-label={`Close ${title}`} onClick={onClose}>✕</button></div>
        <div className="dl-dialog-body">{children}</div>
      </div>
    </div>, document.body)
}

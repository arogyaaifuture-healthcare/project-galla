import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'

type Kind = 'success' | 'info' | 'error'
export type ToastItem = { id: number; kind: Kind; message: string; action?: { label: string; run: () => void } }
export const DURATION: Record<Kind, number> = { success: 4000, info: 5000, error: 8000 }
export const MAX_TOASTS = 3
const ICON: Record<Kind, string> = { success: '✓', info: 'ℹ', error: '⚠' }

type Api = { show: (kind: Kind, message: string, action?: ToastItem['action']) => void }
const Ctx = createContext<Api>({ show: () => {} })
export const useToast = () => useContext(Ctx)

function Item({ t, onDone }: { t: ToastItem; onDone: () => void }) {
  const [hover, setHover] = useState(false)
  const done = useRef(onDone)
  useEffect(() => { done.current = onDone })
  useEffect(() => {
    if (hover) return // errors (and all toasts) pause while hovered
    const h = setTimeout(() => done.current(), DURATION[t.kind])
    return () => clearTimeout(h)
  }, [hover, t.kind])
  return (
    <div className={`ui-toast ${t.kind}`} role={t.kind === 'error' ? 'alert' : 'status'} onMouseEnter={() => setHover(true)} onMouseLeave={() => setHover(false)}>
      <span><span aria-hidden="true">{ICON[t.kind]}</span> {t.message}</span>
      {t.action && <button className="link" onClick={() => { t.action!.run(); onDone() }}>{t.action.label}</button>}
    </div>
  )
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([])
  const seq = useRef(0)
  const show = useCallback<Api['show']>((kind, message, action) => {
    setItems((cur) => [...cur, { id: ++seq.current, kind, message, action }].slice(-MAX_TOASTS))
  }, [])
  return (
    <Ctx.Provider value={{ show }}>
      {children}
      <div className="ui-toasts" aria-live="polite">{items.map((t) => <Item key={t.id} t={t} onDone={() => setItems((c) => c.filter((x) => x.id !== t.id))} />)}</div>
    </Ctx.Provider>
  )
}

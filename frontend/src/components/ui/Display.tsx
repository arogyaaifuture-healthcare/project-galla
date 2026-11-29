import type { ReactNode } from 'react'
import { Button } from './Button'

export type Tone = 'success' | 'warning' | 'danger' | 'info' | 'neutral'
const ICON: Record<Tone, string> = { success: '✓', warning: '!', danger: '✕', info: 'ℹ', neutral: '•' }

/** Status chip: soft background, *-text colour AND an icon, so colour is never the only signal. */
export function Badge({ tone = 'neutral', children }: { tone?: Tone; children: ReactNode }) {
  return <span className={`ui-badge ${tone}`}><span aria-hidden="true">{ICON[tone]}</span>{children}</span>
}

export function Skeleton({ width = '100%', height = 16 }: { width?: number | string; height?: number | string }) {
  return <div className="ui-skel" aria-hidden="true" style={{ width, height }} />
}

export function EmptyState({ message, actionLabel, onAction }: { message: string; actionLabel?: string; onAction?: () => void }) {
  return <div className="ui-state"><span aria-hidden="true" style={{ fontSize: '2rem' }}>🍽</span><p style={{ margin: 0 }}>{message}</p>{actionLabel && <Button onClick={onAction}>{actionLabel}</Button>}</div>
}

export function ErrorState({ message, traceId, onRetry }: { message: string; traceId?: string; onRetry?: () => void }) {
  return (
    <div className="ui-state" role="alert">
      <p style={{ margin: 0 }}>{message}</p>
      <div className="inline">
        {onRetry && <Button onClick={onRetry}>Retry</Button>}
        {traceId && <Button variant="secondary" onClick={() => void navigator.clipboard?.writeText(traceId)}>Copy error ID</Button>}
      </div>
    </div>
  )
}

export function Banner({ tone = 'info', children }: { tone?: 'info' | 'warning' | 'danger'; children: ReactNode }) {
  return <div className={`ui-banner ${tone}`} role={tone === 'danger' ? 'alert' : 'status'}><span aria-hidden="true">{ICON[tone]}</span><div>{children}</div></div>
}

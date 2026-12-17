import { pollEvery } from '../lib/poll'
import { useEffect, useState } from 'react'
import { api } from '../lib/api'

/** Tells owner, manager and cashier at once, on every screen, that the business day is closed and new orders and bills are blocked. Silent when the day is open or the check fails. */
export default function DayClosedBanner({ page, canReopen, goDayClose }: { page: string; canReopen: boolean; goDayClose: () => void }) {
  const [date, setDate] = useState<string | null>(null)
  useEffect(() => {
    let alive = true
    const check = async () => {
      try {
        const outlets = await api<{ id: string }[]>('/outlets'); if (!outlets[0]) return
        const c = await api<{ status: string; businessDate: string }>('/day-closing/current?outletId=' + outlets[0].id)
        if (alive) setDate(c.status === 'CLOSED' ? c.businessDate : null)
      } catch { /* a failed check must never get in the way of work */ }
    }
    void check()
    const stop = pollEvery(() => void check(), 60_000)
    return () => { alive = false; stop() }
  }, [page])
  if (!date) return null
  return <div role="status" className="banner warn">The business day {date} is closed, so new orders and bills are blocked. {canReopen ? <button className="link" onClick={goDayClose}>Open Day close</button> : 'Ask the owner to reopen the day.'}</div>
}

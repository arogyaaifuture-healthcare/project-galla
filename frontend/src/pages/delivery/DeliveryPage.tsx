import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import BoardTab from './BoardTab'

/** Delivery: the deliveries on now (with pop-ups for details, status, tracking, riders and delivery charges). */
export default function DeliveryPage({ boss, isOwner }: { boss: boolean; isOwner: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null); const [error, setError] = useState<string | null>(null)
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) setOutlet(l[0].id) }).catch((e) => setError(e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')) }, [])
  return (
    <div className="workspace-page">
      {error && <div role="alert" className="alert">{error}</div>}
      {outlet && <BoardTab outletId={outlet} canOverride={boss} boss={boss} isOwner={isOwner} />}
    </div>
  )
}

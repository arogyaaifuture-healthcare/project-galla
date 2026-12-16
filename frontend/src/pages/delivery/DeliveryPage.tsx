import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import BoardTab from './BoardTab'
import ChargesTab from './ChargesTab'
import RidersTab from './RidersTab'

type Tab = 'board' | 'riders' | 'charges'

/** Delivery: the board of deliveries on now, riders, and the delivery charge rules. */
export default function DeliveryPage({ boss, isOwner }: { boss: boolean; isOwner: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null); const [tab, setTab] = useState<Tab>('board'); const [error, setError] = useState<string | null>(null)
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) setOutlet(l[0].id) }).catch((e) => setError(e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')) }, [])
  return (
    <div className="workspace-page">
      <h2>Delivery</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      <div className="seg" role="tablist" aria-label="Delivery sections">
        {([['board', 'Board'], ...(boss ? [['riders', 'Riders'], ['charges', 'Delivery charges']] : [])] as [Tab, string][]).map(([id, label]) => <button key={id} type="button" role="tab" aria-selected={tab === id} className={tab === id ? 'on' : ''} onClick={() => setTab(id)}>{label}</button>)}
      </div>
      {outlet && tab === 'board' && <BoardTab outletId={outlet} canOverride={boss} />}
      {outlet && tab === 'riders' && boss && <RidersTab outletId={outlet} />}
      {outlet && tab === 'charges' && boss && <ChargesTab outletId={outlet} canEdit={isOwner} />}
    </div>
  )
}

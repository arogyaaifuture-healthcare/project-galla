import { useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import CustomersTab from './CustomersTab'
import ReservationsTab from './ReservationsTab'
import LoyaltyTab from './LoyaltyTab'
import WinBackTab from './WinBackTab'

type Tab = 'customers' | 'reservations' | 'loyalty' | 'winback'

/** Guests: customers and what they owe, table reservations, and the loyalty points programme. */
export default function GuestsPage({ canManage }: { canManage: boolean }) {
  const [outlet, setOutlet] = useState<string | null>(null); const [tab, setTab] = useState<Tab>('customers'); const [error, setError] = useState<string | null>(null)
  useEffect(() => { api<{ id: string }[]>('/outlets').then((l) => { if (l[0]) setOutlet(l[0].id) }).catch((e) => setError(e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')) }, [])
  return (
    <div className="workspace-page">
      <h2>Guests</h2>
      {error && <div role="alert" className="alert">{error}</div>}
      <div className="seg" role="tablist" aria-label="Guests sections">
        {([['customers', 'Customers'], ['reservations', 'Reservations'], ['loyalty', 'Loyalty points'], ...(canManage ? [['winback', 'Win back'] as const] : [])] as const).map(([id, label]) => <button key={id} type="button" role="tab" aria-selected={tab === id} className={tab === id ? 'on' : ''} onClick={() => setTab(id)}>{label}</button>)}
      </div>
      {outlet && tab === 'customers' && <CustomersTab outletId={outlet} canManage={canManage} />}
      {outlet && tab === 'reservations' && <ReservationsTab outletId={outlet} />}
      {tab === 'winback' && canManage && <WinBackTab />}
      {tab === 'loyalty' && <LoyaltyTab canEdit={canManage} />}
    </div>
  )
}

import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import InboxTab from './InboxTab'
import MappingTab from './MappingTab'
import ReconciliationTab from './ReconciliationTab'
import StoresTab from './StoresTab'
import OwnLinkTab from './OwnLinkTab'
import './online.css'

type Tab = 'inbox' | 'own' | 'mapping' | 'reconciliation' | 'stores'

/** Online orders (Zomato, Swiggy and other platforms): the inbox for everyone who takes orders; mapping and stores for owners and managers. */
export default function OnlineOrdersPage({ canManage, canAct }: { canManage: boolean; canAct: boolean }) {
  const [tab, setTab] = useState<Tab>('inbox')
  // How many orders from the restaurant's own link are waiting, so the person at the counter notices them from any tab.
  const [ownWaiting, setOwnWaiting] = useState(0)
  useEffect(() => {
    if (!canAct) return
    let live = true; let outlet: string | null = null
    const poll = async () => {
      try {
        if (!outlet) { const l = await api<{ id: string }[]>('/outlets'); outlet = Array.isArray(l) && l[0] ? l[0].id : null }
        if (!outlet) return
        const o = await api<unknown[]>(`/own-orders?outletId=${outlet}`)
        if (live && Array.isArray(o)) setOwnWaiting(o.length)
      } catch { /* the badge is a convenience; the tab itself shows any error */ }
    }
    void poll(); const t = setInterval(() => void poll(), 15000)
    return () => { live = false; clearInterval(t) }
  }, [canAct])
  const tabs: { id: Tab; label: string }[] = [{ id: 'inbox', label: 'Inbox' }, { id: 'own', label: 'Your own link' }, ...(canManage ? [{ id: 'mapping' as const, label: 'Item mapping' }, { id: 'reconciliation' as const, label: 'Reconciliation' }, { id: 'stores' as const, label: 'Platform stores' }] : [])]
  return (
    <div className="workspace-page online-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">🛵</span>
        <div><p className="workspace-eyebrow">ZOMATO · SWIGGY · OTHERS</p><h2>Online orders</h2><p>Orders from delivery platforms arrive in the Inbox. Orders from your own link arrive under “Your own link” and show a count here. Accept them to send them to the kitchen.</p></div></header>
      <nav className="online-tabs" aria-label="Online orders sections">
        {tabs.map((t) => <button key={t.id} className={tab === t.id ? 'on' : ''} aria-current={tab === t.id ? 'page' : undefined} onClick={() => setTab(t.id)}>{t.label}{t.id === 'own' && ownWaiting > 0 && <span className="online-count" aria-label={`${ownWaiting} waiting`}>{ownWaiting}</span>}</button>)}
      </nav>
      {tab === 'inbox' && ownWaiting > 0 && <div role="status" className="online-note">{ownWaiting} order{ownWaiting === 1 ? ' is' : 's are'} waiting from your own link. <button type="button" className="link" onClick={() => setTab('own')}>Open them</button></div>}
      {tab === 'inbox' && <InboxTab canAct={canAct} canManage={canManage} goMapping={() => setTab('mapping')} />}
      {tab === 'own' && <OwnLinkTab canAct={canAct} canManage={canManage} />}
      {tab === 'mapping' && canManage && <MappingTab />}
      {tab === 'reconciliation' && canManage && <ReconciliationTab />}
      {tab === 'stores' && canManage && <StoresTab />}
    </div>
  )
}

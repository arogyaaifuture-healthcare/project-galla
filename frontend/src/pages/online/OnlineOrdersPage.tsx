import { useState } from 'react'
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
  const tabs: { id: Tab; label: string }[] = [{ id: 'inbox', label: 'Inbox' }, { id: 'own', label: 'Your own link' }, ...(canManage ? [{ id: 'mapping' as const, label: 'Item mapping' }, { id: 'reconciliation' as const, label: 'Reconciliation' }, { id: 'stores' as const, label: 'Platform stores' }] : [])]
  return (
    <div className="workspace-page online-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">🛵</span>
        <div><p className="workspace-eyebrow">ZOMATO · SWIGGY · OTHERS</p><h2>Online orders</h2><p>Orders from delivery platforms and from your own link arrive here. Accept them to send them to the kitchen.</p></div></header>
      <nav className="online-tabs" aria-label="Online orders sections">
        {tabs.map((t) => <button key={t.id} className={tab === t.id ? 'on' : ''} aria-current={tab === t.id ? 'page' : undefined} onClick={() => setTab(t.id)}>{t.label}</button>)}
      </nav>
      {tab === 'inbox' && <InboxTab canAct={canAct} canManage={canManage} goMapping={() => setTab('mapping')} />}
      {tab === 'own' && <OwnLinkTab canAct={canAct} canManage={canManage} />}
      {tab === 'mapping' && canManage && <MappingTab />}
      {tab === 'reconciliation' && canManage && <ReconciliationTab />}
      {tab === 'stores' && canManage && <StoresTab />}
    </div>
  )
}

import { useEffect, useState } from 'react'
import { api, setToken, refreshSession, logoutSession, hasSessionHint, setSessionHint, type Session } from './lib/api'
import { ErrorBoundary } from './ui/ErrorBoundary'
import Login from './ui/Login'
import PlatformLogin from './ui/PlatformLogin'
import MenuPage from './pages/MenuPage'
import MenuTools from './pages/MenuTools'
import SetupPage from './pages/SetupPage'
import PaymentAccountsCard from './pages/PaymentAccountsCard'
import OverridePinCard from './pages/OverridePinCard'
import PosPage from './pages/pos/PosPage'
import SubscriptionPage, { type Sub } from './pages/SubscriptionPage'
import ActivityPage from './pages/ActivityPage'
import StaffPage from './pages/StaffPage'
import OutletPage from './pages/OutletPage'
import SupportAccessCard from './pages/SupportAccessCard'
import PlatformConsole from './pages/PlatformConsole'
import ChangePassword from './pages/ChangePassword'
import KitchenPage from './pages/KitchenPage'
import DayClosePage from './pages/DayClosePage'
import ReportsPage from './pages/ReportsPage'
import OrdersPage from './pages/OrdersPage'
import PrintersCard from './pages/PrintersCard'
import HelpPage from './pages/HelpPage'
import FeedbackPrompt from './pages/FeedbackPrompt'
import Logo from './components/brand/Logo'
import DayClosedBanner from './components/DayClosedBanner'
import Landing from './pages/landing/Landing'
type Page = 'pos' | 'menu' | 'tools' | 'setup' | 'staff' | 'settings' | 'subscription' | 'activity' | 'reports' | 'orders' | 'dayclose' | 'kitchen' | 'help'

function Banner({ sub, goPay }: { sub: Sub | null; goPay: () => void }) {
  if (!sub) return null
  if (sub.status === 'TRIALING') return <div role="status" className={'banner ' + (sub.daysLeft <= 7 ? 'warn' : 'info')}>Free trial: {sub.daysLeft} day{sub.daysLeft === 1 ? '' : 's'} left <button className="link" onClick={goPay}>Choose a plan</button></div>
  if (sub.status === 'PAST_DUE') return <div role="alert" className="banner bad">Payment overdue — your access will stop soon. <button className="link" onClick={goPay}>Pay now</button></div>
  if (sub.status === 'ACTIVE' && sub.daysLeft <= 7) return <div role="status" className="banner warn">Your plan renews in {sub.daysLeft} day{sub.daysLeft === 1 ? '' : 's'} <button className="link" onClick={goPay}>Renew</button></div>
  return null
}

function RestaurantApp({ session, onLogout }: { session: Session; onLogout: () => void }) {
  const boss = session.user.role === 'OWNER' || session.user.role === 'MANAGER'
  const sells = session.user.role !== 'KITCHEN'
  const sees = ['OWNER', 'MANAGER', 'CASHIER', 'CAPTAIN', 'KITCHEN'].includes(session.user.role)
  const [page, setPage] = useState<Page>(session.user.role === 'KITCHEN' ? 'kitchen' : sells ? 'pos' : 'menu')
  const [locked, setLocked] = useState(false)
  const [sub, setSub] = useState<Sub | null>(null)
  useEffect(() => { const f = () => setLocked(true); window.addEventListener('galla:inactive', f); return () => window.removeEventListener('galla:inactive', f) }, [])
  // Warm the cache right after sign-in so the first visit to each tab is instant. Failures are ignored: the tab just loads normally.
  useEffect(() => {
    void api<{ id: string }[]>('/outlets').then((l) => {
      const o = l[0]?.id; if (!o) return
      const warm = ['/floor/areas?outletId=' + o,
        ...(boss ? ['/tax-profiles', '/stations?outletId=' + o, '/billing-settings?outletId=' + o, '/payment-accounts?outletId=' + o, '/users', '/outlets/' + o] : ['/outlets/' + o])]
      for (const p of warm) void api(p).catch(() => undefined)
    }).catch(() => undefined)
  }, [boss])
  useEffect(() => { if (boss) api<Sub>('/subscription').then(setSub).catch(() => setSub(null)) }, [boss, page])

  return (
    <main className={'app' + (page === 'pos' ? ' wide' : '')}>
      <header className="bar"><Logo size={30} /><span className="muted">{session.user.name} · {session.user.role.toLowerCase()}</span><button className="btn" onClick={onLogout}>Sign out</button></header>
      {locked ? (
        <section className="panel stack" role="alert"><h2>Subscription ended</h2>
          <p>Your free trial or subscription has ended. {session.user.role === 'OWNER' ? 'Pay to continue.' : 'Please ask the restaurant owner to pay.'}</p>
          {session.user.role === 'OWNER' && <SubscriptionPage isOwner />}</section>
      ) : (<>
        <Banner sub={sub} goPay={() => setPage('subscription')} />
        {['OWNER', 'MANAGER', 'CASHIER'].includes(session.user.role) && <DayClosedBanner page={page} canReopen={boss} goDayClose={() => setPage('dayclose')} />}
        <nav className="tabs" aria-label="Sections">
          {sells && <button className={page === 'pos' ? 'on' : ''} onClick={() => setPage('pos')}>Tables</button>}
          {sees && <button className={page === 'kitchen' ? 'on' : ''} onClick={() => setPage('kitchen')}>Kitchen</button>}
          <button className={page === 'menu' ? 'on' : ''} onClick={() => setPage('menu')}>Menu</button>
          {boss && <button className={page === 'tools' ? 'on' : ''} onClick={() => setPage('tools')}>Menu tools</button>}
          {boss && <button className={page === 'setup' ? 'on' : ''} onClick={() => setPage('setup')}>Setup</button>}
          {boss && <button className={page === 'staff' ? 'on' : ''} onClick={() => setPage('staff')}>Staff</button>}
          <button className={page === 'settings' ? 'on' : ''} onClick={() => setPage('settings')}>Settings</button>
          {boss && <button className={page === 'subscription' ? 'on' : ''} onClick={() => setPage('subscription')}>Subscription</button>}
          {boss && <button className={page === 'orders' ? 'on' : ''} onClick={() => setPage('orders')}>Orders</button>}
          {boss && <button className={page === 'reports' ? 'on' : ''} onClick={() => setPage('reports')}>Reports</button>}
          {boss && <button className={page === 'dayclose' ? 'on' : ''} onClick={() => setPage('dayclose')}>Day close</button>}
          <button className={page === 'help' ? 'on' : ''} onClick={() => setPage('help')}>Help</button>
          {boss && <button className={page === 'activity' ? 'on' : ''} onClick={() => setPage('activity')}>Activity</button>}
        </nav>
        {page === 'pos' && sells && <PosPage role={session.user.role} restaurant="" />}
        {page === 'kitchen' && sees && <KitchenPage canAct={['OWNER', 'MANAGER', 'KITCHEN'].includes(session.user.role)} />}
        {page === 'menu' && <MenuPage session={session} />}
        {page === 'tools' && boss && <MenuTools />}
        {page === 'setup' && boss && <SetupPage isOwner={session.user.role === 'OWNER'} />}
        {page === 'staff' && boss && <StaffPage myId={session.user.id} isOwner={session.user.role === 'OWNER'} />}
        {page === 'settings' && <><OutletPage canEdit={boss} />{boss && <PaymentAccountsCard isOwner={session.user.role === 'OWNER'} />}{boss && <PrintersCard />}{boss && <OverridePinCard />}{session.user.role === 'OWNER' && <SupportAccessCard />}</>}
        {page === 'subscription' && boss && <SubscriptionPage isOwner={session.user.role === 'OWNER'} />}
        {page === 'activity' && boss && <ActivityPage />}
        {page === 'orders' && boss && <OrdersPage />}
        {page === 'reports' && boss && <ReportsPage />}
        {page === 'dayclose' && boss && <DayClosePage isOwner={session.user.role === 'OWNER'} />}
        {page === 'help' && <HelpPage />}
        {boss && <FeedbackPrompt />}
      </>)}
    </main>)
}

export default function App() {
  const [session, setSession] = useState<Session | null>(null)
  const [platform, setPlatform] = useState<'login' | 'in' | null>(null)
  const [restoring, setRestoring] = useState(true)
  const onSession = (s: Session) => { setToken(s.accessToken); setSessionHint(true); setSession(s) }
  const logout = () => { void logoutSession(); setToken(null); setSession(null); setPlatform(null) }
  // Reopening the tab or reloading keeps you signed in while the refresh cookie is valid.
  useEffect(() => { if (!hasSessionHint()) { setRestoring(false); return } refreshSession().then((s) => { if (s) setSession(s) }).finally(() => setRestoring(false)) }, [])
  useEffect(() => { const f = () => { setToken(null); setSession(null) }; window.addEventListener('galla:expired', f); return () => window.removeEventListener('galla:expired', f) }, [])
  if (restoring) return <main className="stage"><p role="status" className="muted">Loading…</p></main>
  return (
    <ErrorBoundary>
      {platform === 'in' ? <PlatformConsole onLogout={logout} />
        : session?.user.mustChangePassword ? <ChangePassword onDone={onSession} onLogout={logout} />
        : session ? <RestaurantApp session={session} onLogout={logout} />
        : (<Landing>
            {platform === 'login' ? <PlatformLogin onToken={(t) => { setToken(t); setPlatform('in') }} onBack={() => setPlatform(null)} />
              : <Login onSession={onSession} onPlatform={() => setPlatform('login')} />}
          </Landing>)}
    </ErrorBoundary>)
}

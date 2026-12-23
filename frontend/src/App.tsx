import TrackPage from './pages/Track'
import { trackTokenFromPath } from './pages/delivery/types'
import PublicBill from './pages/PublicBill'
import DisplayPage from './pages/DisplayPage'
import { displayPath } from './lib/display/channel'
import { billTokenFromPath, ownOrderSlugFromPath, tableTokenFromPath } from './lib/whatsapp'
import OwnOrder from './pages/OwnOrder'
import GuestMenu from './pages/GuestMenu'
import { Suspense, useEffect, useRef, useState } from 'react'
import { ShiftsPage, StockPage, GuestsPage, TokenBoard, CouponsPage, MenuPage, MenuTools, SetupPage, SubscriptionPage, ActivityPage, StaffPage, KitchenPage, DayClosePage, ReportsPage, OrdersPage, HelpPage, OnlineOrdersPage, PriceRulesPage, MenuTimesPage, TerminalsPage, DeliveryPage, RiderPage, CentralMenuPage, OwnerAlertsPage, FeedbackPage, CompliancePage, ChainPage, AccountingPage, AskGallaPage, prefetchPages } from './lazyPages'
import { setSnapshotOwner, clearSnapshot } from './lib/offline/snapshot'
import { api, setToken, refreshSession, logoutSession, hasSessionHint, setSessionHint, type Session } from './lib/api'
import { ErrorBoundary } from './ui/ErrorBoundary'
import Login from './ui/Login'
import PlatformLogin from './ui/PlatformLogin'
import PaymentAccountsCard from './pages/PaymentAccountsCard'
import OverridePinCard from './pages/OverridePinCard'
import PosPage from './pages/pos/PosPage'
import type { Sub } from './pages/SubscriptionPage'
import OutletPage from './pages/OutletPage'
import SupportAccessCard from './pages/SupportAccessCard'
import PlatformConsole from './pages/PlatformConsole'
import ChangePassword, { AccountPassword } from './pages/ChangePassword'
import PrintersCard from './pages/PrintersCard'
import FeedbackPrompt from './pages/FeedbackPrompt'
import VoiceAlerts from './components/VoiceAlerts'
import Shell, { useReadyCount, useWaitingOnlineCount, type NavItem } from './components/Shell'
import ActionSoundControl from './components/ActionSoundControl'
import DayClosedBanner from './components/DayClosedBanner'
import { useHeartbeat } from './pages/terminals/useHeartbeat'
import { useOfflineSupport } from './pages/terminals/useOfflineSupport'
import { OfflineCard, OfflineLocked, SignOutConfirm, SyncBanner } from './pages/terminals/OfflineUi'
import InstallCard from './pages/InstallCard'
import Landing from './pages/landing/Landing'
import './pages/workspace.css'
type Page = 'pos' | 'menu' | 'tools' | 'setup' | 'staff' | 'settings' | 'subscription' | 'activity' | 'reports' | 'orders' | 'dayclose' | 'shifts' | 'kitchen' | 'online' | 'pricing' | 'coupons' | 'centralmenu' | 'owneralerts' | 'feedback' | 'compliance' | 'chain' | 'accounting' | 'askgalla' | 'menutimes' | 'terminals' | 'stock' | 'guests' | 'tokens' | 'delivery' | 'rider' | 'help' | 'password'

function Banner({ sub, goPay }: { sub: Sub | null; goPay: () => void }) {
  if (!sub) return null
  if (sub.status === 'TRIALING') return <div role="status" className={'banner ' + (sub.daysLeft <= 7 ? 'warn' : 'info')}>Free trial: {sub.daysLeft} day{sub.daysLeft === 1 ? '' : 's'} left <button className="link" onClick={goPay}>Choose a plan</button></div>
  if (sub.status === 'PAST_DUE') return <div role="alert" className="banner bad">Payment overdue — your access will stop soon. <button className="link" onClick={goPay}>Pay now</button></div>
  if (sub.status === 'ACTIVE' && (sub.renewalAvailable ?? sub.daysLeft <= 7)) return <div role="status" className="banner warn">Your plan renews in {sub.daysLeft} day{sub.daysLeft === 1 ? '' : 's'} <button className="link" onClick={goPay}>Renew</button></div>
  return null
}

function RestaurantApp({ session, onLogout, onSession }: { session: Session; onLogout: () => void; onSession: (s: Session) => void }) {
  const boss = session.user.role === 'OWNER' || session.user.role === 'MANAGER'
  const accountant = session.user.role === 'ACCOUNTANT'
  const books = boss || accountant   // reads the accounting reports
  const sells = session.user.role !== 'KITCHEN' && !accountant
  const isRider = session.user.role === 'RIDER'
  const desk = ['OWNER', 'MANAGER', 'CASHIER'].includes(session.user.role)
  const fronts = ['OWNER', 'MANAGER', 'CASHIER', 'CAPTAIN'].includes(session.user.role)
  const stocks = boss || session.user.role === 'INVENTORY'
  const takesOnline = ['OWNER', 'MANAGER', 'CASHIER'].includes(session.user.role)
  const sees = ['OWNER', 'MANAGER', 'CASHIER', 'CAPTAIN', 'KITCHEN'].includes(session.user.role)
  const [page, setPage] = useState<Page>(session.user.role === 'KITCHEN' ? 'kitchen' : isRider ? 'rider' : accountant ? 'accounting' : sells ? 'pos' : 'menu')
  const [locked, setLocked] = useState(false)
  const [sub, setSub] = useState<Sub | null>(null)
  useEffect(() => { const f = () => setLocked(true); window.addEventListener('galla:inactive', f); return () => window.removeEventListener('galla:inactive', f) }, [])
  // Warm the cache right after sign-in so the first visit to each tab is instant. Failures are ignored: the tab just loads normally.
  useEffect(() => {
    void api<{ id: string }[]>('/outlets').then((l) => {
      const o = l[0]?.id; if (!o) return
      const warm = ['/floor/areas?outletId=' + o,
        ...(boss ? ['/tax-profiles', '/stations?outletId=' + o, '/billing-settings?outletId=' + o, '/payment-accounts?outletId=' + o, '/users', '/outlets/' + o] : ['/outlets/' + o])]
      if (takesOnline) warm.push('/sync/billing-pack?outletId=' + o)   // the counter's settings and item taxes, saved for billing without internet
      for (const p of warm) void api(p).catch(() => undefined)
    }).catch(() => undefined)
  }, [boss, takesOnline])
  useHeartbeat(session.user.tenantId)
  useEffect(() => prefetchPages(), [])   // quietly fetch every page's code so it also opens offline
  const [confirmOut, setConfirmOut] = useState(false)
  const offline = useOfflineSupport({ tenantId: session.user.tenantId, userId: session.user.id, role: session.user.role, name: session.user.name })
  const [restaurant, setRestaurant] = useState('')
  const [outletCount, setOutletCount] = useState(1)
  useEffect(() => { void api<{ name: string }[]>('/outlets').then((l) => { setRestaurant(l[0]?.name ?? ''); setOutletCount(l.length) }).catch(() => undefined) }, [])
  const ready = useReadyCount(sees)
  const waitingOnline = useWaitingOnlineCount(takesOnline)
  // The sidebar keeps only the daily essentials plus Settings and Help. Everything else lives in the top bar menus (Orders, Menu, Settings...).
  const mainNav: NavItem[] = [
    ...(sells ? [{ id: 'pos', label: 'Dashboard', icon: '🏠' }] : []),
    ...(sees ? [{ id: 'kitchen', label: 'Kitchen', icon: '👨‍🍳', badge: ready }] : []),
    ...(accountant ? [] : [{ id: 'menu', label: 'Menu', icon: '🍴' }]),
    ...(takesOnline ? [{ id: 'online', label: 'Online orders', icon: '🛵', badge: waitingOnline }] : []),
    ...(boss ? [{ id: 'orders', label: 'Orders', icon: '🧾' }, { id: 'reports', label: 'Reports', icon: '📊' }] : []),
    ...(isRider ? [{ id: 'rider', label: 'My deliveries', icon: '🛵' }] : []),
    { id: 'settings', label: 'Settings', icon: '⚙️' },
    { id: 'help', label: 'Help', icon: '❓' }]
  // The top bar: the busiest pages stay one click away, the rest sit in three menus. A menu with a single page for this role is shown as that page.
  const group = (id: string, label: string, glyph: string, kids: (NavItem | false)[]): NavItem[] => {
    const items = kids.filter((k): k is NavItem => k !== false)
    return items.length === 0 ? [] : items.length === 1 ? items : [{ id, label, icon: '', glyph, children: items }]
  }
  const topNav: NavItem[] = [
    ...(sells ? [{ id: 'pos', label: 'Tables', icon: '🪑' }] : []),
    ...(takesOnline ? [{ id: 'online', label: 'Online orders', icon: '🛵', badge: waitingOnline }] : []),
    ...(fronts ? [{ id: 'guests', label: 'Guests', icon: '🧑‍🤝‍🧑' }] : []),
    ...(desk ? [{ id: 'delivery', label: 'Delivery', icon: '🛵' }] : []),
    ...(isRider ? [{ id: 'rider', label: 'My deliveries', icon: '🛵' }] : []),
    ...group('g-orders', 'Orders', 'orders', [sees && { id: 'kitchen', label: 'Kitchen', icon: '👨‍🍳', badge: ready }, fronts && { id: 'tokens', label: 'Token display', icon: '🔢' }, sells && { id: 'shifts', label: 'Shifts & cash', icon: '💵' }, boss && { id: 'orders', label: 'Order history', icon: '🧾' },
      boss && { id: 'reports', label: 'Reports', icon: '📊' }, boss && { id: 'dayclose', label: 'Day close', icon: '📅' }]),
    ...group('g-menu', 'Menu', 'menu', [!accountant && { id: 'menu', label: 'Menu', icon: '🍴' }, boss && { id: 'pricing', label: 'Price rules', icon: '🏷️' }, boss && { id: 'coupons', label: 'Coupons', icon: '🎟️' }, boss && { id: 'menutimes', label: 'Menu times', icon: '🕒' }, stocks && { id: 'stock', label: 'Stock', icon: '📦' }, boss && { id: 'tools', label: 'Menu tools', icon: '🛠️' }, session.user.role === 'OWNER' && { id: 'centralmenu', label: 'Central menu', icon: '🏢' }]),
    ...group('g-insights', 'Insights', 'insights', [session.user.role === 'OWNER' && outletCount > 1 && { id: 'chain', label: 'All outlets', icon: '🏪' }, boss && { id: 'askgalla', label: 'Ask Galla', icon: '✨' }, boss && { id: 'owneralerts', label: 'Owner alerts', icon: '🔔' }, boss && { id: 'feedback', label: 'Customer feedback', icon: '⭐' }, sees && { id: 'compliance', label: 'Food safety', icon: '🧼' }]),
    ...group('g-accounting', 'Accounting', 'accounting', [books && { id: 'accounting', label: 'Accounting', icon: '🧮' }]),
    ...group('g-settings', 'Settings', 'settings', [boss && { id: 'setup', label: 'Setup', icon: '🎛️' }, boss && { id: 'staff', label: 'Staff', icon: '👥' }, boss && { id: 'terminals', label: 'Terminals', icon: '🖥️' }, { id: 'settings', label: 'Settings', icon: '⚙️' },
      boss && { id: 'subscription', label: 'Subscription', icon: '👑' }, boss && { id: 'activity', label: 'Activity', icon: '📜' }, { id: 'help', label: 'Help', icon: '❓' }])]
  const onSubscriptionPage = page === 'subscription'
  // Asked once, and again when the owner leaves the subscription page (where it can change) - not on every click.
  useEffect(() => { if (boss) api<Sub>('/subscription').then(setSub).catch(() => setSub(null)) }, [boss, onSubscriptionPage])

  return (
    <Shell main={mainNav} topNav={topNav} page={page} onPage={(id) => setPage(id as Page)} userName={session.user.name} role={session.user.role} restaurant={restaurant}
      trial={boss && sub?.status === 'TRIALING' ? { days: sub.daysLeft, onPlan: () => setPage('subscription') } : null} ready={ready} onLogout={() => { if (offline.terminal && offline.summary.pending + offline.summary.parked > 0) setConfirmOut(true); else onLogout() }}
      soundControl={sells ? <><ActionSoundControl monitorOrders={!locked} /><VoiceAlerts online={waitingOnline} ready={ready} /></> : null}>
      {page === 'password' ? <AccountPassword onDone={onSession} /> : locked ? (
        <section className="panel stack" role="alert"><h2>Subscription ended</h2>
          <p>Your free trial or subscription has ended. {session.user.role === 'OWNER' ? 'Pay to continue.' : 'Please ask the restaurant owner to pay.'}</p>
          {session.user.role === 'OWNER' && <SubscriptionPage isOwner />}</section>
      ) : (<ErrorBoundary resetKey={page}><Suspense fallback={<p role="status" className="muted">Loading…</p>}>
        <Banner sub={sub?.status === 'TRIALING' ? null : sub} goPay={() => setPage('subscription')} />
        <SyncBanner o={offline} />
        {confirmOut && <SignOutConfirm o={offline} canForce={boss} onCancel={() => setConfirmOut(false)} onSignOut={onLogout} />}
        {['OWNER', 'MANAGER', 'CASHIER'].includes(session.user.role) && <DayClosedBanner page={page} canReopen={boss} goDayClose={() => setPage('dayclose')} />}
        {offline.terminal && offline.lock !== 'OK' && page === 'pos' && <OfflineLocked o={offline} />}
        {page === 'pos' && sells && !(offline.terminal && offline.lock !== 'OK') && <PosPage role={offline.role} restaurant="" />}
        {page === 'shifts' && sells && <ShiftsPage userId={session.user.id} canSeeAll={boss} />}
        {page === 'kitchen' && sees && <KitchenPage canAct={['OWNER', 'MANAGER', 'KITCHEN'].includes(session.user.role)} />}
        {page === 'online' && takesOnline && <OnlineOrdersPage canManage={boss} canAct={takesOnline} />}
        {page === 'pricing' && boss && <PriceRulesPage />}
        {page === 'coupons' && boss && <CouponsPage />}
        {page === 'centralmenu' && session.user.role === 'OWNER' && <CentralMenuPage />}
        {page === 'stock' && stocks && <StockPage />}
        {page === 'guests' && fronts && <GuestsPage canManage={boss} />}
        {page === 'tokens' && fronts && <TokenBoard />}
        {page === 'delivery' && desk && <DeliveryPage boss={boss} isOwner={session.user.role === 'OWNER'} />}
        {page === 'rider' && isRider && <RiderPage />}
        {page === 'menutimes' && boss && <MenuTimesPage />}
        {page === 'terminals' && boss && <TerminalsPage isOwner={session.user.role === 'OWNER'} tenantId={session.user.tenantId} />}
        {page === 'menu' && <MenuPage session={session} />}
        {page === 'tools' && boss && <MenuTools />}
        {page === 'setup' && boss && <SetupPage isOwner={session.user.role === 'OWNER'} onGo={(p) => setPage(p as Page)} />}
        {page === 'staff' && boss && <StaffPage myId={session.user.id} isOwner={session.user.role === 'OWNER'} />}
        {page === 'settings' && <div className="workspace-page settings-page">
          <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">⚙️</span><div><p className="workspace-eyebrow">RESTAURANT SETTINGS</p><h2>Settings</h2><p>Manage your restaurant details and available account settings.</p></div></header>
          {sells && <section className="panel workspace-sound-info" aria-label="Sound notifications"><h2>Sound notifications</h2><p>Use the Sound button in the header to enable or mute confirmations for new orders, kitchen sends and recorded payments in this tab. The kitchen board has its own sound control.</p><p>New orders from other devices are checked every 15 seconds for the first outlet, using its latest 300 orders. Alerts can be delayed or missed while the tab is inactive or offline.</p></section>}
          <InstallCard /><OfflineCard o={offline} /><OutletPage canEdit={boss} />{boss && <PaymentAccountsCard isOwner={session.user.role === 'OWNER'} />}{boss && <PrintersCard />}{boss && <OverridePinCard />}{session.user.role === 'OWNER' && <SupportAccessCard />}
        </div>}
        {page === 'subscription' && boss && <SubscriptionPage isOwner={session.user.role === 'OWNER'} />}
        {page === 'accounting' && books && <AccountingPage canExport={session.user.role === 'OWNER' || accountant} />}
        {page === 'askgalla' && boss && <AskGallaPage />}
        {page === 'owneralerts' && boss && <OwnerAlertsPage isOwner={session.user.role === 'OWNER'} />}
        {page === 'chain' && session.user.role === 'OWNER' && <ChainPage />}
        {page === 'compliance' && sees && <CompliancePage isBoss={boss} />}
        {page === 'feedback' && boss && <FeedbackPage isOwner={session.user.role === 'OWNER'} />}
        {page === 'activity' && boss && <ActivityPage />}
        {page === 'orders' && boss && <OrdersPage />}
        {page === 'reports' && boss && <ReportsPage />}
        {page === 'dayclose' && boss && <DayClosePage isOwner={session.user.role === 'OWNER'} />}
        {page === 'help' && <HelpPage />}
        {boss && <FeedbackPrompt />}
      </Suspense></ErrorBoundary>)}
    </Shell>)
}

export default function App() {
  if (displayPath(window.location.pathname)) return <DisplayPage />   // the customer-facing second screen: listens only, no sign-in
  const billToken = billTokenFromPath(window.location.pathname)   // a customer opening the link from WhatsApp: no sign-in, nothing else
  if (billToken) return <PublicBill token={billToken} />
  const trackToken = trackTokenFromPath(window.location.pathname)   // a customer following their delivery: no sign-in, nothing else
  if (trackToken) return <TrackPage token={trackToken} />
  const tableToken = tableTokenFromPath(window.location.pathname)   // a guest scanning the QR on a table: the menu and nothing else
  if (tableToken) return <GuestMenu token={tableToken} />
  const ownSlug = ownOrderSlugFromPath(window.location.pathname)   // a customer on the restaurant's own ordering link
  if (ownSlug) return <OwnOrder slug={ownSlug} />
  return <Workspace />
}

function Workspace() {
  const [session, setSession] = useState<Session | null>(null)
  const sessionRef = useRef<Session | null>(null)
  const [platform, setPlatform] = useState<'login' | 'in' | null>(null)
  const [restoring, setRestoring] = useState(true)
  // Saved menu and tables belong to the signed-in restaurant only; the owner is set before any screen asks for data.
  const onSession = (s: Session) => { void setSnapshotOwner(s.user.tenantId); sessionRef.current = s; setToken(s.accessToken); setSessionHint(true); setSession(s) }
  const logout = () => { sessionRef.current = null; void clearSnapshot(); void logoutSession(); setToken(null); setSession(null); setPlatform(null) }
  // Reopening the tab or reloading keeps you signed in while the refresh cookie is valid.
  useEffect(() => { if (!hasSessionHint()) { setRestoring(false); return } refreshSession().then((s) => { if (s) { void setSnapshotOwner(s.user.tenantId); sessionRef.current = s; setSession(s) } }).finally(() => setRestoring(false)) }, [])
  useEffect(() => { const f = () => { sessionRef.current = null; setToken(null); setSession(null) }; window.addEventListener('galla:expired', f); return () => window.removeEventListener('galla:expired', f) }, [])
  if (restoring) return <main className="stage"><p role="status" className="muted">Loading…</p></main>
  return (
    <ErrorBoundary>
      {platform === 'in' ? <PlatformConsole onLogout={logout} />
        : session?.user.mustChangePassword ? <ChangePassword onDone={onSession} onLogout={logout} />
        : session ? <RestaurantApp session={session} onLogout={logout} onSession={(s) => { if (sessionRef.current === session) onSession(s) }} />
        : (<Landing onAccountClose={() => setPlatform(null)}>
            {(mode) => platform === 'login' ? <PlatformLogin onToken={(t) => { setToken(t); setPlatform('in') }} onBack={() => setPlatform(null)} />
              : <Login initialMode={mode} onSession={onSession} onPlatform={() => setPlatform('login')} />}
          </Landing>)}
    </ErrorBoundary>)
}

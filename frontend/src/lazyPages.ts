import { lazy } from 'react'

/**
 * Pages are loaded when first opened, so the first screen does not wait for code it will never show. Each page is also fetched quietly a few seconds
 * after sign-in (see prefetchPages) so the service worker has stored it and it still opens with no internet.
 */
const loaders = {
  ShiftsPage: () => import('./pages/ShiftsPage'),
  StockPage: () => import('./pages/stock/StockPage'),
  GuestsPage: () => import('./pages/guests/GuestsPage'),
  TokenBoard: () => import('./pages/guests/TokenBoard'),
  CouponsPage: () => import('./pages/coupons/CouponsPage'),
  MenuPage: () => import('./pages/MenuPage'),
  MenuTools: () => import('./pages/MenuTools'),
  SetupPage: () => import('./pages/SetupPage'),
  SubscriptionPage: () => import('./pages/SubscriptionPage'),
  ActivityPage: () => import('./pages/ActivityPage'),
  StaffPage: () => import('./pages/StaffPage'),
  KitchenPage: () => import('./pages/KitchenPage'),
  DayClosePage: () => import('./pages/DayClosePage'),
  ReportsPage: () => import('./pages/ReportsPage'),
  OrdersPage: () => import('./pages/OrdersPage'),
  HelpPage: () => import('./pages/HelpPage'),
  OnlineOrdersPage: () => import('./pages/online/OnlineOrdersPage'),
  PriceRulesPage: () => import('./pages/pricing/PriceRulesPage'),
  MenuTimesPage: () => import('./pages/menutimes/MenuTimesPage'),
  TerminalsPage: () => import('./pages/terminals/TerminalsPage'),
  DeliveryPage: () => import('./pages/delivery/DeliveryPage'),
  RiderPage: () => import('./pages/delivery/RiderPage'),
  CentralMenuPage: () => import('./pages/centralmenu/CentralMenuPage'),
  OwnerAlertsPage: () => import('./pages/insights/OwnerAlertsPage'),
  FeedbackPage: () => import('./pages/insights/FeedbackPage'),
  CompliancePage: () => import('./pages/insights/CompliancePage'),
  ChainPage: () => import('./pages/insights/ChainPage'),
  AccountingPage: () => import('./pages/accounting/AccountingPage'),
  AskGallaPage: () => import('./pages/insights/AskGallaPage'),
} as const

export const ShiftsPage = lazy(loaders.ShiftsPage)
export const StockPage = lazy(loaders.StockPage)
export const GuestsPage = lazy(loaders.GuestsPage)
export const TokenBoard = lazy(loaders.TokenBoard)
export const CouponsPage = lazy(loaders.CouponsPage)
export const MenuPage = lazy(loaders.MenuPage)
export const MenuTools = lazy(loaders.MenuTools)
export const SetupPage = lazy(loaders.SetupPage)
export const SubscriptionPage = lazy(loaders.SubscriptionPage)
export const ActivityPage = lazy(loaders.ActivityPage)
export const StaffPage = lazy(loaders.StaffPage)
export const KitchenPage = lazy(loaders.KitchenPage)
export const DayClosePage = lazy(loaders.DayClosePage)
export const ReportsPage = lazy(loaders.ReportsPage)
export const OrdersPage = lazy(loaders.OrdersPage)
export const HelpPage = lazy(loaders.HelpPage)
export const OnlineOrdersPage = lazy(loaders.OnlineOrdersPage)
export const PriceRulesPage = lazy(loaders.PriceRulesPage)
export const MenuTimesPage = lazy(loaders.MenuTimesPage)
export const TerminalsPage = lazy(loaders.TerminalsPage)
export const DeliveryPage = lazy(loaders.DeliveryPage)
export const RiderPage = lazy(loaders.RiderPage)
export const CentralMenuPage = lazy(loaders.CentralMenuPage)
export const OwnerAlertsPage = lazy(loaders.OwnerAlertsPage)
export const FeedbackPage = lazy(loaders.FeedbackPage)
export const CompliancePage = lazy(loaders.CompliancePage)
export const ChainPage = lazy(loaders.ChainPage)
export const AccountingPage = lazy(loaders.AccountingPage)
export const AskGallaPage = lazy(loaders.AskGallaPage)

/** Fetches every page's code one by one while the device is idle, so offline use finds them in the saved files. Failures are ignored. */
export function prefetchPages(): () => void {
  let stop = false
  const queue = Object.values(loaders)
  const next = () => {
    if (stop || queue.length === 0 || (typeof navigator !== 'undefined' && navigator.onLine === false)) return
    const load = queue.shift()!
    void load().catch(() => undefined).finally(() => { setTimeout(next, 400) })
  }
  const timer = setTimeout(next, 4000)
  return () => { stop = true; clearTimeout(timer) }
}

import type { Schemas } from '../../lib/types'

export type Account = Schemas['AccountView']
export type Order = Schemas['OrderView']
export type Detail = Schemas['InboxDetail']
export type Mapping = Schemas['MappingView']
export type Needed = Schemas['NeededView']
export type Report = Schemas['Report']
export type ReportRow = Schemas['Row']
export type Payout = Schemas['PayoutView']

/** The platforms a restaurant can choose. The code is what the server's adapter is keyed on; "Other" lets an owner type the code of a partner or middleware. */
export const PLATFORMS = [{ code: 'zomato', label: 'Zomato' }, { code: 'swiggy', label: 'Swiggy' }] as const

export const platformLabel = (code?: string) => PLATFORMS.find((p) => p.code === code)?.label ?? (code ? code.charAt(0).toUpperCase() + code.slice(1).replace(/_/g, ' ') : 'Platform')

const LABEL: Record<string, string> = {
  RECEIVED: 'Received', NEEDS_MAPPING: 'Needs mapping', MAPPED: 'Ready to accept', ACCEPTED: 'Accepted', PREPARING: 'Preparing', READY: 'Ready',
  HANDED_OVER: 'Handed over', REJECTED: 'Rejected', CANCELLED: 'Cancelled', EXPIRED: 'Expired',
}
export const statusLabel = (s?: string) => (s ? LABEL[s] ?? s : '')
export const isWaiting = (s?: string) => s === 'RECEIVED' || s === 'NEEDS_MAPPING' || s === 'MAPPED'

/** Whole seconds left until the accept-by time, never below zero. */
export const secondsLeft = (acceptBy: string | undefined, now: number) => (acceptBy ? Math.max(0, Math.floor((new Date(acceptBy).getTime() - now) / 1000)) : 0)
export const clock = (secs: number) => `${Math.floor(secs / 60)}:${String(secs % 60).padStart(2, '0')}`

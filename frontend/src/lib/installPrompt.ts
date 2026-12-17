import { useEffect, useState } from 'react'

type InstallEvent = Event & { prompt: () => Promise<void>; userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }> }
let saved: InstallEvent | null = null
const listeners = new Set<() => void>()
const tell = () => listeners.forEach((f) => f())

/** Call once at start-up: the browser offers "install" only once, early, so it is kept until the Settings card asks for it. */
export function captureInstallPrompt() {
  if (typeof window === 'undefined') return
  window.addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); saved = e as InstallEvent; tell() })
  window.addEventListener('appinstalled', () => { saved = null; tell() })
}

export const isInstalled = () => typeof window !== 'undefined' && (window.matchMedia?.('(display-mode: standalone)').matches || (navigator as Navigator & { standalone?: boolean }).standalone === true)
export const isIos = () => typeof navigator !== 'undefined' && /iphone|ipad|ipod/i.test(navigator.userAgent)

export async function installApp(): Promise<'accepted' | 'dismissed' | 'unavailable'> {
  if (!saved) return 'unavailable'
  const e = saved; saved = null; tell()
  await e.prompt()
  return (await e.userChoice).outcome
}

/** What the Settings card should offer right now. */
export function useInstallState(): 'installed' | 'can-install' | 'ios' | 'manual' {
  const [, bump] = useState(0)
  useEffect(() => { const f = () => bump((n) => n + 1); listeners.add(f); return () => { listeners.delete(f) } }, [])
  if (isInstalled()) return 'installed'
  if (saved) return 'can-install'
  return isIos() ? 'ios' : 'manual'
}

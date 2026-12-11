import { queueIsEmpty } from './offline/sync'

/** How often a waiting new version re-checks whether it is safe to take over. */
export const UPDATE_CHECK_MS = 60_000

/**
 * Registers the service worker that lets Galla open without internet. Production only: in development it would cache files you are editing.
 * A new version of the worker waits until this counter has no unsent offline orders (`canUpdate`), so an update never lands in the middle of unsent work.
 */
export function registerServiceWorker(
  env: { PROD: boolean } = import.meta.env,
  nav: Pick<Navigator, 'serviceWorker'> | undefined = typeof navigator === 'undefined' ? undefined : navigator,
  canUpdate: () => Promise<boolean> = queueIsEmpty,
): void {
  if (!env.PROD || !nav || !('serviceWorker' in nav)) return
  const watch = (reg: ServiceWorkerRegistration) => {
    const tryNow = async () => {
      const waiting = reg.waiting; if (!waiting) return true
      if (await canUpdate().catch(() => false)) { waiting.postMessage({ type: 'SKIP_WAITING' }); return true }
      return false
    }
    const loop = async () => { if (!(await tryNow())) window.setTimeout(() => void loop(), UPDATE_CHECK_MS) }
    reg.addEventListener?.('updatefound', () => { const w = reg.installing; w?.addEventListener('statechange', () => { if (w.state === 'installed') void loop() }) })
    void loop()
  }
  const go = () => { void nav.serviceWorker.register('/sw.js').then(watch).catch(() => { /* the app works the same without it; it just cannot open offline */ }) }
  if (typeof document !== 'undefined' && document.readyState !== 'complete') window.addEventListener('load', go, { once: true })
  else go()
}

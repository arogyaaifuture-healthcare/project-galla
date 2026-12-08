/** Registers the service worker that lets Galla open without internet. Production only: in development it would cache files you are editing. */
export function registerServiceWorker(env: { PROD: boolean } = import.meta.env, nav: Pick<Navigator, 'serviceWorker'> | undefined = typeof navigator === 'undefined' ? undefined : navigator): void {
  if (!env.PROD || !nav || !('serviceWorker' in nav)) return
  const go = () => { void nav.serviceWorker.register('/sw.js').catch(() => { /* the app works the same without it; it just cannot open offline */ }) }
  if (typeof document !== 'undefined' && document.readyState !== 'complete') window.addEventListener('load', go, { once: true })
  else go()
}

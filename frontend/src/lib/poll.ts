/**
 * Runs `fn` every `ms` while the page is visible, and once straight away when the person comes back to it.
 * A hidden tab asks the server for nothing, which matters when many counters and phones are connected at once.
 * A little random spread keeps many clients from calling in the same second. Returns the stop function.
 */
export function pollEvery(fn: () => void, ms: number): () => void {
  const visible = () => typeof document === 'undefined' || document.visibilityState !== 'hidden'
  let timer: ReturnType<typeof setTimeout> | undefined
  let stopped = false
  const schedule = () => { timer = setTimeout(() => { if (visible()) fn(); if (!stopped) schedule() }, ms * (0.9 + Math.random() * 0.2)) }
  const onShow = () => { if (document.visibilityState === 'visible') fn() }
  if (typeof document !== 'undefined') document.addEventListener('visibilitychange', onShow)
  schedule()
  return () => { stopped = true; if (timer) clearTimeout(timer); if (typeof document !== 'undefined') document.removeEventListener('visibilitychange', onShow) }
}

import { useEffect, useState } from 'react'

/** True while the browser says there is no internet. Screens use it to switch off actions that need the server and to say why, instead of failing after a tap. */
export function useNoInternet(): boolean {
  const [off, setOff] = useState(() => typeof navigator !== 'undefined' && navigator.onLine === false)
  useEffect(() => {
    const on = () => setOff(false), down = () => setOff(true)
    window.addEventListener('online', on); window.addEventListener('offline', down)
    return () => { window.removeEventListener('online', on); window.removeEventListener('offline', down) }
  }, [])
  return off
}

export const NEEDS_INTERNET_HINT = 'Needs the internet. It works again when this counter is back online.'

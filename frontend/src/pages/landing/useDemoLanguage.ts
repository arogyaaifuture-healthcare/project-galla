import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import type { DemoLang } from './landingContent'

const KEY = 'galla_demo_lang'
const read = (): DemoLang | null => { try { const v = localStorage.getItem(KEY); return v === 'hi' || v === 'en' ? v : null } catch { return null } }
const browserLang = (): DemoLang => (typeof navigator !== 'undefined' && (navigator.languages?.length ? navigator.languages : [navigator.language]).some((l) => /^hi\b/i.test(l ?? '')) ? 'hi' : 'en')

const place: { value: DemoLang | null; pending: Promise<DemoLang | null> | null } = { value: null, pending: null }
/** Ask the server once where the visitor is. The home page calls this early, so the answer is ready before the demo opens. */
export function detectDemoLanguage(): Promise<DemoLang | null> {
  place.pending ??= api<{ language: string | null }>('/public/demo-language')
    .then((r) => { place.value = r?.language === 'hi' || r?.language === 'en' ? r.language : null; return place.value })
    .catch(() => null)
  return place.pending
}
/** Only for tests: forget what was learned. */
export function resetDemoLanguage() { place.value = null; place.pending = null }

/**
 * The demo video's language: the visitor's own choice if they made one, otherwise the server's answer from where they are
 * (Hindi for the Hindi-speaking states, English for the rest), otherwise the browser's language. Switching is remembered.
 */
export function useDemoLanguage(): [DemoLang, (l: DemoLang) => void] {
  const saved = read()
  const [lang, setLang] = useState<DemoLang>(saved ?? place.value ?? browserLang())
  useEffect(() => {
    if (saved || place.value) return
    let live = true
    detectDemoLanguage().then((l) => { if (live && l) setLang(l) })
    return () => { live = false }
  }, [saved])
  const choose = (l: DemoLang) => { setLang(l); try { localStorage.setItem(KEY, l) } catch { /* private window: the choice just is not remembered */ } }
  return [lang, choose]
}

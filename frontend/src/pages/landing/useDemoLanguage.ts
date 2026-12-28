import { useState } from 'react'
import type { DemoLang } from './landingContent'

const KEY = 'galla_demo_lang'
const read = (): DemoLang | null => { try { const v = localStorage.getItem(KEY); return v === 'hi' || v === 'en' ? v : null } catch { return null } }

/**
 * The demo video's language is the visitor's own choice, never a guess from where they are.
 * It is null until they choose; the choice is then remembered in this browser.
 */
export function useDemoLanguage(): [DemoLang | null, (l: DemoLang) => void] {
  const [lang, setLang] = useState<DemoLang | null>(read)
  const choose = (l: DemoLang) => { setLang(l); try { localStorage.setItem(KEY, l) } catch { /* private window: the choice just is not remembered */ } }
  return [lang, choose]
}

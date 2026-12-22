/** Which outlet this browser is working on. Every screen reads the first outlet of the list, and the list is put in this order by api(), so choosing here changes every screen. */
const KEY = 'galla.outlet'
export const selectedOutlet = (): string | null => { try { return localStorage.getItem(KEY) } catch { return null } }
export const chooseOutlet = (id: string) => { try { localStorage.setItem(KEY, id) } catch { /* private mode: the first outlet is used */ } }
/** The chosen outlet first, the others after it in their old order. An unknown or missing choice leaves the list as it came. */
export function chosenFirst<T extends { id: string }>(list: T[], chosen: string | null = selectedOutlet()): T[] {
  if (!Array.isArray(list) || !chosen) return list
  const at = list.findIndex((o) => o.id === chosen)
  return at <= 0 ? list : [list[at], ...list.slice(0, at), ...list.slice(at + 1)]
}

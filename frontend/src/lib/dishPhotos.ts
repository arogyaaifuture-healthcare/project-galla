/**
 * Pictures dropped into src/assets/dishes/ (file name = dish name, e.g. masala-dosa.jpg) are matched to whatever the owner types.
 * Matching ignores capital letters, punctuation, filler words and common spelling variants, and forgives one typing mistake in long words.
 */
const FILES = import.meta.glob('../assets/dishes/*.{jpg,jpeg,png,webp}', { eager: true, query: '?url', import: 'default' }) as Record<string, string>

const SAME: Record<string, string> = {
  daal: 'dal', dhal: 'dal', dall: 'dal', biriyani: 'biryani', briyani: 'biryani', biriani: 'biryani', nan: 'naan', chapati: 'roti', chapatti: 'roti', phulka: 'roti',
  panir: 'paneer', poori: 'puri', parantha: 'paratha', pulav: 'pulao', pakoda: 'pakora', momos: 'momo', dumplings: 'momo', kebab: 'kabab', chowmein: 'noodles', noodle: 'noodles',
  fries: 'fries', icecream: 'ice-cream', lassi: 'lassi', chai: 'tea', 'दाल': 'dal', 'चाय': 'tea', 'पनीर': 'paneer', 'समोसा': 'samosa', 'बिरयानी': 'biryani', 'रोटी': 'roti', 'नान': 'naan',
}
const FILLER = new Set(['special', 'fresh', 'hot', 'cold', 'plate', 'half', 'full', 'large', 'small', 'medium', 'regular', 'big', 'mini', 'the', 'a', 'of', 'with', 'and', 'style', 'our', 'house', 'chef', 'new', 'combo'])
const KEEP_COLD = new Set(['coffee'])

/** Lower case, letters and digits only, spelling variants unified, filler words dropped. */
export function dishWords(text: string): string[] {
  const raw = text.toLowerCase().replace(/[^\p{L}\p{M}\p{N}]+/gu, ' ').trim().split(' ').filter(Boolean)
  const out: string[] = []
  for (let i = 0; i < raw.length; i++) {
    let w = raw[i]
    if (w === 'ice' && raw[i + 1] === 'cream') { out.push('ice-cream'); i++; continue }
    if (w === 'cold' && raw[i + 1] && KEEP_COLD.has(raw[i + 1])) { out.push('cold'); continue }
    w = SAME[w] ?? w
    if (FILLER.has(w) && !(w === 'cold' && out.length === 0 && raw[i + 1] && KEEP_COLD.has(raw[i + 1]))) continue
    out.push(w)
  }
  return out
}

function close(a: string, b: string): boolean {
  if (a === b) return true
  if (a.length < 5 || b.length < 5 || Math.abs(a.length - b.length) > 1) return false
  // one letter wrong, missing or extra
  let i = 0, j = 0, diff = 0
  while (i < a.length && j < b.length) {
    if (a[i] === b[j]) { i++; j++; continue }
    if (++diff > 1) return false
    if (a.length > b.length) i++; else if (b.length > a.length) j++; else { i++; j++ }
  }
  return diff + (a.length - i) + (b.length - j) <= 1
}

export type DishIndex = { words: string[]; url: string }[]

export function buildIndex(files: Record<string, string>): DishIndex {
  return Object.entries(files).map(([path, url]) => ({ words: dishWords((path.split('/').pop() ?? '').replace(/\.[a-z]+$/i, '').replace(/[-_]+/g, ' ')), url }))
    .filter((e) => e.words.length > 0).sort((a, b) => b.words.length - a.words.length)
}

/** The picture whose file-name words all appear in the dish name (the most specific file wins), or null. */
export function matchDish(index: DishIndex, name: string): string | null {
  const have = dishWords(name)
  if (have.length === 0) return null
  for (const e of index) if (e.words.every((w) => have.some((h) => close(h, w)))) return e.url
  return null
}

const INDEX = buildIndex(FILES)
export function dishPhoto(name: string): string | null { return matchDish(INDEX, name) }

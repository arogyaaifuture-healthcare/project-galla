export const rupees = (s: string) => '₹' + inrGroup(Number(s).toFixed(2))
export const day = (iso?: string | null) => (iso ? new Date(iso).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' }) : '—')
export const when = (iso: string) => new Date(iso).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })

/** Indian digit grouping: 100000 -> 1,00,000 and 1234567.5 -> 12,34,567.5. Keeps the decimals as given. */
export const inrGroup = (v: string | number): string => {
  const s = String(v); const neg = s.startsWith('-'); const [int, dec] = (neg ? s.slice(1) : s).split('.')
  const last3 = int.slice(-3); const rest = int.slice(0, -3)
  const g = rest ? rest.replace(/\B(?=(\d{2})+(?!\d))/g, ',') + ',' + last3 : last3
  return (neg ? '-' : '') + g + (dec !== undefined ? '.' + dec : '')
}

import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../../lib/api'
import { platformLabel, type Account, type Mapping, type Needed } from './model'

type Item = { id: string; name: string }
type Variant = { id: string; name: string }
const msg = (e: unknown) => (e instanceof ApiError ? (e.details[0]?.message ?? e.message) : 'Something went wrong. Please try again.')

function Choose({ n, items, accountId, onSaved, onError }: { n: Needed; items: Item[]; accountId: string; onSaved: () => void; onError: (m: string) => void }) {
  const [item, setItem] = useState(''); const [variant, setVariant] = useState(''); const [variants, setVariants] = useState<Variant[]>([]); const [busy, setBusy] = useState(false)
  useEffect(() => { setVariant(''); if (!item) { setVariants([]); return } api<Variant[]>(`/menu/items/${item}/variants`).then(setVariants).catch(() => setVariants([])) }, [item])
  async function save(status: 'MAPPED' | 'IGNORED') {
    setBusy(true)
    try {
      await api('/integrations/mappings', { method: 'PUT', body: JSON.stringify({ accountId, externalItemId: n.externalItemId, externalVariantId: n.externalVariantId || null, externalName: n.name, status, ...(status === 'MAPPED' ? { menuItemId: item, itemVariantId: variant || null } : {}) }) })
      onSaved()
    } catch (e) { onError(msg(e)) } finally { setBusy(false) }
  }
  return <tr><td>{n.name}{n.externalVariantId ? <span className="muted"> ({n.externalVariantId})</span> : null}<div className="muted">on {n.orders} order{n.orders === 1 ? '' : 's'}</div></td>
    <td><select aria-label={`Galla item for ${n.name}`} value={item} onChange={(e) => setItem(e.target.value)}><option value="">Choose item…</option>{items.map((i) => <option key={i.id} value={i.id}>{i.name}</option>)}</select>
      {variants.length > 0 && <select aria-label={`Variant for ${n.name}`} value={variant} onChange={(e) => setVariant(e.target.value)}><option value="">No variant</option>{variants.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select>}</td>
    <td className="row"><button className="btn primary" disabled={busy || !item} onClick={() => void save('MAPPED')}>Map</button><button className="btn" disabled={busy} title="Not food, for example a platform or packaging fee" onClick={() => void save('IGNORED')}>Ignore</button></td></tr>
}

/** Item mapping: which platform item is which Galla item. Platform prices are never used, so a mapped item is billed at the Galla menu price. */
export default function MappingTab() {
  const [accounts, setAccounts] = useState<Account[] | null>(null)
  const [accountId, setAccountId] = useState('')
  const [needed, setNeeded] = useState<Needed[]>([]); const [mapped, setMapped] = useState<Mapping[]>([]); const [items, setItems] = useState<Item[]>([])
  const [error, setError] = useState<string | null>(null); const [ok, setOk] = useState<string | null>(null)

  useEffect(() => {
    api<Account[]>('/integrations/accounts').then((l) => { setAccounts(l); if (l[0]?.id) setAccountId(l[0].id) }).catch((e) => setError(msg(e)))
    api<{ id: string }[]>('/outlets').then((l) => l[0] ? api<Item[]>('/menu/items?outletId=' + l[0].id) : []).then((l) => setItems(l as Item[])).catch(() => undefined)
  }, [])
  const load = useCallback(async (id: string) => {
    if (!id) return
    try { const [n, m] = await Promise.all([api<Needed[]>('/integrations/mappings/needed?accountId=' + id), api<Mapping[]>('/integrations/mappings?accountId=' + id)]); setNeeded(n); setMapped(m); setError(null) } catch (e) { setError(msg(e)) }
  }, [])
  useEffect(() => { void load(accountId) }, [accountId, load])
  const saved = () => { setOk('Saved. Waiting orders were checked again.'); void load(accountId) }
  async function remove(m: Mapping) { try { await api('/integrations/mappings/' + m.id, { method: 'DELETE' }); setOk('Mapping removed.'); await load(accountId) } catch (e) { setError(msg(e)) } }

  return (
    <section className="panel stack" aria-label="Item mapping">
      <h2>Item mapping</h2>
      <details className="online-note"><summary><strong>What is item mapping?</strong></summary><p>Zomato and Swiggy call your dishes by their own names (for example “Paneer Butter Masala (Full)”). Mapping links each of those names to the matching dish on your Galla menu, once. After that every new order with that item is ready to accept in one tap and is billed at your Galla price. An order with an unmapped item waits until you map it.</p></details>
      <p className="muted">Tell Galla which of your menu items each platform item is. Orders with an unmapped item wait here until it is mapped. Platform prices are ignored: the order is billed at your Galla menu price.</p>
      {error && <div role="alert" className="alert">{error}</div>}
      {ok && <p role="status">{ok}</p>}
      {accounts && accounts.length === 0 && <p className="muted">No platform store is set up yet. Add one under “Platform stores” first.</p>}
      {accounts && accounts.length > 0 && <label>Platform store<select value={accountId} onChange={(e) => { setOk(null); setAccountId(e.target.value) }}>{accounts.map((a) => <option key={a.id} value={a.id}>{platformLabel(a.provider)} · {a.displayName}</option>)}</select></label>}
      {accountId && <>
        <h3>Needs mapping ({needed.length})</h3>
        {needed.length === 0 ? <p className="muted">Every item on waiting orders is mapped.</p> :
          <table className="grid"><thead><tr><th>Platform item</th><th>Galla item</th><th /></tr></thead><tbody>{needed.map((n) => <Choose key={n.externalItemId + '|' + n.externalVariantId} n={n} items={items} accountId={accountId} onSaved={saved} onError={setError} />)}</tbody></table>}
        <h3>Mapped items ({mapped.length})</h3>
        {mapped.length === 0 ? <p className="muted">Nothing mapped yet.</p> :
          <table className="grid"><thead><tr><th>Platform item</th><th>Becomes</th><th /></tr></thead><tbody>{mapped.map((m) => <tr key={m.id}><td>{m.externalName ?? m.externalItemId}{m.externalVariantId ? <span className="muted"> ({m.externalVariantId})</span> : null}</td>
            <td>{m.status === 'IGNORED' ? <span className="muted">Ignored (not food)</span> : <>{m.menuItemName}{m.variantName ? ' · ' + m.variantName : ''}</>}</td>
            <td><button className="btn" onClick={() => void remove(m)}>Remove</button></td></tr>)}</tbody></table>}
      </>}
    </section>
  )
}

import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError, newIdempotencyKey } from '../../lib/api'
import { rupees, when } from '../../lib/format'
import { Table } from '../../components/ui/Table'
import type { Customer, CustomerDetail, CustomerRow } from './types'

const msg = (e: unknown) => (e instanceof ApiError ? (e.details.length ? e.details.map((d) => d.message).join(' ') : e.message) : 'Something went wrong. Please try again.')
const csvCell = (v: string | number) => { let t = String(v); if (/^[=+\-@\t\r]/.test(t)) t = "'" + t; return '"' + t.replace(/"/g, '""') + '"' }
const LEDGER: Record<string, string> = { CHARGE: 'Put on account', PAYMENT: 'Paid', CREDIT_NOTE: 'Refund', ADJUSTMENT: 'Adjusted' }
const POINTS: Record<string, string> = { EARN: 'Earned', REDEEM: 'Used', REVERSE_EARN: 'Taken back', RESTORE_REDEEM: 'Given back', ADJUST: 'Adjusted', EXPIRE: 'Expired' }

export default function CustomersTab({ outletId, canManage }: { outletId: string; canManage: boolean }) {
  const [q, setQ] = useState(''); const [owing, setOwing] = useState(false); const [rows, setRows] = useState<CustomerRow[]>([])
  const [open, setOpen] = useState<CustomerDetail | null>(null); const [editing, setEditing] = useState<Partial<Customer> | null>(null)
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [payAmt, setPayAmt] = useState(''); const [payMethod, setPayMethod] = useState('CASH'); const [adjAmt, setAdjAmt] = useState(''); const [adjWhy, setAdjWhy] = useState(''); const [ptsN, setPtsN] = useState(''); const [ptsWhy, setPtsWhy] = useState('')

  const load = useCallback(async () => {
    try { setRows(await api<CustomerRow[]>(`/customers?owing=${owing}${q.trim() ? '&q=' + encodeURIComponent(q.trim()) : ''}`)); setError(null) } catch (e) { setError(msg(e)) }
  }, [q, owing])
  useEffect(() => { const t = setTimeout(() => void load(), 250); return () => clearTimeout(t) }, [load])
  function exportCsv() {
    const lines = [['Name', 'Phone', 'Owes (Rs)', 'Points'], ...rows.map((r) => [r.name, r.phone, r.balance, r.points])]
    const url = URL.createObjectURL(new Blob(['\ufeff' + lines.map((l) => l.map(csvCell).join(',')).join('\n')], { type: 'text/csv;charset=utf-8' }))
    const a = document.createElement('a'); a.href = url; a.download = 'customers.csv'; a.click(); URL.revokeObjectURL(url)
  }
  async function show(id: string) { try { setOpen(await api<CustomerDetail>('/customers/' + id)); setError(null) } catch (e) { setError(msg(e)) } }
  async function run(fn: () => Promise<unknown>) { setBusy(true); setError(null); try { await fn() } catch (e) { setError(msg(e)) } finally { setBusy(false) } }

  function save(e: FormEvent) {
    e.preventDefault(); if (!editing) return
    const body = JSON.stringify({ name: editing.name?.trim(), phone: editing.phone?.trim(), email: editing.email || undefined, notes: editing.notes || undefined, legalName: editing.legalName || undefined, gstin: editing.gstin || undefined, creditLimit: editing.creditLimit || '0' })
    void run(async () => {
      const saved = editing.id ? await api<Customer>('/customers/' + editing.id, { method: 'PUT', body }) : await api<Customer>('/customers', { method: 'POST', body })
      setEditing(null); await load(); await show(saved.id)
    })
  }
  const post = (path: string, body: object, after?: () => void) => run(async () => { await api(`/customers/${open!.customer.id}/${path}`, { method: 'POST', headers: { 'Idempotency-Key': newIdempotencyKey() }, body: JSON.stringify(body) }); after?.(); await show(open!.customer.id); await load() })

  return (
    <section className="stack" aria-label="Customers">
      {error && <div role="alert" className="alert">{error}</div>}
      <div className="row wrap"><label>Search<input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Name or phone" /></label>
        <label className="row"><input type="checkbox" checked={owing} onChange={(e) => setOwing(e.target.checked)} />Only those who owe money</label><span className="grow" />
        <button className="btn" type="button" disabled={rows.length === 0} onClick={exportCsv}>Export CSV</button>
        <button className="btn primary" type="button" onClick={() => { setOpen(null); setEditing({ creditLimit: '0' }) }}>+ Add customer</button></div>
      {editing && (
        <form className="panel stack" onSubmit={save} aria-label="Customer form">
          <div className="row wrap"><label>Name<input value={editing.name ?? ''} onChange={(e) => setEditing({ ...editing, name: e.target.value })} required maxLength={120} /></label><label>Phone<input value={editing.phone ?? ''} onChange={(e) => setEditing({ ...editing, phone: e.target.value })} required inputMode="tel" /></label><label>Email<input value={editing.email ?? ''} onChange={(e) => setEditing({ ...editing, email: e.target.value })} type="email" /></label></div>
          <div className="row wrap"><label>Business name (for GST bills)<input value={editing.legalName ?? ''} onChange={(e) => setEditing({ ...editing, legalName: e.target.value })} /></label><label>GSTIN<input value={editing.gstin ?? ''} onChange={(e) => setEditing({ ...editing, gstin: e.target.value.toUpperCase() })} maxLength={15} /></label>
            {(canManage || !editing.id) && <label>Credit limit (₹)<input value={editing.creditLimit ?? '0'} onChange={(e) => setEditing({ ...editing, creditLimit: e.target.value })} inputMode="decimal" disabled={!canManage} /></label>}</div>
          <label>Notes<input value={editing.notes ?? ''} onChange={(e) => setEditing({ ...editing, notes: e.target.value })} maxLength={300} /></label>
          <div className="row"><button className="btn primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button><button type="button" className="btn" onClick={() => setEditing(null)}>Cancel</button></div>
        </form>)}
      {!open && !editing && (
        <Table<CustomerRow> rows={rows} rowKey={(r) => r.id} pageSize={10} emptyMessage="No customers yet. They are added here or from a bill."
          columns={[
            { key: 'name', header: 'Name', render: (r) => <strong>{r.name}</strong>, sortValue: (r) => r.name.toLowerCase() },
            { key: 'phone', header: 'Phone', render: (r) => r.phone },
            { key: 'owes', header: 'Owes', numeric: true, render: (r) => Number(r.balance) > 0 ? <span className="tag bad">{rupees(r.balance)}</span> : <span className="muted">—</span>, sortValue: (r) => Number(r.balance) },
            { key: 'points', header: 'Points', numeric: true, render: (r) => <span className="tag info">{r.points}</span>, sortValue: (r) => r.points },
            { key: 'open', header: '', render: (r) => <button className="btn small" type="button" onClick={() => void show(r.id)}>Open</button> },
          ]} />)}
      {open && !editing && (
        <div className="panel stack" aria-label="Customer details">
          <div className="row between"><h3>{open.customer.name} · {open.customer.phone}</h3><div className="row"><button className="btn" type="button" onClick={() => setEditing(open.customer)} disabled={!canManage}>Edit</button><button className="btn" type="button" onClick={() => setOpen(null)}>Close</button></div></div>
          <dl className="totals"><div><dt>Owes</dt><dd>{rupees(open.customer.balance)}</dd></div><div><dt>Credit limit</dt><dd>{rupees(open.customer.creditLimit)}</dd></div><div><dt>Points</dt><dd>{open.customer.points}</dd></div><div><dt>Visits</dt><dd>{open.customer.visits}</dd></div><div><dt>Total spent</dt><dd>{rupees(open.customer.spend)}</dd></div>{open.customer.lastVisit && <div><dt>Last visit</dt><dd>{when(open.customer.lastVisit)}</dd></div>}</dl>
          {Number(open.customer.balance) > 0 && (
            <div className="row wrap"><label>Received (₹)<input value={payAmt} onChange={(e) => setPayAmt(e.target.value)} inputMode="decimal" /></label>
              <label>How<select value={payMethod} onChange={(e) => setPayMethod(e.target.value)}><option value="CASH">Cash</option><option value="UPI">UPI</option><option value="CARD">Card</option><option value="OTHER">Other</option></select></label>
              <button className="btn primary" type="button" disabled={busy || !payAmt} onClick={() => void post('settle', { outletId, amount: payAmt, method: payMethod }, () => setPayAmt(''))}>Record payment</button>
              <button className="btn" type="button" onClick={() => setPayAmt(open.customer.balance)}>Full amount</button></div>)}
          {canManage && (<div className="row wrap"><label>Correct balance by (₹, − to reduce)<input value={adjAmt} onChange={(e) => setAdjAmt(e.target.value)} inputMode="decimal" /></label><label>Reason<input value={adjWhy} onChange={(e) => setAdjWhy(e.target.value)} maxLength={200} /></label>
            <button className="btn" type="button" disabled={busy || !adjAmt || adjWhy.trim().length < 5} onClick={() => void post('adjust', { outletId, amount: adjAmt, reason: adjWhy }, () => { setAdjAmt(''); setAdjWhy('') })}>Adjust</button></div>)}
          {canManage && (<div className="row wrap"><label>Add or remove points<input value={ptsN} onChange={(e) => setPtsN(e.target.value)} inputMode="numeric" /></label><label>Reason<input value={ptsWhy} onChange={(e) => setPtsWhy(e.target.value)} maxLength={200} /></label>
            <button className="btn" type="button" disabled={busy || !/^-?\d+$/.test(ptsN) || ptsWhy.trim().length < 5} onClick={() => void post('points', { points: Number(ptsN), reason: ptsWhy }, () => { setPtsN(''); setPtsWhy('') })}>Change points</button></div>)}
          <h4>Account</h4>
          {open.ledger.length === 0 ? <p className="muted">Nothing on account yet.</p> : <ul className="plain">{open.ledger.map((l) => <li key={l.id}>{when(l.createdAt)} · {LEDGER[l.type] ?? l.type} {rupees(l.amount)}{l.billNumber ? ` · bill ${l.billNumber}` : ''}{l.method ? ` · ${l.method}` : ''}{l.reason ? ` · ${l.reason}` : ''}</li>)}</ul>}
          <h4>Points</h4>
          {open.points.length === 0 ? <p className="muted">No points yet.</p> : <ul className="plain">{open.points.map((p) => <li key={p.id}>{when(p.createdAt)} · {POINTS[p.type] ?? p.type} {p.points > 0 ? '+' : ''}{p.points}{p.billNumber ? ` · bill ${p.billNumber}` : ''}{p.reason ? ` · ${p.reason}` : ''}{p.expiresAt ? ` · expires ${when(p.expiresAt)}` : ''}</li>)}</ul>}
        </div>)}
    </section>
  )
}

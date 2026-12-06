import { PasswordInput } from '../components/ui/PasswordInput'
import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
import { ROLES } from '../ui/Login'
import { when } from '../lib/format'
import './staff.css'
type Member = { id: string; name: string; email: string; phone?: string; role: string; status: string; lastLoginAt?: string }
const label = (r: string) => r.charAt(0) + r.slice(1).toLowerCase()
const msg = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')

export default function StaffPage({ myId, isOwner }: { myId: string; isOwner: boolean }) {
  const [rows, setRows] = useState<Member[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [role, setRole] = useState('CASHIER')
  const roles = isOwner ? ROLES : ROLES.filter((r) => r !== 'OWNER')
  const load = useCallback(() => api<Member[]>('/users').then(setRows).catch((e) => setError(msg(e))), [])
  useEffect(() => { load() }, [load])

  async function add(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); setError(null); setBusy(true)
    const f = new FormData(e.currentTarget); const form = e.currentTarget
    try {
      await api('/users', { method: 'POST', body: JSON.stringify({ name: f.get('name'), email: f.get('email'), phone: f.get('phone') || undefined, role, password: f.get('password') }) })
      form.reset(); await load()
    } catch (err) { setError(err instanceof ApiError && err.details.length ? err.details.map((d) => d.message).join(' ') : msg(err)) } finally { setBusy(false) }
  }
  async function toggle(m: Member) {
    setError(null)
    try { await api('/users/' + m.id, { method: 'PATCH', body: JSON.stringify({ active: m.status !== 'ACTIVE' }) }); await load() } catch (err) { setError(msg(err)) }
  }
  async function reset(m: Member) {
    const password = window.prompt('New password for ' + m.name + ' (at least 10 characters)')
    if (!password) return
    setError(null)
    try { await api('/users/' + m.id + '/reset-password', { method: 'POST', body: JSON.stringify({ password }) }); window.alert('Password changed. ' + m.name + ' has been signed out everywhere.') } catch (err) { setError(msg(err)) }
  }

  return (
    <section className="staff-page">
      <header className="staff-heading">
        <div className="staff-title">
          <span className="staff-mark" aria-hidden="true">👥</span>
          <div><p className="staff-eyebrow">TEAM MANAGEMENT</p><h2>Staff</h2><p>Manage your team and their account access.</p></div>
        </div>
        {rows && <div className="staff-stats" aria-label="Staff summary">
          <div><span>Team members</span><strong>{rows.length}</strong></div>
          <div><span>Active</span><strong>{rows.filter((m) => m.status === 'ACTIVE').length}</strong></div>
          <div><span>Disabled</span><strong>{rows.filter((m) => m.status !== 'ACTIVE').length}</strong></div>
        </div>}
      </header>
      {error && <div role="alert" className="alert">{error}</div>}
      <div className="staff-workspace">
        <section className="staff-card staff-directory" aria-label="Staff directory">
          <div className="staff-card-heading"><div><p className="staff-eyebrow">YOUR TEAM</p><h3>Staff directory</h3></div>{rows && <span className="staff-count">{rows.length} member{rows.length === 1 ? '' : 's'}</span>}</div>
          <p className="staff-helper">View account status and last sign-in, or manage access for your team.</p>
          {!rows ? <p className="staff-loading" role="status">Loading…</p> : rows.length === 0 ? (
            <div className="staff-empty"><span aria-hidden="true">👥</span><strong>No staff members yet</strong><p>Add a staff member to get started.</p></div>
          ) : (
            <div className="staff-table-wrap" role="region" aria-label="Staff table" tabIndex={0}>
              <table className="tbl staff-table"><thead><tr><th scope="col">Name</th><th scope="col">Role</th><th scope="col">Last sign-in</th><th scope="col">Status</th><th scope="col">Actions</th></tr></thead>
                <tbody>{rows.map((m) => (
                  <tr key={m.id}><td><strong className="staff-name">{m.name}</strong><div className="staff-email">{m.email}</div></td><td>{label(m.role)}</td><td>{m.lastLoginAt ? when(m.lastLoginAt) : 'Never'}</td><td><span className={'staff-status' + (m.status === 'ACTIVE' ? '' : ' off')}>{m.status === 'ACTIVE' ? 'Active' : 'Disabled'}</span></td>
                    <td><div className="staff-actions">{m.id !== myId && <>
                      {(isOwner || m.role !== 'OWNER') && <button className="btn" onClick={() => toggle(m)}>{m.status === 'ACTIVE' ? 'Disable' : 'Enable'}</button>}
                      {isOwner && <button className="btn" onClick={() => reset(m)}>Reset password</button>}</>}</div></td></tr>))}</tbody></table>
            </div>
          )}
        </section>
        <section className="staff-card staff-add">
          <div className="staff-card-heading"><div><p className="staff-eyebrow">NEW TEAM MEMBER</p><h3>Add a staff member</h3></div></div>
          <p className="staff-helper">Create an account with a role and temporary password.</p>
          <form className="staff-form" onSubmit={add} aria-label="Add staff member">
            <div className="staff-form-fields">
              <label>Name<input name="name" required maxLength={120} /></label>
              <label>Email<input name="email" type="email" required /></label>
              <label>Phone (optional)<input name="phone" inputMode="tel" /></label>
              <label>Role<select value={role} onChange={(e) => setRole(e.target.value)}>{roles.map((r) => <option key={r} value={r}>{label(r)}</option>)}</select></label>
              <label>Temporary password<PasswordInput name="password" required minLength={10} autoComplete="new-password" /></label>
              <p className="staff-password-hint">At least 10 characters.</p>
            </div>
            <div><button className="btn primary" disabled={busy}>{busy ? 'Adding…' : 'Add staff member'}</button></div>
          </form>
        </section>
      </div>
    </section>)
}

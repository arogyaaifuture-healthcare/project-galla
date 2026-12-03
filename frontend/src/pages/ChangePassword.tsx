import { PasswordInput } from '../components/ui/PasswordInput'
import { useState } from 'react'
import Logo from '../components/brand/Logo'
import { api, ApiError, type Session } from '../lib/api'

/** Shown instead of the app while the account still has a temporary password. */
export default function ChangePassword({ onDone, onLogout }: { onDone: (s: Session) => void; onLogout: () => void }) {
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); setError(null)
    if (f.get('next') !== f.get('again')) { setError('The two new passwords do not match.'); return }
    setBusy(true)
    try { onDone(await api<Session>('/auth/change-password', { method: 'POST', body: JSON.stringify({ currentPassword: f.get('current'), newPassword: f.get('next') }) })) }
    catch (err) { setError(err instanceof ApiError ? (err.details[0]?.message ?? err.message) : 'Something went wrong.') }
    finally { setBusy(false) }
  }
  return (
    <main className="app"><header className="bar"><Logo size={30} /><button className="btn" onClick={onLogout}>Sign out</button></header>
      <form className="panel stack" onSubmit={submit} aria-label="Choose a new password">
        <h2>Choose a new password</h2>
        <p>You signed in with a temporary password. Please choose your own before continuing.</p>
        {error && <div role="alert" className="alert">{error}</div>}
        <label>Temporary password<PasswordInput name="current"  autoComplete="current-password" required /></label>
        <label>New password (12+ characters)<PasswordInput name="next"  autoComplete="new-password" required minLength={12} /></label>
        <label>Repeat new password<PasswordInput name="again"  autoComplete="new-password" required minLength={12} /></label>
        <button className="btn primary" disabled={busy}>Change password</button>
      </form></main>)
}

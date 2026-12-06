import { PasswordInput } from '../components/ui/PasswordInput'
import { useState } from 'react'
import Logo from '../components/brand/Logo'
import { api, ApiError, type Session } from '../lib/api'

function PasswordForm({ onDone, temporary }: { onDone: (s: Session) => void; temporary: boolean }) {
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [success, setSuccess] = useState(false)
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault()
    if (busy) return
    const form = e.currentTarget; const f = new FormData(form); setError(null); setSuccess(false)
    if (f.get('next') !== f.get('again')) { setError('The two new passwords do not match.'); return }
    setBusy(true)
    try {
      const session = await api<Session>('/auth/change-password', { method: 'POST', body: JSON.stringify({ currentPassword: f.get('current'), newPassword: f.get('next') }) })
      if (!temporary) { form.reset(); setSuccess(true) }
      onDone(session)
    }
    catch (err) { setError(err instanceof ApiError ? (err.details[0]?.message ?? err.message) : 'Something went wrong.') }
    finally { setBusy(false) }
  }
  const minLength = temporary ? 12 : 10
  return (
    <form className={temporary ? 'panel stack' : 'workspace-card stack account-password-form'} onSubmit={submit} aria-label={temporary ? 'Choose a new password' : 'Change your password'}>
      {temporary ? <><h2>Choose a new password</h2><p>You signed in with a temporary password. Please choose your own before continuing.</p></> : <><h3>Update your password</h3><p>Confirm your current password, then choose a new one.</p></>}
      {error && <div role="alert" className="alert">{error}</div>}
      {success && <div role="status" className="ok">Your password has been changed.</div>}
      <label>{temporary ? 'Temporary password' : 'Current password'}<PasswordInput name="current" autoComplete="current-password" required /></label>
      <label>New password ({temporary ? '12+ characters' : '10–100 characters'})<PasswordInput name="next" autoComplete="new-password" required minLength={minLength} maxLength={temporary ? undefined : 100} /></label>
      <label>Repeat new password<PasswordInput name="again" autoComplete="new-password" required minLength={minLength} maxLength={temporary ? undefined : 100} /></label>
      <button className="btn primary" disabled={busy}>{busy ? 'Changing password…' : 'Change password'}</button>
    </form>)
}

export function AccountPassword({ onDone }: { onDone: (s: Session) => void }) {
  return (
    <section className="panel workspace-surface account-password-page">
      <header className="workspace-heading"><span className="workspace-mark" aria-hidden="true">🔐</span><div><p className="workspace-eyebrow">ACCOUNT SECURITY</p><h2>Change password</h2><p>Keep your account secure with a password only you know.</p></div></header>
      <div className="account-password-layout">
        <PasswordForm onDone={onDone} temporary={false} />
        <aside className="workspace-card account-password-tips">
          <h3>Security reminders</h3>
          <ul><li>Use 10–100 characters and choose a password different from your current one.</li><li>Do not share your password with anyone.</li><li>Other devices may need to sign in again after the change.</li></ul>
        </aside>
      </div>
    </section>)
}

/** Shown instead of the app while the account still has a temporary password. */
export default function ChangePassword({ onDone, onLogout }: { onDone: (s: Session) => void; onLogout: () => void }) {
  return (
    <main className="app"><header className="bar"><Logo size={30} /><button className="btn" onClick={onLogout}>Sign out</button></header>
      <PasswordForm onDone={onDone} temporary /></main>)
}

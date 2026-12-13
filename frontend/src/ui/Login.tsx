import { PasswordInput } from '../components/ui/PasswordInput'
import { useState, type FormEvent } from 'react'
import { api, ApiError, type Session } from '../lib/api'
import ForgotPassword from './ForgotPassword'
export const ROLES = ['OWNER', 'MANAGER', 'CASHIER', 'CAPTAIN', 'KITCHEN', 'RIDER', 'INVENTORY', 'ACCOUNTANT'] as const
const label = (r: string) => r.charAt(0) + r.slice(1).toLowerCase()

export default function Login({ onSession, onPlatform, initialMode = 'login' }: { onSession: (s: Session) => void; onPlatform?: () => void; initialMode?: 'login' | 'register' }) {
  const [mode, setMode] = useState<'login' | 'register'>(initialMode)
  const [role, setRole] = useState<(typeof ROLES)[number]>('OWNER')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [fields, setFields] = useState<Record<string, string>>({})
  const [pending, setPending] = useState<string | null>(null)
  const [forgot, setForgot] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    const f = new FormData(e.currentTarget)
    setBusy(true); setError(null); setFields({})
    try {
      const s = mode === 'login'
        ? await api<Session>('/auth/login', { method: 'POST', body: JSON.stringify({ email: f.get('email'), password: f.get('password'), role }) })
        : await api<Session | { status: string; message: string }>('/auth/register', { method: 'POST', body: JSON.stringify({ restaurantName: f.get('restaurantName'), ownerName: f.get('ownerName'), email: f.get('email'), password: f.get('password') }) })
      if ('accessToken' in s) onSession(s)
      else setPending(s.message)       // the super admin has to approve the restaurant first; nobody is signed in
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message)
        setFields(Object.fromEntries(err.details.map((d) => [d.field, d.message])))
      } else setError('Something went wrong. Please try again.')
    } finally { setBusy(false) }
  }

  if (forgot) return <ForgotPassword onBack={() => setForgot(false)} onDone={(e) => { setForgot(false); setMode('login'); setNotice(`Password changed for ${e}. Sign in with your new password.`) }} />

  if (pending) return (
    <section className="panel login stack" role="status" aria-label="Request received">
      <h2>Request received</h2><p>{pending}</p>
      <button type="button" className="btn" onClick={() => { setPending(null); setMode('login') }}>Back to sign in</button>
    </section>)

  return (
    <form className="panel login" onSubmit={submit} aria-label={mode === 'login' ? 'Sign in' : 'Create account'} noValidate>
      <h1>Galla</h1>
      <p className="muted">{mode === 'login' ? 'Restaurant billing that stays fast.' : 'Ask for your account. We approve new restaurants personally and email you.'}</p>
      {notice && <div role="status" className="alert info">{notice}</div>}
      {error && <div role="alert" className="alert">{error}</div>}
      {mode === 'login' && (
        <label>Sign in as
          <select value={role} onChange={(e) => setRole(e.target.value as typeof role)}>
            {ROLES.map((r) => <option key={r} value={r}>{label(r)}</option>)}
          </select></label>)}
      {mode === 'register' && (<>
        <label>Restaurant name<input name="restaurantName" required maxLength={120} /><span className="field-error">{fields.restaurantName}</span></label>
        <label>Your name<input name="ownerName" required maxLength={120} /><span className="field-error">{fields.ownerName}</span></label></>)}
      <label>Email<input name="email" type="email" autoComplete="username" required /><span className="field-error">{fields.email}</span></label>
      <label>Password<PasswordInput name="password"  autoComplete={mode === 'login' ? 'current-password' : 'new-password'} required minLength={mode === 'register' ? 10 : undefined} />
        <span className="field-error">{fields.password}</span></label>
      {mode === 'login' && <button type="button" className="link" onClick={() => { setForgot(true); setError(null); setNotice(null) }}>Forgot password?</button>}
      <button className="btn primary" type="submit" disabled={busy}>{busy ? 'Please wait…' : mode === 'login' ? 'Sign in' : 'Create account'}</button>
      <button type="button" className="btn" onClick={() => { setMode(mode === 'login' ? 'register' : 'login'); setError(null); setNotice(null); setFields({}) }}>
        {mode === 'login' ? 'New restaurant? Create an account' : 'Have an account? Sign in'}</button>
      {onPlatform && <button type="button" className="link" onClick={onPlatform}>Galla owner? Platform sign-in</button>}
    </form>)
}

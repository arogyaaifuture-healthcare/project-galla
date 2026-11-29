import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
type LoginResult = { accessToken: string | null; twoFactorRequired: boolean; challenge: string | null }
export default function PlatformLogin({ onToken, onBack }: { onToken: (token: string) => void; onBack: () => void }) {
  const [error, setError] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [challenge, setChallenge] = useState<string | null>(null)
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget); setBusy(true); setError(null)
    try {
      const r = challenge
        ? await api<LoginResult>('/platform/auth/2fa', { method: 'POST', body: JSON.stringify({ challenge, code: f.get('code') }) })
        : await api<LoginResult>('/platform/auth/login', { method: 'POST', body: JSON.stringify({ email: f.get('email'), password: f.get('password') }) })
      if (r.twoFactorRequired && r.challenge) setChallenge(r.challenge)
      else if (r.accessToken) onToken(r.accessToken)
    } catch (err) {
      if (err instanceof ApiError && err.code === 'CHALLENGE_EXPIRED') setChallenge(null)
      setError(err instanceof ApiError ? err.message : 'Something went wrong.')
    } finally { setBusy(false) }
  }
  return (
    <form className="panel login" onSubmit={submit} aria-label="Platform sign in" noValidate>
      <h1>Platform</h1><p className="muted">Galla owner sign-in</p>
      {error && <div role="alert" className="alert">{error}</div>}
      {challenge ? (
        <label>Code from your authenticator app (or a recovery code)<input name="code" inputMode="text" autoComplete="one-time-code" autoFocus required /></label>
      ) : (<>
        <label>Email<input name="email" type="email" autoComplete="username" required /></label>
        <label>Password<input name="password" type="password" autoComplete="current-password" required /></label></>)}
      <button className="btn primary" disabled={busy}>{busy ? 'Please wait…' : challenge ? 'Verify' : 'Sign in'}</button>
      <button type="button" className="btn" onClick={challenge ? () => { setChallenge(null); setError(null) } : onBack}>{challenge ? 'Start again' : 'Back to restaurant sign in'}</button>
    </form>)
}

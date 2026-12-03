import { PasswordInput } from '../components/ui/PasswordInput'
import { useState, type FormEvent } from 'react'
import { api, ApiError } from '../lib/api'
type LoginResult = { accessToken: string | null; twoFactorRequired: boolean; challenge: string | null }
type Step = 'email' | 'code' | 'password' | 'app'

/** Galla owner / support sign-in. Default: a one-time code emailed to your address. A password is still available for staff who have one. */
export default function PlatformLogin({ onToken, onBack }: { onToken: (token: string) => void; onBack: () => void }) {
  const [error, setError] = useState<string | null>(null); const [info, setInfo] = useState<string | null>(null); const [busy, setBusy] = useState(false)
  const [step, setStep] = useState<Step>('email'); const [email, setEmail] = useState(''); const [challenge, setChallenge] = useState<string | null>(null)
  const fail = (err: unknown) => setError(err instanceof ApiError ? (err.details[0]?.message ?? err.message) : 'Something went wrong.')
  const finish = (r: LoginResult) => { if (r.twoFactorRequired && r.challenge) { setChallenge(r.challenge); setStep('app') } else if (r.accessToken) onToken(r.accessToken) }
  async function sendCode(to: string) {
    setBusy(true); setError(null); setInfo(null)
    try { await api('/platform/auth/otp/request', { method: 'POST', body: JSON.stringify({ email: to }) }); setEmail(to); setStep('code'); setInfo(`If ${to} is a Galla team address, a 6-digit code is on its way. It expires in 10 minutes.`) } catch (err) { fail(err) } finally { setBusy(false) }
  }
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault(); const f = new FormData(e.currentTarget)
    if (step === 'email') { await sendCode(String(f.get('email')).trim()); return }
    setBusy(true); setError(null)
    try {
      if (step === 'code') finish(await api<LoginResult>('/platform/auth/otp/verify', { method: 'POST', body: JSON.stringify({ email, code: String(f.get('code')).trim() }) }))
      else if (step === 'app') finish(await api<LoginResult>('/platform/auth/2fa', { method: 'POST', body: JSON.stringify({ challenge, code: f.get('code') }) }))
      else finish(await api<LoginResult>('/platform/auth/login', { method: 'POST', body: JSON.stringify({ email: f.get('email'), password: f.get('password') }) }))
    } catch (err) {
      if (err instanceof ApiError && err.code === 'CHALLENGE_EXPIRED') { setChallenge(null); setStep('email') }
      fail(err)
    } finally { setBusy(false) }
  }
  const action = step === 'email' ? 'Email me a code' : step === 'code' ? 'Sign in' : step === 'app' ? 'Verify' : 'Sign in'
  return (
    <form className="panel login" onSubmit={submit} aria-label="Platform sign in" noValidate>
      <h1>Platform</h1><p className="muted">Galla team sign-in</p>
      {error && <div role="alert" className="alert">{error}</div>}
      {info && <div role="status" className="banner info">{info}</div>}
      {step === 'email' && <label>Email<input name="email" type="email" autoComplete="username" required defaultValue={email} /></label>}
      {step === 'code' && <label>6-digit code from your email<input name="code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} autoFocus required /></label>}
      {step === 'app' && <label>Code from your authenticator app (or a recovery code)<input name="code" inputMode="text" autoComplete="one-time-code" autoFocus required /></label>}
      {step === 'password' && (<><label>Email<input name="email" type="email" autoComplete="username" required defaultValue={email} /></label>
        <label>Password<PasswordInput name="password"  autoComplete="current-password" required /></label></>)}
      <button className="btn primary" disabled={busy}>{busy ? 'Please wait…' : action}</button>
      {step === 'code' && <button type="button" className="btn" disabled={busy} onClick={() => void sendCode(email)}>Send a new code</button>}
      {step === 'email' && <button type="button" className="link" onClick={() => { setStep('password'); setError(null) }}>Use a password instead</button>}
      {step === 'password' && <button type="button" className="link" onClick={() => { setStep('email'); setError(null) }}>Email me a code instead</button>}
      <button type="button" className="btn" onClick={step === 'email' ? onBack : () => { setStep('email'); setChallenge(null); setError(null); setInfo(null) }}>{step === 'email' ? 'Back to restaurant sign in' : 'Start again'}</button>
    </form>)
}

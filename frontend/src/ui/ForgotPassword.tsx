import { useState, type FormEvent } from 'react'
import { PasswordInput } from '../components/ui/PasswordInput'
import { api, ApiError } from '../lib/api'

/** Forgotten password: ask for a code by email, then enter it with a new password. */
export default function ForgotPassword({ onDone, onBack, initialEmail = '' }: { onDone: (email: string) => void; onBack: () => void; initialEmail?: string }) {
  const [step, setStep] = useState<'email' | 'code'>('email')
  const [email, setEmail] = useState(initialEmail)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [fields, setFields] = useState<Record<string, string>>({})
  const [info, setInfo] = useState<string | null>(null)

  async function ask(to: string) {
    setBusy(true); setError(null); setFields({})
    try {
      await api('/auth/password-reset/request', { method: 'POST', body: JSON.stringify({ email: to }) })
      setEmail(to); setStep('code'); setInfo(`If ${to} has a Galla account, a 6-digit code is on its way. It works for 15 minutes.`)
    } catch (err) { fail(err) } finally { setBusy(false) }
  }
  function fail(err: unknown) {
    if (err instanceof ApiError) { setError(err.message); setFields(Object.fromEntries(err.details.map((d) => [d.field, d.message]))) }
    else setError('Something went wrong. Please try again.')
  }
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    const f = new FormData(e.currentTarget)
    if (step === 'email') { await ask(String(f.get('email') ?? '').trim()); return }
    const pw = String(f.get('password') ?? '')
    if (pw !== String(f.get('again') ?? '')) { setError('The two passwords are not the same.'); return }
    setBusy(true); setError(null); setFields({})
    try {
      await api('/auth/password-reset/confirm', { method: 'POST', body: JSON.stringify({ email, code: String(f.get('code') ?? '').trim(), newPassword: pw }) })
      onDone(email)
    } catch (err) { fail(err) } finally { setBusy(false) }
  }

  return (
    <form className="panel login" onSubmit={submit} aria-label="Reset password" noValidate>
      <h1>Reset your password</h1>
      <p className="muted">{step === 'email' ? 'Enter the email you sign in with. We will send you a code.' : 'Enter the code from your email and choose a new password.'}</p>
      {info && step === 'code' && <div role="status" className="alert info">{info}</div>}
      {error && <div role="alert" className="alert">{error}</div>}
      {step === 'email' ? (
        <label>Email<input name="email" type="email" autoComplete="username" required defaultValue={email} /><span className="field-error">{fields.email}</span></label>
      ) : (<>
        <label>6-digit code<input name="code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} required /><span className="field-error">{fields.code}</span></label>
        <label>New password<PasswordInput name="password" autoComplete="new-password" required minLength={10} /><span className="field-error">{fields.newPassword}</span></label>
        <label>New password again<PasswordInput name="again" autoComplete="new-password" required minLength={10} /></label></>)}
      <button className="btn primary" type="submit" disabled={busy}>{busy ? 'Please wait…' : step === 'email' ? 'Send code' : 'Set new password'}</button>
      {step === 'code' && <button type="button" className="btn" disabled={busy} onClick={() => void ask(email)}>Send a new code</button>}
      <button type="button" className="link" onClick={onBack}>Back to sign in</button>
    </form>)
}

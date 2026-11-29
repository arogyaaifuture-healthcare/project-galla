import { useEffect, useState } from 'react'
import { Button } from './Button'
import { Modal } from './Modal'

export const MAX_WRONG = 5
export const LOCK_SECONDS = 30

/**
 * Manager override: masked 4-6 digit PIN with a touch keypad. `verify` calls POST /auth/override and resolves to the override token
 * (or throws on a wrong PIN). Five wrong attempts lock the dialog for 30 s.
 */
export function ManagerPinDialog({ verify, onApproved, onCancel }: { verify: (pin: string) => Promise<string>; onApproved: (token: string) => void; onCancel: () => void }) {
  const [pin, setPin] = useState('')
  const [wrong, setWrong] = useState(0)
  const [error, setError] = useState('')
  const [lockedFor, setLockedFor] = useState(0)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (lockedFor <= 0) return
    const t = setTimeout(() => { setLockedFor((s) => s - 1); if (lockedFor === 1) { setWrong(0); setError('') } }, 1000)
    return () => clearTimeout(t)
  }, [lockedFor])

  const locked = lockedFor > 0
  const add = (d: string) => { if (!locked && pin.length < 6) setPin(pin + d) }
  async function submit() {
    if (locked || pin.length < 4 || busy) return
    setBusy(true)
    try { onApproved(await verify(pin)) }
    catch {
      const n = wrong + 1
      setWrong(n); setPin('')
      if (n >= MAX_WRONG) { setLockedFor(LOCK_SECONDS); setError(`Too many wrong PINs. Try again in ${LOCK_SECONDS} seconds.`) } else setError('Incorrect PIN')
    } finally { setBusy(false) }
  }
  return (
    <Modal title="Manager approval" size="sm" onClose={onCancel} isForm>
      <label className="ui-field"><span className="lbl">Manager PIN</span>
        <input type="password" inputMode="numeric" autoComplete="off" maxLength={6} value={pin} disabled={locked} aria-label="Manager PIN"
          onChange={(e) => setPin(e.target.value.replace(/\D/g, '').slice(0, 6))} onKeyDown={(e) => { if (e.key === 'Enter') void submit() }} />
      </label>
      {(error || locked) && <p role="alert" className="err" style={{ margin: 0, color: 'var(--danger-text)' }}>{locked ? `Too many wrong PINs. Try again in ${lockedFor} s.` : error}</p>}
      <div className="ui-pin" aria-label="Keypad">
        {['1', '2', '3', '4', '5', '6', '7', '8', '9'].map((d) => <Button key={d} variant="secondary" disabled={locked} onClick={() => add(d)}>{d}</Button>)}
        <Button variant="ghost" disabled={locked} onClick={() => setPin(pin.slice(0, -1))} aria-label="Backspace">⌫</Button>
        <Button variant="secondary" disabled={locked} onClick={() => add('0')}>0</Button>
        <Button variant="primary" loading={busy} disabled={locked || pin.length < 4} onClick={() => void submit()}>Approve</Button>
      </div>
      <Button variant="ghost" onClick={onCancel}>Cancel</Button>
    </Modal>
  )
}

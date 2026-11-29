import { useState } from 'react'
import { Button } from './Button'
import { Modal } from './Modal'
import { Textarea } from './Field'

export const MIN_REASON = 5

/** Destructive confirmation: the button names the action ("Void bill", never "OK"); an API-required reason is a required textarea. */
export function ConfirmDialog({ title, message, verb, requireReason = false, busy = false, onConfirm, onCancel }: {
  title: string; message: string; verb: string; requireReason?: boolean; busy?: boolean
  onConfirm: (reason?: string) => void | Promise<void>; onCancel: () => void
}) {
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const short = requireReason && reason.trim().length < MIN_REASON
  return (
    <Modal title={title} size="sm" onClose={onCancel} dirty={reason.length > 0} isForm>
      <p style={{ margin: 0 }}>{message}</p>
      {requireReason && <Textarea label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} onBlur={() => setTouched(true)}
        error={touched && short ? `Enter at least ${MIN_REASON} characters` : undefined} required />}
      <div className="inline">
        <Button variant="secondary" onClick={onCancel}>Cancel</Button>
        <Button variant="danger" loading={busy} onClick={() => { setTouched(true); if (!short) void onConfirm(requireReason ? reason.trim() : undefined) }}>{verb}</Button>
      </div>
    </Modal>
  )
}

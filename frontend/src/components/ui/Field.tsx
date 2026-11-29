import { useId, useRef, useState } from 'react'
import type { InputHTMLAttributes, ReactNode, SelectHTMLAttributes, TextareaHTMLAttributes } from 'react'

type Common = { label: string; help?: string; error?: string }

function Shell({ id, label, help, error, children }: Common & { id: string; children: ReactNode }) {
  return (
    <div className="ui-field">
      <label htmlFor={id}><span className="lbl">{label}</span></label>
      {children}
      {help && !error && <span id={`${id}-help`} className="help">{help}</span>}
      {error && <span id={`${id}-err`} role="alert" className="err"><span aria-hidden="true">⚠</span> {error}</span>}
    </div>
  )
}
const describe = (id: string, help?: string, error?: string) => (error ? `${id}-err` : help ? `${id}-help` : undefined)

export function Input({ label, help, error, numeric, onBlur, ...rest }: Common & InputHTMLAttributes<HTMLInputElement> & { numeric?: boolean }) {
  const id = useId()
  const [local, setLocal] = useState<string | undefined>()
  const lastValid = useRef(String(rest.value ?? rest.defaultValue ?? ''))
  const shown = error ?? local
  return (
    <Shell id={id} label={label} help={help} error={shown}>
      <input id={id} aria-invalid={shown ? true : undefined} aria-describedby={describe(id, help, shown)} {...(numeric ? { inputMode: 'decimal' as const } : {})} {...rest}
        onChange={(e) => {
          if (numeric) {
            if (!/^\d*\.?\d*$/.test(e.target.value)) { e.target.value = lastValid.current; return } // reject non-numeric characters
            lastValid.current = e.target.value
          }
          rest.onChange?.(e)
        }}
        onBlur={(e) => { setLocal(rest.required && !e.target.value.trim() ? `${label} is required` : undefined); onBlur?.(e) }} />
    </Shell>
  )
}
export function Select({ label, help, error, children, ...rest }: Common & SelectHTMLAttributes<HTMLSelectElement>) {
  const id = useId()
  return <Shell id={id} label={label} help={help} error={error}><select id={id} aria-invalid={error ? true : undefined} aria-describedby={describe(id, help, error)} {...rest}>{children}</select></Shell>
}
export function Textarea({ label, help, error, ...rest }: Common & TextareaHTMLAttributes<HTMLTextAreaElement>) {
  const id = useId()
  return <Shell id={id} label={label} help={help} error={error}><textarea id={id} aria-invalid={error ? true : undefined} aria-describedby={describe(id, help, error)} {...rest} /></Shell>
}

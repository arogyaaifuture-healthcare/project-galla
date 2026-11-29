import type { ButtonHTMLAttributes } from 'react'

export type ButtonProps = Omit<ButtonHTMLAttributes<HTMLButtonElement>, 'disabled'> & {
  variant?: 'primary' | 'secondary' | 'ghost' | 'danger'
  size?: 'sm' | 'md' | 'lg'
  loading?: boolean
  disabled?: boolean
}

/** Loading keeps the width and blocks double submit; disabled uses aria-disabled so it stays focusable and announced. */
export function Button({ variant = 'primary', size = 'md', loading = false, disabled = false, className = '', children, onClick, type = 'button', ...rest }: ButtonProps) {
  const off = disabled || loading
  return (
    <button {...rest} type={type} aria-disabled={off || undefined} aria-busy={loading || undefined} className={`ui-btn ${variant} ${size} ${className}`}
      onClick={(e) => { if (off) { e.preventDefault(); return } onClick?.(e) }}>
      {loading && <span className="ui-spin" aria-hidden="true" />}
      <span>{children}</span>
    </button>
  )
}

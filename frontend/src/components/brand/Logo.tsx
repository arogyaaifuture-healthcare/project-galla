import { useId } from 'react'

/** The Galla mark: a serving cloche (the dome) over a gold rupee coin on a warm gradient tile. Same artwork as public/favicon.svg. */
export function LogoMark({ size = 36 }: { size?: number }) {
  const id = useId()
  return (
    <svg width={size} height={size} viewBox="0 0 64 64" role="img" aria-label="Galla" className="logo-mark">
      <defs>
        <linearGradient id={id + 'a'} x1="0" y1="0" x2="1" y2="1"><stop offset="0" stopColor="#ff7a45" /><stop offset="1" stopColor="#7c5cff" /></linearGradient>
        <linearGradient id={id + 'b'} x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="#ffe08a" /><stop offset="1" stopColor="#f5b942" /></linearGradient>
      </defs>
      <rect width="64" height="64" rx="16" fill={`url(#${id}a)`} />
      <circle cx="32" cy="14" r="3.4" fill="#fff" />
      <path d="M10 44a22 22 0 0 1 44 0z" fill="#fff" />
      <circle cx="32" cy="35" r="8.5" fill={`url(#${id}b)`} />
      <path d="M28 31.5h8M28 34h8M30 31.5c4.2 0 4.2 5 0 5l4 3.6" fill="none" stroke="#a86a00" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" />
      <rect x="6" y="47" width="52" height="5" rx="2.5" fill="#fff" />
    </svg>)
}

export default function Logo({ size = 32, name = true }: { size?: number; name?: boolean }) {
  return <span className="logo"><LogoMark size={size} />{name && <span className="logo-name">Galla</span>}</span>
}

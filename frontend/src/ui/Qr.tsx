import QRCode from 'qrcode'
import { useEffect, useState } from 'react'
/** Draws a QR code for any text (here: the UPI payment link). Never blank: shows the text link if drawing fails. */
export default function Qr({ value, size = 220, label = 'UPI payment QR code' }: { value: string; size?: number; label?: string }) {
  const [result, setResult] = useState<{ value: string; size: number; src: string | null } | null>(null)
  useEffect(() => {
    let live = true
    QRCode.toDataURL(value, { width: size * 2, margin: 2, errorCorrectionLevel: 'M' })
      .then((src) => { if (live) setResult({ value, size, src }) })
      .catch(() => { if (live) setResult({ value, size, src: null }) })
    return () => { live = false }
  }, [value, size])
  if (!result || result.value !== value || result.size !== size) return <div className="qr-skeleton" style={{ width: size, height: size }} aria-label="Loading QR code" />
  if (!result.src) return <p role="alert" className="alert">Could not draw the QR code. Use the “Open in UPI app” button instead.</p>
  return <img src={result.src} width={size} height={size} alt={label} className="qr" />
}

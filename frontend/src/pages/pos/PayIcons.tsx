import type { ReactNode } from 'react'

/** Small line icons for the Record Payment screen (decorative, so they are hidden from screen readers). */
const I = ({ children, size = 22, fill = 'none' }: { children: ReactNode; size?: number; fill?: string }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" fill={fill} stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">{children}</svg>)
export const IcCash = ({ size }: { size?: number }) => <I size={size}><rect x="2" y="6" width="20" height="12" rx="2" /><circle cx="12" cy="12" r="3" /><path d="M6 12h.01M18 12h.01" /></I>
export const IcCard = ({ size }: { size?: number }) => <I size={size}><rect x="2" y="5" width="20" height="14" rx="2" /><path d="M2 10h20M6 15h4" /></I>
export const IcUpi = ({ size }: { size?: number }) => <I size={size} fill="currentColor"><path d="M8 3l8 9-8 9 3-9z" stroke="none" /><path d="M13 3l8 9-8 9 3-9z" stroke="none" opacity=".55" /></I>
export const IcWallet = ({ size }: { size?: number }) => <I size={size}><path d="M3 7a2 2 0 0 1 2-2h12v4" /><rect x="3" y="7" width="18" height="13" rx="2" /><circle cx="16.5" cy="13.5" r="1.2" fill="currentColor" /></I>
export const IcPrinter = ({ size }: { size?: number }) => <I size={size}><path d="M6 9V3h12v6M6 18H4a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2" /><rect x="6" y="14" width="12" height="7" rx="1" /></I>
export const IcCopy = ({ size }: { size?: number }) => <I size={size}><rect x="9" y="9" width="12" height="12" rx="2" /><path d="M5 15H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v1" /></I>
export const IcBan = ({ size }: { size?: number }) => <I size={size}><circle cx="12" cy="12" r="9" /><path d="M5.6 5.6l12.8 12.8" /></I>
export const IcCheck = ({ size }: { size?: number }) => <I size={size}><path d="M5 12.5l4.5 4.5L19 7.5" /></I>
export const IcBack = ({ size }: { size?: number }) => <I size={size}><path d="M19 12H5M11 6l-6 6 6 6" /></I>
export const IcReceipt = ({ size }: { size?: number }) => <I size={size}><path d="M5 3h14v18l-3-2-2 2-2-2-2 2-2-2-3 2z" /><path d="M9 8h6M9 12h6" /></I>
export const IcRupee = ({ size }: { size?: number }) => <I size={size}><path d="M7 5h10M7 9h10M7 5c6 0 6 8 0 8h-.5l7 6" /></I>
export const IcGift = ({ size }: { size?: number }) => <I size={size}><rect x="3" y="8" width="18" height="4" rx="1" /><path d="M12 8v13M5 12v8h14v-8M12 8c-2 0-4-1-4-3s3-2 4 3zm0 0c2 0 4-1 4-3s-3-2-4 3z" /></I>
export const IcPeople = ({ size }: { size?: number }) => <I size={size}><circle cx="9" cy="8" r="3" /><path d="M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6" /><circle cx="17" cy="9" r="2.3" /><path d="M16 14.2c3 .3 5 2.5 5 5.8" /></I>
export const IcDoc = ({ size }: { size?: number }) => <I size={size}><path d="M6 3h8l4 4v14H6z" /><path d="M14 3v4h4M9 12h6M9 16h6" /></I>
export const IcUtensils = ({ size }: { size?: number }) => <I size={size}><path d="M6 3v8M4 3v5a2 2 0 0 0 4 0V3M6 11v10M17 3c-2 2-2.5 5-2.5 8H17v10M17 3v8" /></I>
export const IcInfo = ({ size }: { size?: number }) => <I size={size}><circle cx="12" cy="12" r="9" /><path d="M12 11v6M12 7.5v.01" /></I>
export const IcPencil = ({ size }: { size?: number }) => <I size={size}><path d="M4 20l1-4L16.5 4.5a2 2 0 0 1 3 3L8 19z" /></I>
export const IcWhatsApp = ({ size }: { size?: number }) => <I size={size}><path d="M4 20l1.3-4.2A8 8 0 1 1 8.4 19z" /><path d="M9 9c0 3.5 2.5 6 6 6l1.2-1.4-2-1-1 .8c-1-.4-1.8-1.200-2.200-2.200l.8-1-1-2z" /></I>

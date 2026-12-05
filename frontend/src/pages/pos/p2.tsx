import type { ReactNode } from 'react'

/** Small inline icons for the order screen, so it needs no image files. */
const svg = (children: ReactNode, size = 20) => <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">{children}</svg>
export const SearchIcon = () => svg(<><circle cx="11" cy="11" r="7" /><path d="m20 20-3.5-3.5" /></>, 22)
export const ClocheIcon = () => <svg width="48" height="48" viewBox="0 0 48 48" aria-hidden="true" focusable="false">
  <path d="M7 32h34v3H7zM10 36h28v3H10z" fill="#79502e" />
  <path d="M11 30a13 13 0 0 1 26 0z" fill="#a96c35" stroke="#674222" strokeWidth="1.5" />
  <path d="M14 29a10 10 0 0 1 20 0z" fill="#c58743" />
  <circle cx="24" cy="12" r="3" fill="#8f5a2a" />
  <path d="M27 11c4-5 8-5 10-4-1 5-4 8-10 7" fill="#78a943" />
  <path d="M22 11c-3-4-7-4-9-3 1 4 4 7 9 7" fill="#8ab84f" />
</svg>
export const BellIcon = () => svg(<><path d="M18 8a6 6 0 1 0-12 0c0 7-3 8-3 8h18s-3-1-3-8" /><path d="M13.7 20a2 2 0 0 1-3.4 0" /></>, 24)
export const UserIcon = () => svg(<><circle cx="12" cy="8" r="4.2" fill="currentColor" stroke="none" /><path d="M4 21c0-4.4 3.6-7 8-7s8 2.6 8 7" fill="currentColor" stroke="none" /></>, 30)
export const GridIcon = () => <svg width="26" height="26" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false"><rect x="3" y="3" width="8" height="8" rx="2" /><rect x="13" y="3" width="8" height="8" rx="2" /><rect x="3" y="13" width="8" height="8" rx="2" /><rect x="13" y="13" width="8" height="8" rx="2" /></svg>
export const StarIcon = () => <svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false"><path d="m12 2.5 2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4l-5.9 3.1 1.2-6.5L2.5 9.4l6.6-.9z" /></svg>
export const ListIcon = () => svg(<><path d="M9 6h12M9 12h12M9 18h12" /><path d="M3.5 6h.01M3.5 12h.01M3.5 18h.01" strokeWidth="3" /></>, 18)
export const CartIcon = () => svg(<><circle cx="9" cy="20" r="1.5" /><circle cx="18" cy="20" r="1.5" /><path d="M2 3h3l2.6 12.2a2 2 0 0 0 2 1.6h7.6a2 2 0 0 0 2-1.5L21 8H6" /></>, 30)
export const TrashIcon = () => svg(<><path d="M3 6h18" /><path d="M8 6V4h8v2" /><path d="M6 6l1 14h10l1-14" /><path d="M10 11v6M14 11v6" /></>, 22)
export const ArrowIcon = () => svg(<><path d="M5 12h14" /><path d="m13 6 6 6-6 6" /></>, 22)
export const CardIcon = () => svg(<><rect x="2.5" y="5" width="19" height="14" rx="2.5" fill="currentColor" stroke="none" /><path d="M2.5 10h19" stroke="#fff" /></>, 26)
export const ChevronIcon = () => svg(<path d="m6 9 6 6 6-6" />, 18)
export const PlusIcon = () => svg(<path d="M12 5v14M5 12h14" strokeWidth="3" />, 20)
export const CrownIcon = () => <svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false"><path d="M3 8l4.5 4L12 5l4.5 7L21 8l-2 11H5z" /></svg>
export const LeafIcon = () => <svg width="26" height="26" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" focusable="false"><path d="M20 3C9 3 4 9 4 15c0 1.5.4 2.8 1 3.8C6 12 11 8 16 7c-5 2-9 6-10 12 1 .8 2.4 1.2 4 1.2 6 0 11-5 10-17.2z" /></svg>
export const ChefIcon = () => <svg width="44" height="44" viewBox="0 0 48 48" fill="none" stroke="#2f7d32" strokeWidth="2.4" strokeLinejoin="round" aria-hidden="true" focusable="false"><path d="M14 22a7 7 0 0 1 2.5-13.4A8.5 8.5 0 0 1 24 4a8.5 8.5 0 0 1 7.5 4.6A7 7 0 0 1 34 22v14H14z" /><path d="M14 30h20" /><path d="M20 36v-4M28 36v-4M24 36v-4" /></svg>
/** The fork (green) and spoon (orange) mark. */
export const Brand = () => <svg width="54" height="54" viewBox="0 0 54 54" aria-hidden="true" focusable="false"><g fill="#5bb43a"><rect x="9" y="8" width="3.6" height="14" rx="1.8" /><rect x="15" y="8" width="3.6" height="14" rx="1.8" /><rect x="21" y="8" width="3.6" height="14" rx="1.8" /><path d="M9 20h15.6c0 6-3 8-7.8 8S9 26 9 20z" /><rect x="14.3" y="26" width="5.4" height="22" rx="2.7" /></g><g fill="#f08a2c"><ellipse cx="40" cy="17" rx="7" ry="10" /><rect x="37.3" y="25" width="5.4" height="23" rx="2.7" /></g></svg>

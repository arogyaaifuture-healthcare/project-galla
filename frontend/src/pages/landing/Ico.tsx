/** A few small line icons for the landing page. Decorative: every one is hidden from screen readers (the words beside it say the same). */
const PATHS: Record<string, string> = {
  home: 'M3 11l9-8 9 8v9a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z',
  star: 'M12 2.5l2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4 6.1 20.5l1.2-6.5L2.5 9.4l6.6-.9z',
  play: 'M7 4.5v15l13-7.5z',
  tag: 'M3 12.2V4a1 1 0 0 1 1-1h8.2a1 1 0 0 1 .7.3l8 8a1 1 0 0 1 0 1.4l-8.2 8.2a1 1 0 0 1-1.4 0l-8-8a1 1 0 0 1-.3-.7zM7.5 7.5h.01',
  users: 'M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM2.5 20c0-3.3 2.9-5.5 6.5-5.5s6.5 2.2 6.5 5.5zM16.5 11a3 3 0 1 0-.8-5.9M17.5 14.7c2.4.4 4 2.1 4 5.3h-4',
  mail: 'M3.5 5.5h17a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1h-17a1 1 0 0 1-1-1v-11a1 1 0 0 1 1-1zM3 7l9 6.5L21 7',
  phone: 'M6.6 3h3l1.6 4.2-2 1.4a11 11 0 0 0 5.2 5.2l1.4-2L20 13.4v3a2 2 0 0 1-2.2 2A15.5 15.5 0 0 1 4.6 5.2 2 2 0 0 1 6.6 3z',
  user: 'M12 12a4.2 4.2 0 1 0 0-8.4 4.2 4.2 0 0 0 0 8.4zM4 21c0-4 3.6-6.5 8-6.5s8 2.5 8 6.5z',
  bolt: 'M13.5 2L5 13.5h6L10 22l9-12h-6z',
  shield: 'M12 2.5l8 3v6c0 5-3.4 8.7-8 10-4.6-1.3-8-5-8-10v-6zM8.3 12l2.6 2.6 4.8-5',
  rocket: 'M14 4c3.5-.6 6 .1 6 .1s.7 2.500.1 6c-.5 2.700-2.400 4.900-5.200 6.700L12 19l-1-3-3-1 2.200-2.900C11.100 9.900 13 4.700 14 4zM9 17c-1.500 0-3 1.500-3 4 2.500 0 4-1.500 4-3M15.500 8.500h.01',
  wifi: 'M2.5 9a14 14 0 0 1 19 0M5.5 12.500a9.500 9.500 0 0 1 13 0M8.500 16a5 5 0 0 1 7 0M12 19.500h.01',
  check: 'M4 12.500l5 5L20 6.500',
  close: 'M5 5l14 14M19 5L5 19',
  left: 'M15 4l-8 8 8 8',
  right: 'M9 4l8 8-8 8',
  question: 'M9.200 9a3 3 0 1 1 4.300 2.700c-.9.500-1.500 1.200-1.500 2.300M12 17.500h.01',
}
const FILLED = new Set(['home', 'star', 'play', 'bolt', 'user'])
export default function Ico({ name, size = 20 }: { name: keyof typeof PATHS | string; size?: number }) {
  const filled = FILLED.has(name)
  return <svg className="ico" width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" focusable="false" fill={filled ? 'currentColor' : 'none'} stroke="currentColor" strokeWidth={filled ? 1 : 2} strokeLinecap="round" strokeLinejoin="round"><path d={PATHS[name] ?? PATHS.star} /></svg>
}

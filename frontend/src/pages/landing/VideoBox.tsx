/** A video from a file (.mp4/.webm) or a YouTube link. Nothing loads until the visitor presses play (files use preload="none"; YouTube loads on a click). */
import { useEffect, useRef, useState } from 'react'
import Ico from './Ico'

const youtubeId = (u: string) => u.match(/(?:youtu\.be\/|youtube\.com\/(?:watch\?v=|embed\/|shorts\/))([\w-]{11})/)?.[1] ?? null

export default function VideoBox({ src, title, poster, autoPlay }: { src: string; title: string; poster?: string; autoPlay?: boolean }) {
  const [on, setOn] = useState(false)
  const ref = useRef<HTMLVideoElement>(null)
  const yt = youtubeId(src)
  // Opened from the "Watch Demo" button, the click is the visitor's go-ahead, so play at once. If the browser still refuses, the play button is there.
  useEffect(() => { if (autoPlay && !yt) ref.current?.play?.()?.catch(() => undefined) }, [autoPlay, yt, src])
  if (!yt) return <video ref={ref} className="vid" src={src} poster={poster} controls preload={autoPlay ? 'auto' : 'none'} playsInline aria-label={title} />
  return on
    ? <iframe className="vid" title={title} src={`https://www.youtube-nocookie.com/embed/${yt}?autoplay=1&rel=0`} allow="autoplay; encrypted-media; picture-in-picture" allowFullScreen />
    : <button type="button" className="vid vid-poster" onClick={() => setOn(true)} aria-label={`Play video: ${title}`}><span><Ico name="play" size={34} /></span></button>
}

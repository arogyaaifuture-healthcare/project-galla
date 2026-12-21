import { useEffect, useRef, useState } from 'react'
import { announcement, rememberVoice, speak, stopSpeaking, voiceSupported, voiceWanted } from '../lib/voice'

/** Top-bar switch: Galla says new online orders and ready items out loud. Remembered on this device; the first tap is also what lets the browser speak. */
export default function VoiceAlerts({ online, ready }: { online: number; ready: number }) {
  const [on, setOn] = useState(() => voiceSupported() && voiceWanted())
  const last = useRef({ online, ready })
  useEffect(() => {
    const prev = last.current; last.current = { online, ready }
    if (!on) return
    const say = announcement(prev, { online, ready })
    if (say) speak(say)
  }, [on, online, ready])
  if (!voiceSupported()) return null
  function toggle() {
    if (on) { stopSpeaking(); rememberVoice(false); setOn(false); return }
    rememberVoice(true); setOn(true); speak('Voice alerts are on.')
  }
  return <div className="sh-sound">
    <button className="sh-sound-button" type="button" aria-pressed={on} title="Galla speaks new online orders and ready items while this app is open and the screen is awake." onClick={toggle}>
      <span aria-hidden="true">{on ? '🗣️' : '🤐'}</span> <span>Voice {on ? 'on' : 'off'}</span>
    </button>
  </div>
}

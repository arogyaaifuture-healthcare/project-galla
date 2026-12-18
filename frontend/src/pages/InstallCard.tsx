import { useState } from 'react'
import { installApp, useInstallState } from '../lib/installPrompt'

/** Settings: install Galla as an app (own window, opens from the desktop or home screen, and opens without internet once visited). */
export default function InstallCard() {
  const state = useInstallState()
  const [note, setNote] = useState<string | null>(null)
  return (
    <section className="panel" aria-label="Install the app">
      <h2>Install the app</h2>
      {state === 'installed' && <p>Galla is installed on this device.</p>}
      {state === 'can-install' && <p><button className="btn primary" onClick={() => void installApp().then((r) => setNote(r === 'accepted' ? 'Installing…' : r === 'dismissed' ? 'Not installed. You can install any time from here.' : 'Install is not available right now.'))}>Install Galla</button></p>}
      {state === 'ios' && <p>On iPhone or iPad: open this page in Safari, tap the Share button, then choose “Add to Home Screen”.</p>}
      {state === 'manual' && <p>If no Install button appears here, your browser has not offered it yet. In Chrome or Edge, open the browser menu and choose “Install Galla” (or “Install app”). Use the address you normally sign in at, and open a few pages once while online. Installing needs a secure (https) address.</p>}
      {note && <p role="status">{note}</p>}
    </section>
  )
}

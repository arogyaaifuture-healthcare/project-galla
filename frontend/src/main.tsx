import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './styles/tokens.css'
import './index.css'
import './components/ui/ui.css'
import './styles/polish.css'
import './styles/responsive.css'
import './pages/pos/pos.css'
import App from './App'
import { registerServiceWorker } from './lib/serviceWorker'
import { captureInstallPrompt } from './lib/installPrompt'
createRoot(document.getElementById('root')!).render(<StrictMode><App /></StrictMode>)
captureInstallPrompt()
registerServiceWorker()

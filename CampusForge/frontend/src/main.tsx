import { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import './styles.css'
function App() {
  const [status, setStatus] = useState('Checking connection…')
  useEffect(() => {
    const controller = new AbortController()
    fetch('/actuator/health', { signal: controller.signal }).then(async r => {
      if (!r.ok) throw new Error('Backend unavailable')
      const data = await r.json()
      setStatus(data.status === 'UP' ? 'Backend and database connected' : 'Backend unavailable')
    }).catch(() => { if (!controller.signal.aborted) setStatus('Backend unavailable') })
    return () => controller.abort()
  }, [])
  return <main className="min-h-screen bg-slate-950 text-white grid place-items-center p-6"><section className="max-w-lg w-full rounded-2xl border border-slate-700 bg-slate-900 p-10"><p className="text-emerald-400 font-semibold">CampusForge</p><h1 className="text-4xl font-bold mt-4">Build together.</h1><p className="text-slate-300 mt-4">Student collaboration, project discovery and team formation.</p><p role="status" className="mt-8 text-sm border-t border-slate-700 pt-4">{status}</p></section></main>
}
createRoot(document.getElementById('root')!).render(<App />)

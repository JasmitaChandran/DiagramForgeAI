import { StrictMode, lazy, Suspense, useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClientProvider } from '@tanstack/react-query'
import '@xyflow/react/dist/style.css'
import './style.css'
import './app.css'
import './guidance.css'
import { Tooltips } from './Tooltips'
import { cache, useApp, ask, set, logout } from './state'
import { Busy, Feedback, Modal } from './common'
import Landing, { Auth } from './Landing'

const Platform = lazy(() => import('./Platform'))
const Workspace = lazy(() => import('./Workspace'))
const current = () => location.hash.slice(2)
function App() {
  const [route, navigate] = useState(current)
  const session = useApp((s) => s.session),
    dark = useApp((s) => s.dark)
  const [expired, expire] = useState(false)
  useEffect(() => {
    document.documentElement.dataset.theme = dark ? 'dark' : 'light'
  }, [dark])
  useEffect(() => {
    expire(false)
    if (!session) return
    const id = setTimeout(() => expire(true), Math.max(0, session.expires - Date.now()))
    return () => clearTimeout(id)
  }, [session])
  useEffect(() => {
    const handle = async () => {
      const next = current()
      if (useApp.getState().dirty && route !== next) {
        if (!(await ask('You have unsaved edits. Leaving this architecture will discard them.'))) {
          history.replaceState(null, '', '#/' + route)
          return
        }
        set({ dirty: false })
      }
      navigate(next)
    }
    const unload = (e: BeforeUnloadEvent) => {
      if (useApp.getState().dirty) {
        e.preventDefault()
        e.returnValue = true
      }
    }
    window.addEventListener('hashchange', handle)
    window.addEventListener('beforeunload', unload)
    if (route === 'features' || route === 'stack') document.getElementById(route)?.scrollIntoView()
    else window.scrollTo(0, 0)
    return () => {
      window.removeEventListener('hashchange', handle)
      window.removeEventListener('beforeunload', unload)
    }
  }, [route])
  const [routePage, p = '', a = '', branch = 'main'] = route.split('/')
  const page = routePage === 'rag' ? 'compliance' : routePage
  useEffect(() => {
    const pages: Record<string, string> = {
      login: 'Log in',
      register: 'Register',
      dashboard: 'Dashboard',
      editor: 'Workspace',
      compliance: 'Requirements compliance',
      modify: 'Modify with AI',
      ground: 'Evidence changes',
      generate: 'Generate architecture',
      knowledge: 'Knowledge base',
      compare: 'Comparison',
      history: 'Version history',
      drift: 'Architecture drift',
      workflows: 'Request flows',
      decisions: 'Decision records',
      health: 'Health report',
      simulation: 'Failure simulation',
      documentation: 'Documentation',
      settings: 'Settings',
      platform: 'Service map',
    }
    document.title = (pages[page] || 'Visual architecture workspace') + ' · DiagramForge AI'
  }, [page])
  return (
    <Suspense fallback={<Busy />}>
      {['', 'features', 'stack'].includes(page) ? (
        <Landing />
      ) : page === 'platform' ? (
        <Platform />
      ) : !session ? (
        <Auth key={page === 'register' ? 'register' : 'login'} register={page === 'register'} />
      ) : (
        <Workspace key={route} page={page} project={p} architecture={a} branch={branch} />
      )}
      {session && expired && (
        <Modal heading="Session expired" close={() => expire(false)}>
          <p>Export unsaved work before leaving the editor. A new login is required to save.</p>
          <div className="row end">
            <button className="btn" onClick={() => expire(false)}>
              Return to page
            </button>
            <button
              className="btn primary"
              onClick={async () => {
                if (!useApp.getState().dirty || (await ask('Discard unsaved changes and sign in again?')))
                  logout()
              }}
            >
              Log in again
            </button>
          </div>
        </Modal>
      )}
      <Feedback />
    </Suspense>
  )
}
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={cache}>
      <App />
      <Tooltips />
    </QueryClientProvider>
  </StrictMode>,
)

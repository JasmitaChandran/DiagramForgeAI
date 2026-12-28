import { lazy, Suspense, useState } from 'react'
import { useQueries } from '@tanstack/react-query'
import { ArrowRight, Check, Clipboard, List, Monitor, Network, RefreshCw } from 'lucide-react'
import '@xyflow/react/dist/style.css'
import './platform.css'
import { Glyph, Status } from './badges'
import { checkService, pathFor, services, useSelection, type Id, type Probe } from './services'

const ServiceMap = lazy(() => import('./ServiceMap'))

function Inspector({ probes }: { probes: Record<Id, Probe> }) {
  const { id, select } = useSelection()
  const service = services.find((service) => service.id === id)!
  const { state, version } = probes[id]
  const [copy, setCopy] = useState('')
  const path = pathFor(id)
  async function copyPath() {
    try {
      await navigator.clipboard.writeText(path)
      setCopy('Copied')
    } catch {
      setCopy('Select the path to copy it manually.')
    }
    setTimeout(() => setCopy(''), 2500)
  }
  return (
    <aside aria-label="Service details">
      <div className="eyebrow">Service details</div>
      <div className="flex items-center gap-3 mt-6 mb-3">
        <Glyph service={service} />
        <h2>{service.title}</h2>
      </div>
      <p>{service.description}</p>
      <dl>
        <div>
          <dt>Status</dt>
          <dd>
            <Status state={state} />
          </dd>
        </div>
        <div>
          <dt>Version</dt>
          <dd>{version ?? '—'}</dd>
        </div>
        <div>
          <dt>Default port</dt>
          <dd>{service.port}</dd>
        </div>
        <div>
          <dt>Stack</dt>
          <dd>{service.stack}</dd>
        </div>
      </dl>
      <section>
        <h3>Status endpoint</h3>
        <div className="endpoint flex items-center gap-2">
          <b>GET</b>
          <code>{path}</code>
          <button className="ml-auto p-1" aria-label="Copy path" data-tip="Copy the service path to the clipboard." onClick={copyPath}>
            {copy === 'Copied' ? <Check size={16} /> : <Clipboard size={16} />}
          </button>
        </div>
        <span role="status">{copy}</span>
      </section>
      <section>
        <h3>{id === 'gateway' ? 'Routes to' : 'Reached through'}</h3>
        {services
          .filter((s) => (id === 'gateway') !== (s.id === 'gateway'))
          .map((s) => (
            <button key={s.id} className="route-link flex items-center gap-3" onClick={() => select(s.id)}>
              <Glyph service={s} />
              {s.title}
              <ArrowRight size={16} className="ml-auto" />
            </button>
          ))}
      </section>
    </aside>
  )
}

export default function Platform() {
  const [map, setMap] = useState(true)
  const { id, select } = useSelection()
  const checks = useQueries({
    queries: services.map((service) => ({
      queryKey: ['status', service.id],
      queryFn: () => checkService(service),
      retry: false,
      refetchInterval: 30_000,
      refetchOnWindowFocus: true,
    })),
  })
  const probes = Object.fromEntries(
    services.map(({ id }, index) => {
      const result = checks[index]
      return [
        id,
        {
          state: result.isPending ? 'Checking' : result.isSuccess ? 'Online' : 'Unreachable',
          version: result.isSuccess ? result.data : undefined,
        },
      ]
    }),
  ) as Record<Id, Probe>
  const online = checks.filter((result) => result.isSuccess).length
  const busy = checks.some((result) => result.isFetching)
  return (
    <div className="platform">
      <header className="flex items-center">
        <a href="#/" className="brand flex items-center">
          <img src="/forge.svg" width="33" alt="" />
          DiagramForge <span>AI</span>
        </a>
        <nav className="flex h-full">
          <button aria-pressed={map} onClick={() => setMap(true)}>
            <Network size={17} />
            Service map
          </button>
          <button aria-pressed={!map} onClick={() => setMap(false)}>
            <List size={18} />
            Endpoints
          </button>
        </nav>
        <div className="local ml-auto flex items-center gap-2">
          <Monitor size={16} />
          Local environment
        </div>
      </header>
      <div className="toolbar flex items-center justify-between">
        <div>
          <h1>Platform architecture</h1>
          <p>
            4 services <span>·</span> 3 routes <span>·</span> {online} online
          </p>
        </div>
        <button
          className="refresh flex items-center gap-2"
          disabled={busy}
          onClick={() => checks.forEach((check) => void check.refetch())}
        >
          <RefreshCw size={15} className={busy ? 'animate-spin' : ''} /> Refresh
        </button>
      </div>
      <main>
        {map ? (
          <div className="canvas">
            <Suspense fallback={null}>
              <ServiceMap probes={probes} />
            </Suspense>
          </div>
        ) : (
          <div className="endpoints">
            {services.map((s) => (
              <button key={s.id} aria-pressed={id === s.id} onClick={() => select(s.id)}>
                <Glyph service={s} />
                <div>
                  <strong>{s.title}</strong>
                  <code>GET {pathFor(s.id)}</code>
                </div>
                <Status state={probes[s.id].state} />
              </button>
            ))}
          </div>
        )}
        <Inspector key={id} probes={probes} />
      </main>
    </div>
  )
}

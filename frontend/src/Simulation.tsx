import { useState, type ReactNode } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ReactFlowProvider } from '@xyflow/react'
import { Play, GitCompare, ShieldCheck, Route } from 'lucide-react'
import { type Architecture, type Version, type Graph, title } from './graph'
import { api, resource } from './state'
import { Busy, Failure } from './common'
import { Board } from './Board'
import { Explain } from './Explain'
import './editor.css'

export const targets = {
  SERVICE_OUTAGE: [
    'MICROSERVICE',
    'API_GATEWAY',
    'AUTH_SERVICE',
    'WORKER',
    'LOAD_BALANCER',
    'CONTAINER',
    'CUSTOM',
  ],
  DATABASE_OUTAGE: ['DATABASE'],
  BROKER_OUTAGE: ['MESSAGE_BROKER'],
  CACHE_OUTAGE: ['CACHE'],
  NETWORK_TIMEOUT: [],
  INCREASED_LATENCY: [],
  EXTERNAL_API_OUTAGE: ['EXTERNAL_API'],
} as Record<string, string[]>
const states = ['OPERATIONAL', 'DEGRADED', 'UNAVAILABLE', 'UNKNOWN']
type Scenario = { kind: string; targetId: string; scope: string; addedLatencyMs?: number }
type Effect = {
  id: string
  state: string
  explanation: string
  recommendation: string
  causes?: string[]
  affectedNodeId?: string
  impact?: string
  recovery?: string[]
}
type Run = {
  versionId: string
  applicable: boolean
  nodes: Effect[]
  edges: Effect[]
  workflows: { name: string; state: string }[]
  passes: number
}
type Output = { runs: Run[]; scenario: Scenario }
type Input = { versionId: string; compareVersionId?: string; scenario: Scenario }

function label(g: Graph, id: string): string {
  const node = (key: string) => g.nodes.find((n) => n.id === key)?.displayName || key.slice(0, 8)
  const e = g.edges.find((e) => e.id === id)
  return e ? node(e.sourceNodeId) + ' → ' + node(e.targetNodeId) + ' · ' + e.protocol : node(id)
}
function Badge({ state }: { state: string }) {
  return <span className={'assessment-chip ' + state}>{title(state)}</span>
}
function Diagram({ version, serial, run }: { version: Version; serial: number; run?: Run }) {
  const highlights = Object.fromEntries(
    [...(run?.nodes || []), ...(run?.edges || [])].map((e) => [e.id, e.state]),
  )
  return (
    <article className="card assessment-canvas">
      <header className="row spread">
        <h3>Version {serial}</h3>
        <small>
          {version.id.slice(0, 8)} · {version.graph.nodes.length} components
        </small>
      </header>
      <div className="scenario-board" aria-label={'Version ' + serial + ' diagram'}>
        <ReactFlowProvider>
          <Board
            disabled
            graph={version.graph}
            selection={[]}
            select={() => {}}
            change={() => {}}
            highlights={highlights}
            vertical={version.graph.canvas.layout === 'TOP_TO_BOTTOM'}
          />
        </ReactFlowProvider>
      </div>
      {run &&
        (run.applicable ? (
          <footer className="row flex-wrap">
            {states.map((s) => (
              <span key={s} className={'state-count ' + s}>
                {run.nodes.filter((n) => n.state === s).length} {title(s)}
              </span>
            ))}
          </footer>
        ) : (
          <p role="status">
            The target is absent or has a different type in this version. Comparison is unavailable.
          </p>
        ))}
    </article>
  )
}

function Details({
  run,
  model,
  version,
  scenario,
  serial,
}: {
  run: Run
  model: Architecture
  version: Version
  scenario: Scenario
  serial: number
}) {
  const g = version.graph
  const affected = [...run.nodes, ...run.edges]
    .filter((e) => e.state !== 'OPERATIONAL')
    .sort((a, b) => Number(b.id === scenario.targetId) - Number(a.id === scenario.targetId))
  return (
    <section className="card run-details">
      <header className="row spread">
        <h2>Version {serial} impact</h2>
        <small>{run.passes} propagation passes</small>
      </header>
      <h3 className="row">
        <Route />
        Business workflows
      </h3>
      {run.workflows.length ? (
        run.workflows.map((w) => (
          <p key={w.name}>
            <Badge state={w.state} /> {w.name}
            {w.state === 'UNAVAILABLE' ? ' · Blocked' : ''}
          </p>
        ))
      ) : (
        <p>Unknown · Assign a business workflow to a component or connection to assess it.</p>
      )}
      <h3>Components and connections</h3>
      {affected.map((e) => {
        const alt = g.edges.find((x) => x.id === e.id)?.semantics?.alternativeEdgeId
        return (
          <details key={e.id} open={e.id === scenario.targetId} className="sim-effect">
            <summary>
              <span>
                <Badge state={e.state} /> <strong>{label(g, e.id)}</strong>
              </span>
            </summary>
            <div className="column">
              {e.impact && e.affectedNodeId && (
                <small>
                  Impact on {label(g, e.affectedNodeId)} · {title(e.impact)}
                </small>
              )}
              {e.causes?.map((id) => (
                <small key={id}>Via {label(g, id)}</small>
              ))}
              <p>{e.explanation}</p>
              {alt && (
                <p>
                  Alternative route · {label(g, alt)} ·{' '}
                  {title(run.edges.find((x) => x.id === alt)?.state || 'UNKNOWN')}
                </p>
              )}
              {e.recovery?.map((text) => (
                <p key={text}>{text}</p>
              ))}
              <p>
                <strong>Mitigation</strong> · {e.recommendation}
              </p>
              <Explain
                model={model}
                request={{ kind: 'SIMULATION', versionId: version.id, scenario, elementId: e.id }}
              />
            </div>
          </details>
        )
      })}
    </section>
  )
}

function Difference({ a, b, first, second }: { a: Run; b: Run; first: Version; second: Version }) {
  const left = new Map([...a.nodes, ...a.edges].map((e) => [e.id, e.state]))
  const right = new Map([...b.nodes, ...b.edges].map((e) => [e.id, e.state]))
  const ids = Array.from(new Set([...left.keys(), ...right.keys()])).filter(
    (id) => left.get(id) !== right.get(id),
  )
  return (
    <section className="card scenario-diff">
      <h3 className="row">
        <GitCompare />
        State changes between versions
      </h3>
      {!ids.length && <p>No component or link state changed.</p>}
      {ids.map((id) => (
        <div key={id} className="row spread flex-wrap">
          <span>{label(left.has(id) ? first.graph : second.graph, id)}</span>
          <span>
            <Badge state={left.get(id) || 'ABSENT'} /> → <Badge state={right.get(id) || 'ABSENT'} />
          </span>
        </div>
      ))}
    </section>
  )
}

export function Simulation({
  model,
  versions,
  older,
}: {
  model: Architecture
  versions: Version[]
  older: ReactNode
}) {
  const path = resource(model.projectId, model.id) + '/simulate'
  const [first, selectFirst] = useState(0),
    [second, selectSecond] = useState(-1)
  const [kind, selectKind] = useState('SERVICE_OUTAGE'),
    [scope, selectScope] = useState('COMPONENT')
  const [target, selectTarget] = useState(''),
    [latency, setLatency] = useState('500')
  const [input, setInput] = useState<Input>()
  const g = versions[first].graph
  const link = targets[kind].length === 0
  const options = link ? g.edges : g.nodes.filter((n) => targets[kind].includes(n.componentType))
  const chosen = options.find((e) => e.id === target)?.id || options[0]?.id || ''
  const report = useQuery({
    queryKey: [path, input],
    enabled: !!input,
    queryFn: () => api<Output>(path, 'POST', input),
  })
  const result = report.data
  const show = second === -1 ? [first] : [first, second]
  const serial = (index: number) => model.branch.revision + 1 - index
  const versionsList = versions.map((v, i) => (
    <option key={v.id} value={i}>
      v{serial(i)} · {v.id.slice(0, 8)}
    </option>
  ))
  return (
    <div className="assessment column">
      <form
        className="card scenario-form column"
        onChange={() => setInput(undefined)}
        onSubmit={(e) => {
          e.preventDefault()
          setInput({
            versionId: versions[first].id,
            compareVersionId: versions[second]?.id,
            scenario: {
              kind,
              targetId: chosen,
              scope: link ? 'COMPONENT' : scope,
              ...(kind === 'INCREASED_LATENCY' ? { addedLatencyMs: Number(latency) } : {}),
            },
          })
        }}
      >
        <div className="row spread flex-wrap">
          <h2>What if…</h2>
          <small className="row">
            <ShieldCheck />
            Read-only model · No live traffic
          </small>
        </div>
        <div className="scenario-fields">
          <label>
            Failure scenario
            <select
              value={kind}
              onChange={(e) => {
                selectKind(e.target.value)
                selectTarget('')
              }}
            >
              {Object.keys(targets).map((k) => (
                <option key={k} value={k}>
                  {title(k)}
                </option>
              ))}
            </select>
          </label>
          <label>
            {link ? 'Affected connection' : 'Affected component'}
            <select required value={chosen} onChange={(e) => selectTarget(e.target.value)}>
              {!options.length && <option value="">No eligible targets</option>}
              {options.map((t) => (
                <option key={t.id} value={t.id}>
                  {label(g, t.id)} · {t.id.slice(0, 6)}
                </option>
              ))}
            </select>
          </label>
          {!link && (
            <label>
              Failure scope
              <select value={scope} onChange={(e) => selectScope(e.target.value)}>
                <option value="COMPONENT">Whole component</option>
                <option value="REPLICA">One replica</option>
              </select>
            </label>
          )}
          {kind === 'INCREASED_LATENCY' && (
            <label>
              Added latency (ms)
              <input
                type="number"
                min={1}
                max={3600000}
                required
                value={latency}
                onChange={(e) => setLatency(e.target.value)}
              />
            </label>
          )}
        </div>
        <div className="row flex-wrap scenario-versions">
          <label>
            Saved version
            <select
              value={first}
              onChange={(e) => {
                selectFirst(+e.target.value)
                if (second === +e.target.value) selectSecond(-1)
              }}
            >
              {versionsList}
            </select>
          </label>
          <label>
            Compare with
            <select value={second} onChange={(e) => selectSecond(+e.target.value)}>
              <option value={-1}>Single version</option>
              {versionsList.filter((_, i) => i !== first)}
            </select>
          </label>
          {older}
          <button className="btn primary" disabled={!chosen || report.isFetching}>
            <Play />
            Run simulation
          </button>
        </div>
        {!chosen && (
          <small>No matching target on this graph. Select a different scenario or saved version.</small>
        )}
        {versions.length === 1 && !model.version.parentId && (
          <small>Save another revision to compare the same fault across versions.</small>
        )}
      </form>
      {report.isFetching && <Busy text="Tracing dependencies…" />}
      {report.isError && <Failure error={report.error} retry={report.refetch} />}
      {result && (
        <div className="row flex-wrap assessment-key" role="status">
          <strong>Simulated states</strong>
          {states.map((s) => (
            <Badge key={s} state={s} />
          ))}
          <small>Operational means no modeled impact from this fault.</small>
        </div>
      )}
      <div className={'scenario-grid ' + (show.length === 2 ? 'paired' : '')}>
        {show.map((v, i) => (
          <Diagram
            key={versions[v].id + show.length}
            version={versions[v]}
            serial={serial(v)}
            run={result?.runs[i]}
          />
        ))}
      </div>
      {result?.runs[1]?.applicable && (
        <Difference a={result.runs[0]} b={result.runs[1]} first={versions[first]} second={versions[second]} />
      )}
      {result && (
        <div className={'scenario-grid ' + (show.length === 2 ? 'paired' : '')}>
          {result.runs.map(
            (run, i) =>
              run.applicable && (
                <Details
                  key={run.versionId + JSON.stringify(result.scenario)}
                  run={run}
                  model={model}
                  version={versions[show[i]]}
                  scenario={result.scenario}
                  serial={serial(show[i])}
                />
              ),
          )}
        </div>
      )}
    </div>
  )
}

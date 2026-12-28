import { useEffect, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Download, Play, Pause, ChevronLeft, ChevronRight, Plus, Trash2, Workflow } from 'lucide-react'
import { type Architecture, type Graph, type Link, title } from './graph'
import { api, ask, cache, pages, download, notify, resource, set } from './state'
import { Diagram, VersionPicker, useVersion } from './ExploreShared'
import { Busy, Failure } from './common'
import './assessment.css'
import { Guide, StepLabel } from './Journey'
import { reachable } from './routes'

type Interaction = { edgeId: string; label: string; assumedLatencyMs?: number }
type Branch = { label: string; trigger: 'ALTERNATIVE' | 'ON_FAILURE'; atStep: number; steps: Interaction[] }
type Definition = { name: string; versionId: string; steps: Interaction[]; branches: Branch[] }
type WorkflowRecord = { id: string; revision: number; updatedAt: string; definition: Definition }
type Scenario = { kind: string; targetId: string; scope: 'COMPONENT'; addedLatencyMs?: number }
type Step = Interaction & {
  from: string
  to: string
  protocol: string
  communicationType: string
  state?: string
  explanation?: string
}
type Path = { label: string; trigger?: Branch['trigger']; atStep?: number; steps: Step[] }
type Playback = { versionId: string; basis: 'PROPOSED_WORKFLOW'; paths: Path[]; mermaid: string }
const outage: Record<string, string> = {
  MICROSERVICE: 'SERVICE_OUTAGE',
  API_GATEWAY: 'SERVICE_OUTAGE',
  AUTH_SERVICE: 'SERVICE_OUTAGE',
  WORKER: 'SERVICE_OUTAGE',
  LOAD_BALANCER: 'SERVICE_OUTAGE',
  CONTAINER: 'SERVICE_OUTAGE',
  CUSTOM: 'SERVICE_OUTAGE',
  DATABASE: 'DATABASE_OUTAGE',
  CACHE: 'CACHE_OUTAGE',
  MESSAGE_BROKER: 'BROKER_OUTAGE',
  EXTERNAL_API: 'EXTERNAL_API_OUTAGE',
}
const empty = (versionId: string): Definition => ({ name: '', versionId, steps: [], branches: [] })
const node = (g: Graph, id: string) => g.nodes.find((n) => n.id === id)?.displayName || 'Unknown component'
const edge = (g: Graph, id: string) => g.edges.find((e) => e.id === id)
const route = (g: Graph, e: Link) =>
  node(g, e.sourceNodeId) + ' → ' + node(g, e.targetNodeId) + ' · ' + e.protocol
const nextEdges = (g: Graph, previous?: Interaction, origin?: string) => {
  const from = previous ? edge(g, previous.edgeId)?.targetNodeId : origin
  return g.edges.filter((e) => !from || e.sourceNodeId === from)
}

function PathBuilder({
  graph,
  usePath,
}: {
  graph: Graph
  usePath: (name: string, steps: Interaction[]) => void
}) {
  const starts = graph.nodes.filter((n) =>
    graph.edges.some((e) => e.sourceNodeId === n.id && e.targetNodeId !== n.id),
  )
  const [start, selectStart] = useState((starts.find((n) => n.componentType === 'CLIENT') || starts[0])?.id)
  const [choice, selectTarget] = useState('')
  if (!start) return null
  const paths = reachable(graph, start)
  const targets = graph.nodes.filter((n) => paths.has(n.id))
  const target =
    targets.find((n) => n.id === choice) || targets.find((n) => n.componentType === 'DATABASE') || targets[0]
  if (!target) return null
  const path = paths.get(target.id)!
  const origin = node(graph, start)
  return (
    <div className="path-builder">
      <strong>Build a path for me</strong>
      <p>
        Pick the first and last components. We’ll suggest a short route along your saved arrows. You can edit
        every step.
      </p>
      <div className="explore-grid">
        <label>
          Start at
          <select
            value={start}
            onChange={(e) => {
              selectStart(e.target.value)
              selectTarget('')
            }}
          >
            {starts.map((n) => (
              <option key={n.id} value={n.id}>
                {n.displayName}
              </option>
            ))}
          </select>
        </label>
        <label>
          End at
          <select value={target.id} onChange={(e) => selectTarget(e.target.value)}>
            {targets.map((n) => (
              <option key={n.id} value={n.id}>
                {n.displayName}
              </option>
            ))}
          </select>
        </label>
      </div>
      <div className="row">
        <strong aria-live="polite">
          {[origin, ...path.map((e) => node(graph, e.targetNodeId))].join(' → ')}
        </strong>
        <button
          className="btn"
          onClick={() =>
            usePath(
              (origin + ' to ' + target.displayName).slice(0, 120),
              path.map((e) => {
                const dest = graph.nodes.find((n) => n.id === e.targetNodeId)!
                const verb =
                  dest.componentType === 'DATABASE'
                    ? 'Query '
                    : dest.componentType === 'CACHE'
                      ? 'Check '
                      : dest.componentType === 'MESSAGE_BROKER'
                        ? 'Publish to '
                        : 'Call '
                return { edgeId: e.id, label: (verb + dest.displayName).slice(0, 120) }
              }),
            )
          }
        >
          Use suggested path
        </button>
      </div>
    </div>
  )
}

function Steps({
  graph,
  steps,
  change,
  origin,
  prefix,
}: {
  graph: Graph
  steps: Interaction[]
  change: (s: Interaction[]) => void
  origin?: string
  prefix: string
}) {
  const last = edge(graph, steps.at(-1)?.edgeId || '')
  const connected = steps.every((s, i) =>
    nextEdges(graph, steps[i - 1], origin).some((e) => e.id === s.edgeId),
  )
  const addable = connected ? nextEdges(graph, steps.at(-1), origin) : []
  function update(i: number, value: Interaction) {
    change(steps.map((s, index) => (index === i ? value : s)))
  }
  return (
    <div className="column workflow-steps">
      {steps.map((s, i) => {
        const options = nextEdges(graph, steps[i - 1], origin)
        return (
          <div className="workflow-step" key={i}>
            <label>
              {prefix} step {i + 1}
              <select
                value={s.edgeId}
                onChange={(e) => {
                  const next = edge(graph, e.target.value)
                  const old = edge(graph, s.edgeId)
                  const auto =
                    !s.label ||
                    (old &&
                      ['Call ', 'Check ', 'Publish to ', 'Query '].some(
                        (verb) => s.label === (verb + node(graph, old.targetNodeId)).slice(0, 120),
                      ))
                  update(i, {
                    ...s,
                    edgeId: e.target.value,
                    label: auto
                      ? next
                        ? ('Call ' + node(graph, next.targetNodeId)).slice(0, 120)
                        : ''
                      : s.label,
                  })
                }}
              >
                <option value="">Choose a connection</option>
                {!options.some((e) => e.id === s.edgeId) && s.edgeId && (
                  <option value={s.edgeId} disabled>
                    Disconnected or unavailable connection
                  </option>
                )}
                {options.map((e) => (
                  <option value={e.id} key={e.id}>
                    {route(graph, e)}
                  </option>
                ))}
              </select>
            </label>
            <label>
              Interaction label
              <input
                value={s.label}
                maxLength={120}
                onChange={(e) => update(i, { ...s, label: e.target.value })}
              />
            </label>
            <label>
              Assumed latency (ms)
              <input
                type="number"
                min={0}
                max={3600000}
                step={1}
                placeholder="Optional"
                value={s.assumedLatencyMs ?? ''}
                onChange={(e) =>
                  update(i, {
                    ...s,
                    assumedLatencyMs: e.target.value === '' ? undefined : Number(e.target.value),
                  })
                }
              />
            </label>
            <button
              type="button"
              className="icon-btn"
              data-tip="Remove this step from the workflow."
              aria-label={'Remove ' + prefix.toLowerCase() + ' step ' + (i + 1)}
              onClick={() => change(steps.filter((_, index) => i !== index))}
            >
              <Trash2 />
            </button>
          </div>
        )
      })}
      <button
        type="button"
        className="btn self-start"
        disabled={!addable.length || steps.length >= 40}
        onClick={() => {
          const e = addable[0]
          change([...steps, { edgeId: e.id, label: ('Call ' + node(graph, e.targetNodeId)).slice(0, 120) }])
        }}
      >
        <Plus />
        Add {prefix.toLowerCase()} step
      </button>
      {!connected ? (
        <p className="path-note" role="status">
          Choose a connected route for each step. Each arrow must start where the last one ended.
        </p>
      ) : (
        last && (
          <p className="path-note">
            {steps.length >= 40 ? (
              'This path has reached the 40-step limit.'
            ) : !addable.length ? (
              <>
                {node(graph, last.targetNodeId)} has no outgoing connections. The path can end here.
                {prefix === 'Main' && ' Preview it below, or add a branch to explore a different outcome.'}
              </>
            ) : (
              <>
                The next step starts at <strong>{node(graph, last.targetNodeId)}</strong>. {addable.length}{' '}
                {addable.length === 1 ? 'connection is' : 'connections are'} available.
              </>
            )}
          </p>
        )
      )}
    </div>
  )
}

function PlaybackView({ result, graph, name }: { result: Playback; graph: Graph; name: string }) {
  const [pathId, setPath] = useState(0)
  const [cursor, move] = useState(0)
  const [playing, play] = useState(false)
  const [animate, setAnimate] = useState(() => !window.matchMedia('(prefers-reduced-motion: reduce)').matches)
  const path = result.paths[pathId] || result.paths[0]
  const steps = path.steps
  const active = steps[cursor]
  const stopped = active?.state === 'UNAVAILABLE'
  const terminal = path.trigger === 'ON_FAILURE' && path.atStep === steps.length
  const finished = cursor >= steps.length - (terminal ? 0 : 1)
  const canRun = steps.length > 0
  const line = active ? route(graph, edge(graph, active.edgeId)!) : null
  const failurePaths = result.paths
    .map((p, i) => ({ p, i }))
    .filter(({ p }) => p.trigger === 'ON_FAILURE' && p.atStep === cursor)
  const highlights: Record<string, string> = active
    ? {
        [active.edgeId]: active.state || 'flow-active',
        [active.from]: 'flow-active',
        [active.to]: 'flow-active',
      }
    : {}
  function choose(i: number, fromStep = 0) {
    setPath(i)
    move(fromStep)
    play(false)
  }
  useEffect(() => {
    if (!playing) return
    if (stopped || finished) {
      play(false)
      return
    }
    const timer = window.setTimeout(() => move((current) => current + 1), 1200)
    return () => window.clearTimeout(timer)
  }, [playing, stopped, finished, cursor])
  return (
    <section className="column" aria-label="Request flow playback">
      <div className="card column">
        <div className="row spread flex-wrap">
          <h2 className="row">
            <Workflow /> {name}
          </h2>
          <button
            className="btn"
            onClick={() =>
              download(name.replace(/[^a-zA-Z0-9 _-]/g, '') + '.mmd', result.mermaid, 'text/plain')
            }
          >
            <Download />
            Export Mermaid
          </button>
        </div>
        <p>
          Proposed workflow · Saved version {result.versionId.slice(0, 8)}. Playback follows the designed
          interactions.
        </p>
        <label>
          Playback path
          <select value={pathId} onChange={(e) => choose(Number(e.target.value))}>
            {result.paths.map((p, i) => (
              <option value={i} key={i}>
                {p.label}
                {p.trigger ? ' · ' + title(p.trigger) + ' at step ' + (p.atStep! + 1) : ''}
              </option>
            ))}
          </select>
        </label>
        <div className="row flex-wrap">
          <button
            className="btn"
            disabled={!cursor}
            onClick={() => {
              play(false)
              move(cursor - 1)
            }}
          >
            <ChevronLeft />
            Previous
          </button>
          <button
            className="btn primary"
            disabled={!canRun}
            onClick={() => {
              if (stopped || finished) move(0)
              play(!playing)
            }}
          >
            {playing ? <Pause /> : <Play />}
            {playing ? 'Pause' : 'Play'}
          </button>
          <button
            className="btn"
            disabled={finished || stopped}
            onClick={() => {
              play(false)
              move(cursor + 1)
            }}
          >
            Next
            <ChevronRight />
          </button>
          <label className="row">
            <input type="checkbox" checked={animate} onChange={(e) => setAnimate(e.target.checked)} />
            Animate active connection
          </label>
        </div>
        <div className="playback-caption" role="status">
          {active ? (
            <>
              <strong>
                Step {cursor + 1} of {steps.length} · {active.label}
              </strong>
              <p>
                {line} · {title(active.communicationType)}
              </p>
              {active.assumedLatencyMs != null && (
                <small>Assumed latency · {active.assumedLatencyMs} ms</small>
              )}
              {active.state && (
                <p>
                  Simulation · {title(active.state)}
                  {active.explanation && ' · ' + active.explanation}
                </p>
              )}
            </>
          ) : (
            <strong>
              {path.trigger === 'ON_FAILURE'
                ? 'This failure path ends the workflow.'
                : 'No interactions in this path.'}
            </strong>
          )}
        </div>
        {stopped &&
          pathId === 0 &&
          failurePaths.map(({ p, i }) => (
            <button className="btn self-start" key={i} onClick={() => choose(i, cursor)}>
              {p.label} · Follow failure path
            </button>
          ))}
      </div>
      <Diagram
        label="Request flow diagram"
        graph={graph}
        highlights={highlights}
        active={animate && !stopped ? active?.edgeId : undefined}
      />
      <details className="card explore-details">
        <summary>Mermaid sequence diagram</summary>
        <pre className="document">{result.mermaid}</pre>
      </details>
    </section>
  )
}

export default function Workflows({ model }: { model: Architecture }) {
  const resourcePath = resource(model.projectId, model.id)
  const path = resourcePath + '/workflows'
  const [draft, write] = useState(() => empty(model.version.id))
  const [current, select] = useState<WorkflowRecord>()
  const [scenarioTarget, target] = useState('')
  const [scenarioKind, kind] = useState('NETWORK_TIMEOUT')
  const [latency, setLatency] = useState(100)
  const [dirty, changed] = useState(false)
  const version = useVersion(model, resourcePath, draft.versionId)
  const list = useQuery({ queryKey: [path], queryFn: () => pages<WorkflowRecord>(path) })
  const preview = useMutation({
    mutationFn: (scenario?: Scenario) =>
      api<Playback>(path + '/playback', 'POST', { workflow: draft, scenario }),
  })
  const save = useMutation({
    mutationFn: () =>
      current
        ? api<WorkflowRecord>(path + '/' + current.id, 'PUT', {
            definition: draft,
            revision: current.revision,
          })
        : api<WorkflowRecord>(path, 'POST', { definition: draft }),
    onSuccess: (result) => {
      select(result)
      write(result.definition)
      changed(false)
      void cache.invalidateQueries({ queryKey: [path] })
      notify('Workflow saved')
    },
  })
  const remove = useMutation({
    mutationFn: (record: WorkflowRecord) =>
      api(path + '/' + record.id + '?revision=' + record.revision, 'DELETE'),
    onSuccess: () => {
      load()
      void cache.invalidateQueries({ queryKey: [path] })
      notify('Workflow deleted')
    },
  })
  useEffect(() => {
    set({ dirty })
    return () => set({ dirty: false })
  }, [dirty])
  function edit(value: Definition) {
    write(value)
    changed(true)
    preview.reset()
    save.reset()
  }
  function editBranch(index: number, value: Branch) {
    edit({ ...draft, branches: draft.branches.map((b, i) => (i === index ? value : b)) })
  }
  function load(record?: WorkflowRecord) {
    select(record)
    write(record?.definition || empty(model.version.id))
    target('')
    changed(false)
    preview.reset()
    save.reset()
  }
  async function pick(record?: WorkflowRecord) {
    if (!dirty || (await ask('Discard the unsaved workflow edits?', 'Discard edits'))) load(record)
  }
  const graph = version.data?.graph
  const interactions = [...draft.steps, ...draft.branches.flatMap((b) => b.steps)]
  const busy = save.isPending || remove.isPending || preview.isPending
  const linked = (steps: Interaction[], origin?: string) =>
    !!graph && steps.every((s, i) => nextEdges(graph, steps[i - 1], origin).some((e) => e.id === s.edgeId))
  const valid =
    !!graph &&
    draft.name.trim() &&
    draft.steps.length > 0 &&
    linked(draft.steps) &&
    interactions.every(
      (s) =>
        s.edgeId &&
        s.label.trim() &&
        (s.assumedLatencyMs == null ||
          (Number.isInteger(s.assumedLatencyMs) && s.assumedLatencyMs >= 0 && s.assumedLatencyMs <= 3600000)),
    ) &&
    draft.branches.every(
      (b) =>
        b.label.trim() &&
        b.atStep < draft.steps.length &&
        linked(b.steps, edge(graph, draft.steps[b.atStep].edgeId)?.sourceNodeId) &&
        (b.trigger === 'ON_FAILURE' || b.steps.length > 0),
    )
  const fault = scenarioTarget && graph ? graph.nodes.find((n) => n.id === scenarioTarget) : null
  const scenario: Scenario | undefined = scenarioTarget
    ? fault
      ? { kind: outage[fault.componentType], targetId: scenarioTarget, scope: 'COMPONENT' }
      : {
          kind: scenarioKind,
          targetId: scenarioTarget,
          scope: 'COMPONENT',
          ...(scenarioKind === 'INCREASED_LATENCY' ? { addedLatencyMs: latency } : {}),
        }
    : undefined
  return (
    <div className="column exploration">
      <p>
        <StepLabel step={4} />
        Choose where a request starts and ends. Playback illustrates your
        proposed path. It doesn’t send real requests.
      </p>
      <div className="card row flex-wrap">
        <button className="btn" onClick={() => void pick()} disabled={busy}>
          <Plus />
          New workflow
        </button>
        {list.data?.map((w) => (
          <button
            className={'btn ' + (current?.id === w.id ? 'primary' : '')}
            key={w.id}
            disabled={busy}
            onClick={() => void pick(w)}
          >
            {w.definition.name}
          </button>
        ))}
        {list.isPending && <Busy text="Loading workflows…" />}
        {list.error && <Failure error={list.error} />}
      </div>
      <section className="card column">
        <div className="explore-grid">
          <label>
            Workflow name
            <input
              value={draft.name}
              maxLength={120}
              onChange={(e) => edit({ ...draft, name: e.target.value })}
              placeholder="Name the action you want to trace"
            />
          </label>
          <VersionPicker
            model={model}
            path={resourcePath}
            value={draft.versionId}
            change={async (id) => {
              if (
                !draft.steps.length ||
                (await ask(
                  'Use the selected version and clear the current workflow steps?',
                  'Switch version',
                ))
              ) {
                target('')
                edit({ ...empty(id), name: draft.name })
              }
            }}
          />
        </div>
        {version.error ? (
          <Failure error={version.error} />
        ) : !graph ? (
          <Busy />
        ) : !graph.edges.length ? (
          <>
            <p>Add a directed connection to the architecture before defining a workflow.</p>
            <a
              className="text-link"
              href={'#/editor/' + model.projectId + '/' + model.id + '/' + model.branch.name}
            >
              Return to the editor
            </a>
          </>
        ) : (
          <>
            {!draft.steps.length && !draft.branches.length && (
              <PathBuilder
                key={draft.versionId}
                graph={graph}
                usePath={(name, steps) =>
                  edit({ ...draft, name: draft.name.trim() ? draft.name : name, steps })
                }
              />
            )}
            <h2>{draft.steps.length ? 'Main path' : 'Build a path manually'}</h2>
            <p className="path-note">
              {draft.steps.length
                ? 'Describe what happens at each step. Leave latency blank unless you want to estimate it.'
                : 'Add the first connection, then follow the arrows. You can preview before saving.'}
            </p>
            <Steps
              graph={graph}
              steps={draft.steps}
              prefix="Main"
              change={(steps) => edit({ ...draft, steps })}
            />
            {draft.branches.map((b, i) => (
              <fieldset className="workflow-branch column" key={i}>
                <legend>Branch {i + 1}</legend>
                <div className="explore-grid">
                  <label>
                    Branch name
                    <input
                      maxLength={80}
                      value={b.label}
                      onChange={(e) => editBranch(i, { ...b, label: e.target.value })}
                    />
                  </label>
                  <label>
                    Trigger
                    <select
                      value={b.trigger}
                      onChange={(e) => editBranch(i, { ...b, trigger: e.target.value as Branch['trigger'] })}
                    >
                      <option value="ALTERNATIVE">Alternative route</option>
                      <option value="ON_FAILURE">On failure</option>
                    </select>
                  </label>
                  <label>
                    Fork at main step
                    <select
                      value={b.atStep}
                      onChange={(e) => editBranch(i, { ...b, atStep: Number(e.target.value), steps: [] })}
                    >
                      {draft.steps.map((s, n) => (
                        <option key={n} value={n}>
                          {n + 1} · {s.label}
                        </option>
                      ))}
                    </select>
                  </label>
                </div>
                <Steps
                  graph={graph}
                  steps={b.steps}
                  origin={edge(graph, draft.steps[b.atStep]?.edgeId || '')?.sourceNodeId}
                  prefix={'Branch ' + (i + 1)}
                  change={(steps) => editBranch(i, { ...b, steps })}
                />
                {b.trigger === 'ON_FAILURE' && !b.steps.length && (
                  <small>
                    An empty failure branch ends the workflow with the branch name as the outcome.
                  </small>
                )}
                <button
                  className="btn small self-start"
                  onClick={() => edit({ ...draft, branches: draft.branches.filter((_, n) => n !== i) })}
                >
                  Remove branch {i + 1}
                </button>
              </fieldset>
            ))}
            <button
              className="btn self-start"
              disabled={!draft.steps.length || draft.branches.length >= 8}
              onClick={() =>
                edit({
                  ...draft,
                  branches: [...draft.branches, { label: '', trigger: 'ALTERNATIVE', atStep: 0, steps: [] }],
                })
              }
            >
              <Plus />
              Add branch
            </button>
            {!!draft.steps.length && (
              <small>
                Optional · A branch starts from the sender at the selected step. Use it for an alternative
                route or an error.
              </small>
            )}
            <details className="workflow-branch">
              <summary>Failure scenario</summary>
              <div className="explore-grid">
                <label>
                  Fault target
                  <select
                    value={scenarioTarget}
                    onChange={(e) => {
                      target(e.target.value)
                      preview.reset()
                    }}
                  >
                    <option value="">No simulated fault</option>
                    {graph.nodes
                      .filter((n) => outage[n.componentType])
                      .map((n) => (
                        <option key={n.id} value={n.id}>
                          {n.displayName} · Outage
                        </option>
                      ))}
                    {graph.edges.map((e) => (
                      <option key={e.id} value={e.id}>
                        {route(graph, e)}
                      </option>
                    ))}
                  </select>
                </label>
                {scenarioTarget && !fault && (
                  <label>
                    Link fault
                    <select
                      value={scenarioKind}
                      onChange={(e) => {
                        kind(e.target.value)
                        preview.reset()
                      }}
                    >
                      <option value="NETWORK_TIMEOUT">Network timeout</option>
                      <option value="INCREASED_LATENCY">Increased latency</option>
                    </select>
                  </label>
                )}
                {scenarioTarget && !fault && scenarioKind === 'INCREASED_LATENCY' && (
                  <label>
                    Simulated extra latency (ms)
                    <input
                      type="number"
                      min={1}
                      max={3600000}
                      value={latency}
                      onChange={(e) => {
                        setLatency(Number(e.target.value))
                        preview.reset()
                      }}
                    />
                  </label>
                )}
              </div>
            </details>
            {draft.steps.length > 0 && (
              <Guide
                step={4}
                action={
                  current && !dirty
                    ? model.branch.name === 'main'
                      ? 'Next · Check design'
                      : 'Check main design'
                    : undefined
                }
                href={'health/' + model.projectId + '/' + model.id}
              >
                {current && !dirty
                  ? 'Your workflow is saved. Replay it or continue to the health report.'
                  : !draft.name.trim()
                    ? 'Enter a workflow name above to describe what this request does.'
                    : !valid
                      ? 'Check the labels and connections before previewing.'
                      : preview.data
                        ? 'Use the controls below to replay the request. Choose Save workflow to keep it.'
                        : 'Read the interactions, then choose Preview playback. You can change the labels first.'}
              </Guide>
            )}
            <div className="row flex-wrap end">
              {dirty && <small>Unsaved workflow</small>}
              {current && (
                <button
                  className="btn"
                  disabled={busy}
                  onClick={async () => {
                    if (await ask('Remove the saved workflow?', 'Delete workflow')) remove.mutate(current)
                  }}
                >
                  Delete workflow
                </button>
              )}
              <button className="btn" disabled={busy || !valid || !dirty} onClick={() => save.mutate()}>
                Save workflow
              </button>
              <button
                className="btn primary"
                disabled={
                  busy ||
                  !valid ||
                  (scenario?.addedLatencyMs !== undefined && (latency < 1 || latency > 3600000))
                }
                onClick={() => preview.mutate(scenario)}
              >
                <Play />
                {preview.isPending ? 'Preparing…' : 'Preview playback'}
              </button>
            </div>
            {(preview.error || save.error || remove.error) && (
              <Failure error={preview.error || save.error || remove.error} />
            )}
          </>
        )}
      </section>
      {preview.data && graph && (
        <PlaybackView key={preview.submittedAt} graph={graph} name={draft.name} result={preview.data} />
      )}
    </div>
  )
}

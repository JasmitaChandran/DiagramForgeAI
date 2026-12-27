import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ReactFlowProvider } from '@xyflow/react'
import { Sparkles, GitPullRequest, Network, Check, X } from 'lucide-react'
import { title, type Architecture, type Graph, type Link, type Issue } from './graph'
import { ApiError, api, base, resource, cache, ask, collection, notify, go } from './state'
import { Busy, Failure } from './common'
import { Activity } from './Activity'
import { Citation, type Hit } from './Evidence'
import { Board } from './Board'
import './editor.css'
import './modify.css'

type Operation = {
  id: string
  type: string
  targetId: string
  explanation: string
  bundle: string
  value: unknown
}
type Plan = {
  requestedChange: string
  baseVersionId: string
  baseRevision: number
  model: string
  expectedBenefits: string[]
  potentialRisks: string[]
  newAssumptions: string[]
  supportingEvidence: Hit[]
  retrievalStatus: string
  warnings: string[]
}
type Review = {
  proposal: { id: string; plan: Plan; operations: Operation[] }
  selected: string[]
  decisionConflicts: { decisionId: string; title: string; explanation: string; assumption: string }[]
  before: Graph
  after: Graph
  issues: Issue[]
  impact: {
    direct: string[]
    transitive: string[]
    decisions: string[]
    paths: { version: string; direction: string; nodes: string[] }[]
    changedPaths: { edgeId: string; before: Link | null; after: Link | null }[]
    brokenDependencies: Link[]
    infrastructure: string[]
    security: string[]
    reliability: string[]
  }
}
type Job = { id: string; state: string; failure?: string }
const tone = (op: Pick<Operation, 'type'>) =>
  op.type.startsWith('ADD') ? 'added' : op.type.startsWith('REMOVE') ? 'removed' : 'modified'

export function Canvas({
  name,
  graph,
  ops,
}: {
  name: string
  graph: Graph
  ops: Pick<Operation, 'type' | 'targetId'>[]
}) {
  const highlights = Object.fromEntries(ops.map((o) => [o.targetId, tone(o)]))
  return (
    <section className="change-canvas card">
      <div className="row spread">
        <h3>{name}</h3>
        <small>
          {graph.nodes.length} components · {graph.edges.length} links
        </small>
      </div>
      <div className="change-view" aria-label={name}>
        <ReactFlowProvider>
          <Board
            disabled
            graph={graph}
            selection={[]}
            select={() => {}}
            change={() => {}}
            highlights={highlights}
            vertical={graph.canvas.layout === 'TOP_TO_BOTTOM'}
          />
        </ReactFlowProvider>
      </div>
    </section>
  )
}

function Impact({ review }: { review: Review }) {
  const { impact: i, before, after } = review
  const original = new Map(before.nodes.map((n) => [n.id, n.displayName]))
  const proposed = new Map(after.nodes.map((n) => [n.id, n.displayName]))
  const label = (id: string) => {
    const old = original.get(id),
      next = proposed.get(id)
    return old && next && old !== next ? old + ' → ' + next : (next ?? old ?? id)
  }
  const decisions = new Map([...before.decisions, ...after.decisions].map((d) => [d.id, d.title]))
  const path = (ids: string[], names: Map<string, string>) => ids.map((id) => names.get(id) ?? id).join(' → ')
  const link = (e: Link, names: Map<string, string>) => path([e.sourceNodeId, e.targetNodeId], names)
  function describe(edge: Link) {
    const parts = [edge.protocol]
    if (edge.circuitBreaker) parts.push('breaker at ' + edge.circuitBreaker.failureRatePercent + '%')
    if (edge.retryPolicy) parts.push(edge.retryPolicy.maxAttempts + ' attempts')
    if (edge.deadLetterQueue) parts.push('dead-letter queue')
    return parts.join(' · ')
  }
  const line = (label: string, items: string[]) => (
    <div className="impact-line">
      <strong>{label}</strong>
      {items.length ? items.map((s, k) => <p key={k}>{s}</p>) : <small>None identified</small>}
    </div>
  )
  return (
    <section className="card column change-impact">
      <h2 className="row">
        <Network />
        Deterministic impact
      </h2>
      <div className="change-grid">
        {line('Directly affected', i.direct.map(label))}
        {line('Transitive callers', i.transitive.map(label))}
        {line(
          'Changed communication paths',
          i.changedPaths.map(
            (p) =>
              (p.after ? link(p.after, proposed) : link(p.before!, original)) +
              ' · ' +
              (p.before ? describe(p.before) : 'New') +
              ' → ' +
              (p.after ? describe(p.after) : 'Removed'),
          ),
        )}
        {line(
          'Potentially broken dependencies',
          i.brokenDependencies.map((e) => link(e, original) + ' · ' + title(e.dependencyType)),
        )}
        {line(
          'Affected decisions',
          i.decisions.map((id) => decisions.get(id)!),
        )}
        {line('Infrastructure', i.infrastructure)}
        {line('Security considerations', i.security)}
        {line('Reliability considerations', i.reliability)}
      </div>
      <details open>
        <summary>Dependency paths · {i.paths.length}</summary>
        {!i.paths.length && <p>No additional paths outside the changed components.</p>}
        {i.paths.map((p, k) => (
          <p key={k}>
            <span className="tag">
              {title(p.version)} · {title(p.direction)}
            </span>{' '}
            {path(p.nodes, p.version === 'ORIGINAL' ? original : proposed)}
          </p>
        ))}
      </details>
      {review.issues.map((issue, k) => (
        <p key={k}>
          {title(issue.severity)} · {title(issue.code)}
        </p>
      ))}
    </section>
  )
}

export default function Modify({ model }: { model: Architecture }) {
  const path = base(model.projectId) + '/jobs',
    url = resource(model.projectId, model.id),
    proposals = url + '/proposals'
  const key = 'df-job-edit-' + model.id
  const [id, track] = useState(() => sessionStorage.getItem(key) || '')
  const [prompt, edit] = useState('')
  const [busy, pending] = useState(false)
  const [error, fail] = useState<unknown>()
  const job = useQuery({
    queryKey: [path, id],
    queryFn: () => api<Job>(path + '/' + id),
    enabled: !!id,
    refetchInterval: (q) => (['QUEUED', 'RUNNING'].includes(q.state.data?.state || '') ? 5000 : false),
  })
  const running = job.data && ['QUEUED', 'RUNNING'].includes(job.data.state)
  const query = useQuery({
    queryKey: [proposals, id],
    queryFn: () => api<Review>(proposals, 'POST', { jobId: id }),
    enabled: !!id && job.data?.state === 'SUCCEEDED',
    staleTime: Infinity,
  })
  const review = query.data,
    plan = review?.proposal.plan
  const problem = error || query.error || job.error
  const stale =
    (problem instanceof ApiError && problem.status === 409) ||
    (plan && plan.baseVersionId !== model.version.id)
  const ops = review?.proposal.operations || []
  const [approved, setApproved] = useState('')
  const conflicts = review?.decisionConflicts || []
  const active = ops.filter((op) => review?.selected.includes(op.id))
  const graph = model.version.graph
  const service = graph.nodes.find(
    (n) =>
      n.componentType === 'MICROSERVICE' &&
      !graph.edges.some(
        (e) =>
          e.sourceNodeId === n.id &&
          graph.nodes.some((other) => other.id === e.targetNodeId && other.componentType === 'CACHE'),
      ),
  )
  const broker = graph.nodes.find(
    (n) => n.componentType === 'MESSAGE_BROKER' && !n.technology?.toLowerCase().includes('kafka'),
  )
  const examples = [
    service && 'Add Redis caching to ' + service.displayName,
    broker && 'Replace ' + (broker.technology || broker.displayName) + ' with Kafka',
    graph.edges.some((e) => ['EVENT_DRIVEN', 'ASYNCHRONOUS'].includes(e.communicationType)) &&
      'Introduce retries and dead-letter queues',
  ].filter(Boolean) as string[]
  function reset() {
    sessionStorage.removeItem(key)
    track('')
    fail(null)
    void cache.invalidateQueries({ queryKey: [url] })
  }
  async function perform(work: () => Promise<void>) {
    pending(true)
    fail(null)
    try {
      await work()
    } catch (e) {
      fail(e)
    } finally {
      pending(false)
    }
  }
  async function submit() {
    const next = await api<Job>(path + '/modify', 'POST', {
      architectureId: model.id,
      baseVersionId: model.version.id,
      revision: model.branch.revision,
      requestedChange: prompt.trim().replace(/\s+/g, ' '),
    })
    cache.setQueryData([path, next.id], next)
    sessionStorage.setItem(key, next.id)
    track(next.id)
  }
  async function toggle(op: Operation) {
    if (!review) return
    const selected = new Set(review.selected)
    const remove = selected.has(op.id)
    for (const item of ops) {
      if (item.bundle === op.bundle || (!remove && op.bundle === 'decision')) {
        if (remove) selected.delete(item.id)
        else selected.add(item.id)
      }
      if (remove && item.bundle === 'decision') selected.delete(item.id)
    }
    if (!selected.size) {
      notify('Select at least one change or reject the proposal.')
      return
    }
    const updated = await api<Review>(proposals + '/' + id + '/preview', 'POST', {
      operationIds: [...selected],
    })
    cache.setQueryData([proposals, id], updated)
  }
  async function resolve(accept: boolean) {
    if (
      !review ||
      !(await ask(
        accept
          ? 'Save ' + active.length + ' selected operations as a new version?'
          : 'Reject this proposal and leave the architecture unchanged?',
        accept ? 'Save new version' : 'Confirm rejection',
      ))
    )
      return
    if (accept) {
      const saved = await api<Architecture>(proposals + '/' + id + '/accept', 'POST', {
        operationIds: review.selected,
        acknowledgedDecisions: approved === id ? conflicts.map((c) => c.decisionId) : [],
      })
      sessionStorage.removeItem(key)
      cache.setQueryData([url], saved)
      void cache.invalidateQueries({ queryKey: [collection(model.projectId)] })
      notify('Changes saved in version ' + (saved.branch.revision + 1))
      go('editor/' + model.projectId + '/' + model.id)
    } else {
      await api(proposals + '/' + id + '/reject', 'POST')
      reset()
      notify('Proposal rejected')
    }
  }
  return (
    <div className="generation changes column">
      {!id ? (
        <>
          <form
            className="card column"
            onSubmit={(e) => {
              e.preventDefault()
              void perform(submit)
            }}
          >
            <div className="row spread">
              <h2>Describe one change</h2>
              <span className="tag">Saved version {model.branch.revision + 1}</span>
            </div>
            <label>
              Requested change
              <textarea
                required
                maxLength={1000}
                rows={3}
                value={prompt}
                onChange={(e) => edit(e.target.value)}
                placeholder="Add a circuit breaker between two named services"
              />
            </label>
            <div className="row">
              {examples.map((x) => (
                <button type="button" key={x} className="btn change-example" onClick={() => edit(x)}>
                  {x}
                </button>
              ))}
            </div>
            <p>
              Choose caching, Kafka migration, authentication extraction, retry and dead-letter handling,
              database removal or a circuit breaker on a synchronous link. Name the affected components.
            </p>
            <div className="row spread">
              <small>Only approved operations create a version.</small>
              <button className="btn primary" disabled={busy || !prompt.trim() || !graph.nodes.length}>
                <Sparkles />
                Propose changes
              </button>
            </div>
            {!graph.nodes.length && <p>Add components to the saved architecture first.</p>}
          </form>
          {stale && (
            <button className="btn" onClick={reset}>
              Refresh saved version
            </button>
          )}
          <Canvas name="Saved architecture" graph={graph} ops={[]} />
        </>
      ) : (
        <>
          {running && (
            <section className="card column">
              <Busy text="Planning a scoped change…" />
              <button
                className="btn"
                disabled={busy}
                onClick={() =>
                  perform(async () => {
                    await api(path + '/' + id, 'DELETE')
                    reset()
                  })
                }
              >
                Cancel request
              </button>
            </section>
          )}
          {(job.isLoading || query.isFetching) && <Busy />}
          {job.data?.failure && (
            <p role="alert">
              {title(job.data.failure)}. Check the component names and request a single supported change.
            </p>
          )}
          {review && plan && (
            <>
              <section className="card column">
                <div className="row spread">
                  <h2 className="row">
                    <GitPullRequest />
                    {plan.requestedChange}
                  </h2>
                  <span className="tag">Base version {plan.baseRevision + 1}</span>
                </div>
                <div className="row spread">
                  <small>
                    Proposal {id.slice(0, 8)} · {plan.baseVersionId.slice(0, 8)}
                  </small>
                  <div className="row change-key">
                    <b className="added">+ Added</b>
                    <b className="removed">− Removed</b>
                    <b className="modified">~ Modified</b>
                  </div>
                </div>
              </section>
              {conflicts.length > 0 && (
                <section className="card column decision-warning">
                  <h2>Accepted decision conflict</h2>
                  {conflicts.map((c) => (
                    <div key={c.decisionId}>
                      <a className="text-link" href={'#/decisions/' + model.projectId + '/' + model.id}>
                        {c.title} · {c.decisionId.slice(0, 8)}
                      </a>
                      <p>{c.explanation}</p>
                      <p>
                        <b>Assumption to revisit</b> · {c.assumption}
                      </p>
                    </div>
                  ))}
                  {review.after.decisions
                    .filter((d) => d.supersedes?.some((s) => conflicts.some((c) => c.decisionId === s)))
                    .map((d) => (
                      <article key={d.id}>
                        <h3>Proposed replacement · {d.title}</h3>
                        <p>{d.benefits}</p>
                        <p>{d.tradeOffs}</p>
                        <p>{d.constraints}</p>
                      </article>
                    ))}
                  <label className="row">
                    <input
                      type="checkbox"
                      checked={approved === id}
                      onChange={(e) => setApproved(e.target.checked ? id : '')}
                    />
                    Approve the replacement and supersede the listed decisions on save
                  </label>
                </section>
              )}
              <div className="change-grid">
                <Canvas name="Original architecture" graph={review.before} ops={active} />
                <Canvas
                  key={review.selected.join()}
                  name="Proposed architecture"
                  graph={review.after}
                  ops={active}
                />
              </div>
              <section className="card column">
                <div className="row spread">
                  <h2>Review operations</h2>
                  <span aria-live="polite">
                    {busy ? 'Checking selection…' : active.length + ' of ' + ops.length + ' selected'}
                  </span>
                </div>
                <small>
                  {conflicts.length
                    ? 'The revised decision and the conflicting changes must be approved together.'
                    : 'Linked operations stay together. The new decision describes the complete change and can be excluded.'}
                </small>
                {ops.map((op) => {
                  const original = [
                    ...review.before.nodes,
                    ...review.before.edges,
                    ...review.before.decisions,
                  ].find((x) => x.id === op.targetId)
                  const link = [...review.before.edges, ...review.after.edges].find(
                    (e) => e.id === op.targetId,
                  )
                  const name = (nodeId: string) =>
                    [...review.before.nodes, ...review.after.nodes].find((n) => n.id === nodeId)?.displayName
                  return (
                    <article key={op.id} className={'change-op ' + tone(op)}>
                      <label className="row">
                        <input
                          type="checkbox"
                          disabled={busy || !!stale || !!conflicts.length}
                          checked={review.selected.includes(op.id)}
                          onChange={() => perform(() => toggle(op))}
                        />
                        <b>{title(op.type)}</b>
                        <span>{op.explanation}</span>
                      </label>
                      {link && (
                        <small>
                          {name(link.sourceNodeId)} → {name(link.targetNodeId)}
                        </small>
                      )}
                      <details>
                        <summary>Inspect patch</summary>
                        <pre className="document">
                          {JSON.stringify({ original, patch: op.value }, null, 2)}
                        </pre>
                      </details>
                    </article>
                  )
                })}
                {plan.warnings.map((w) => (
                  <strong key={w} role="alert">
                    {title(w)}. Resolve the conflict before applying changes.
                  </strong>
                ))}
                {stale && (
                  <p role="alert">
                    The saved version has changed. Start a fresh request against the current version.
                  </p>
                )}
                <div className="row end">
                  <button className="btn" disabled={busy} onClick={() => perform(() => resolve(false))}>
                    <X />
                    Reject proposal
                  </button>
                  <button
                    className="btn primary"
                    disabled={
                      busy || !!stale || !!plan.warnings.length || (!!conflicts.length && approved !== id)
                    }
                    onClick={() => perform(() => resolve(true))}
                  >
                    <Check />
                    Accept selected changes
                  </button>
                </div>
              </section>
              <Impact review={review} />
              <section className="card column">
                <div className="row spread">
                  <h2>AI interpretation</h2>
                  <small>{plan.model} · Full request</small>
                </div>
                <div className="change-grid">
                  {[
                    ['Expected benefits', plan.expectedBenefits],
                    ['Potential risks', plan.potentialRisks],
                    ['New assumptions', plan.newAssumptions],
                  ].map(([heading, items]) => (
                    <article key={String(heading)}>
                      <h3>{heading}</h3>
                      <p>{items}</p>
                    </article>
                  ))}
                  <article>
                    <h3>Supporting evidence</h3>
                    {!plan.supportingEvidence.length && (
                      <p>
                        {plan.retrievalStatus === 'UNAVAILABLE'
                          ? 'Retrieval unavailable'
                          : 'No supporting source attached'}
                      </p>
                    )}
                    {plan.supportingEvidence.map((s) => (
                      <Citation
                        key={s.chunkId}
                        project={model.projectId}
                        source={s}
                        label={s.title + ' · v' + s.documentRevision}
                      />
                    ))}
                  </article>
                </div>
              </section>
            </>
          )}
          {((!review && (job.data?.failure || job.data?.state === 'CANCELLED' || !!problem)) || stale) && (
            <button className="btn" onClick={reset}>
              Start new request
            </button>
          )}
          <details>
            <summary>Job activity</summary>
            <Activity path={path} id={id} kind="Modification" />
          </details>
        </>
      )}
      {!!problem && <Failure error={problem} />}
    </div>
  )
}

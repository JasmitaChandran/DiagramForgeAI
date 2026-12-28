import { useState } from 'react'
import {
  SlidersHorizontal,
  Sparkles,
  BookOpen,
  Lightbulb,
  Link2,
  FileCheck2,
  GitPullRequest,
  Unlink,
} from 'lucide-react'
import {
  communication,
  kinds,
  title,
  type Component,
  type Graph,
  type Link,
  type Issue,
  type Architecture,
} from './graph'
import { Citation } from './Evidence'
import { DecisionHistory } from './Reports'
import { Glyph } from './Board'
import { IconButton } from './common'

function Options({ items }: { items: readonly string[] }) {
  return (
    <>
      {items.map((t) => (
        <option value={t} key={t}>
          {title(t)}
        </option>
      ))}
    </>
  )
}

function NodeForm({
  node: n,
  g,
  update,
  connect,
}: {
  node: Component
  g: Graph
  update: (n: Component) => void
  connect: (to: Component) => void
}) {
  const [target, setTarget] = useState('')
  return (
    <div className="column inspector-form">
      <div className="row">
        <Glyph node={n} />
        <div>
          <h3>{title(n.componentType)}</h3>
          <code title={n.id}>{n.id.slice(0, 8)}</code>
        </div>
      </div>
      <label>
        Display name
        <input
          value={n.displayName}
          maxLength={120}
          required
          onChange={(e) => update({ ...n, displayName: e.target.value })}
        />
      </label>
      <label>
        Component type
        <select
          value={n.componentType}
          onChange={(e) => update({ ...n, componentType: e.target.value as Component['componentType'] })}
        >
          <Options items={kinds} />
        </select>
      </label>
      <label>
        Technology
        <input
          value={n.technology || ''}
          placeholder="e.g. PostgreSQL"
          maxLength={120}
          onChange={(e) => update({ ...n, technology: e.target.value })}
        />
      </label>
      <label>
        Description
        <textarea
          rows={3}
          value={n.description || ''}
          maxLength={2000}
          onChange={(e) => update({ ...n, description: e.target.value })}
        />
      </label>
      <label>
        Group
        <select
          value={n.groupId || ''}
          onChange={(e) => update({ ...n, groupId: e.target.value || undefined })}
        >
          <option value="">Ungrouped</option>
          {g.groups.map((a) => (
            <option key={a.id} value={a.id}>
              {a.name}
            </option>
          ))}
        </select>
      </label>
      <div className="row end">
        <label className="min-w-0 flex-1">
          Connect to
          <select value={target} onChange={(e) => setTarget(e.target.value)}>
            <option value="">Select component</option>
            {g.nodes.map((c) => (
              <option key={c.id} value={c.id}>
                {c.displayName}
              </option>
            ))}
          </select>
        </label>
        <IconButton
          label="Create connection"
          disabled={!g.nodes.some((c) => c.id === target)}
          onClick={() => connect(g.nodes.find((c) => c.id === target)!)}
        >
          <Link2 />
        </IconButton>
      </div>
      <details>
        <summary>Layout</summary>
        <div className="pair">
          {(['x', 'y'] as const).map((k) => (
            <label key={k}>
              {k.toUpperCase()}
              <input
                type="number"
                value={Math.round(n.position[k])}
                onChange={(e) => update({ ...n, position: { ...n.position, [k]: Number(e.target.value) } })}
              />
            </label>
          ))}
          {(['width', 'height'] as const).map((k) => (
            <label key={k}>
              {title(k)}
              <input
                type="number"
                min="1"
                max="10000"
                value={n.dimensions[k]}
                onChange={(e) =>
                  update({ ...n, dimensions: { ...n.dimensions, [k]: Number(e.target.value) } })
                }
              />
            </label>
          ))}
        </div>
      </details>
      <details>
        <summary>Runtime metadata</summary>
        <div className="column">
          <label>
            Responsibilities
            <textarea
              placeholder="One per line"
              value={n.responsibilities?.join('\n') || ''}
              onChange={(e) =>
                update({ ...n, responsibilities: e.target.value ? e.target.value.split('\n') : [] })
              }
            />
          </label>
          <label className="row">
            <input
              type="checkbox"
              checked={!!n.deployment}
              onChange={(e) =>
                update({
                  ...n,
                  deployment: e.target.checked
                    ? { environment: 'local', region: 'local', replicas: 1 }
                    : undefined,
                })
              }
            />
            Deployment
          </label>
          {n.deployment &&
            (['environment', 'region', 'replicas'] as const).map((k) => (
              <label key={k}>
                {title(k.toUpperCase())}
                <input
                  value={n.deployment![k]}
                  type={k === 'replicas' ? 'number' : 'text'}
                  onChange={(e) =>
                    update({
                      ...n,
                      deployment: {
                        ...n.deployment!,
                        [k]: k === 'replicas' ? Number(e.target.value) : e.target.value,
                      },
                    })
                  }
                />
              </label>
            ))}
          <label className="row">
            <input
              type="checkbox"
              checked={!!n.availability}
              onChange={(e) =>
                update({
                  ...n,
                  availability: e.target.checked ? { targetPercent: 99.9, redundancy: 'NONE' } : undefined,
                })
              }
            />
            Availability
          </label>
          {n.availability && (
            <>
              <label>
                Target (%)
                <input
                  type="number"
                  value={n.availability.targetPercent}
                  onChange={(e) =>
                    update({
                      ...n,
                      availability: { ...n.availability!, targetPercent: Number(e.target.value) },
                    })
                  }
                />
              </label>
              <label>
                Redundancy
                <select
                  value={n.availability.redundancy}
                  onChange={(e) =>
                    update({ ...n, availability: { ...n.availability!, redundancy: e.target.value } })
                  }
                >
                  <Options items={['NONE', 'ACTIVE_ACTIVE', 'ACTIVE_PASSIVE']} />
                </select>
              </label>
            </>
          )}
          {(
            [
              ['authentication', 'Entry authentication', ['ENFORCED', 'MISSING', 'PUBLIC']],
              ['observability', 'Observability', ['ENABLED', 'DISABLED']],
            ] as const
          ).map(([field, label, options]) => (
            <label key={field}>
              {label}
              <select
                value={n.configuration?.[field] || ''}
                onChange={(e) => {
                  const config = { ...n.configuration }
                  if (e.target.value) config[field] = e.target.value
                  else delete config[field]
                  update({ ...n, configuration: config })
                }}
              >
                <option value="">Unknown</option>
                {options.map((o) => (
                  <option key={o} value={o}>
                    {o === 'MISSING' ? 'Required but missing' : title(o)}
                  </option>
                ))}
              </select>
            </label>
          ))}
          <label>
            Business workflow
            <input
              maxLength={120}
              placeholder="Enter a workflow name"
              value={n.configuration?.workflow || ''}
              onChange={(e) =>
                update({ ...n, configuration: { ...n.configuration, workflow: e.target.value } })
              }
            />
          </label>
          {n.configuration && <pre className="document">{JSON.stringify(n.configuration, null, 2)}</pre>}
        </div>
      </details>
    </div>
  )
}

function EdgeForm({ edge: e, g, update }: { edge: Link; g: Graph; update: (e: Link) => void }) {
  const asyncLink = ['ASYNCHRONOUS', 'EVENT_DRIVEN'].includes(e.communicationType)
  const facts = e.semantics || {}
  const changeFacts = (patch: Link['semantics']) => update({ ...e, semantics: { ...facts, ...patch } })
  return (
    <div className="column inspector-form">
      <h3>Connection properties</h3>
      {(['sourceNodeId', 'targetNodeId'] as const).map((k) => (
        <label key={k}>
          {k === 'sourceNodeId' ? 'Source' : 'Target'}
          <select value={e[k]} onChange={(ev) => update({ ...e, [k]: ev.target.value })}>
            {g.nodes.map((n) => (
              <option key={n.id} value={n.id}>
                {n.displayName}
              </option>
            ))}
          </select>
        </label>
      ))}
      <label>
        Protocol
        <input
          value={e.protocol}
          maxLength={64}
          onChange={(ev) => update({ ...e, protocol: ev.target.value })}
        />
      </label>
      {(
        [
          ['communicationType', 'Communication', communication],
          ['dependencyType', 'Dependency', ['REQUIRED', 'OPTIONAL']],
          ['failureBehavior', 'Failure behavior', ['FAIL_FAST', 'FALLBACK', 'DEGRADE', 'DEAD_LETTER']],
          ['criticality', 'Criticality', ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL']],
        ] as const
      ).map(([k, label, list]) => (
        <label key={k}>
          {label}
          <select
            value={e[k]}
            onChange={(ev) =>
              update({
                ...e,
                [k]: ev.target.value,
                ...(k === 'communicationType' &&
                !['ASYNCHRONOUS', 'EVENT_DRIVEN'].includes(ev.target.value) &&
                e.semantics
                  ? { semantics: { ...e.semantics, transactionalOutbox: undefined } }
                  : {}),
                ...(k === 'communicationType' && ev.target.value !== 'SYNCHRONOUS'
                  ? { circuitBreaker: undefined }
                  : {}),
                ...(k === 'failureBehavior' && ev.target.value !== 'DEAD_LETTER'
                  ? { deadLetterQueue: undefined }
                  : {}),
              })
            }
          >
            <Options items={list} />
          </select>
        </label>
      ))}
      {e.failureBehavior === 'DEAD_LETTER' && (
        <label>
          Dead-letter queue
          <input
            value={e.deadLetterQueue || ''}
            maxLength={100}
            pattern={'[A-Za-z0-9_.\\-]+'}
            onChange={(ev) => update({ ...e, deadLetterQueue: ev.target.value || undefined })}
          />
        </label>
      )}
      {e.communicationType === 'SYNCHRONOUS' && (
        <>
          <label className="row">
            <input
              type="checkbox"
              checked={!!e.circuitBreaker}
              onChange={(ev) =>
                update({
                  ...e,
                  circuitBreaker: ev.target.checked
                    ? { failureRatePercent: 50, openIntervalMs: 30000 }
                    : undefined,
                })
              }
            />
            Circuit breaker
          </label>
          {e.circuitBreaker &&
            (['failureRatePercent', 'openIntervalMs'] as const).map((k) => (
              <label key={k}>
                {k === 'failureRatePercent' ? 'Failure threshold (%)' : 'Open interval (ms)'}
                <input
                  type="number"
                  value={e.circuitBreaker![k]}
                  onChange={(ev) =>
                    update({ ...e, circuitBreaker: { ...e.circuitBreaker!, [k]: Number(ev.target.value) } })
                  }
                />
              </label>
            ))}
        </>
      )}
      <label>
        Timeout (ms)
        <input
          type="number"
          min={1}
          disabled={facts.timeoutDisabled === true}
          value={e.timeoutMs ?? ''}
          onChange={(ev) => update({ ...e, timeoutMs: Number(ev.target.value) || undefined })}
        />
      </label>
      <label className="row">
        <input
          type="checkbox"
          checked={!!e.retryPolicy}
          onChange={(ev) =>
            update({ ...e, retryPolicy: ev.target.checked ? { maxAttempts: 2, backoffMs: 100 } : undefined })
          }
        />
        Retry policy
      </label>
      {e.retryPolicy &&
        (['maxAttempts', 'backoffMs'] as const).map((k) => (
          <label key={k}>
            {k === 'maxAttempts' ? 'Max attempts' : 'Backoff (ms)'}
            <input
              type="number"
              value={e.retryPolicy![k]}
              onChange={(ev) =>
                update({ ...e, retryPolicy: { ...e.retryPolicy!, [k]: Number(ev.target.value) } })
              }
            />
          </label>
        ))}
      <details>
        <summary>Analysis metadata</summary>
        <div className="column">
          <label>
            Business workflow
            <input
              value={facts.workflow || ''}
              placeholder="Describe the interaction"
              maxLength={120}
              onChange={(ev) => changeFacts({ workflow: ev.target.value || undefined })}
            />
          </label>
          <label>
            Baseline latency (ms)
            <input
              type="number"
              min={0}
              max={3600000}
              value={facts.latencyMs ?? ''}
              onChange={(ev) =>
                changeFacts({ latencyMs: ev.target.value === '' ? undefined : Number(ev.target.value) })
              }
            />
          </label>
          {(
            [
              ['idempotent', 'Idempotent operation'],
              ['encrypted', 'Encrypted transport'],
              ['timeoutDisabled', 'Timeout disabled'],
              ['transactionalOutbox', 'Transactional outbox'],
              ['cachedData', 'Usable cached response'],
            ] as const
          )
            .filter(([key]) => key !== 'transactionalOutbox' || asyncLink)
            .map(([key, label]) => (
              <label key={key}>
                {label}
                <select
                  value={String(facts[key] ?? '')}
                  onChange={(ev) => {
                    const value = ev.target.value === '' ? undefined : ev.target.value === 'true'
                    update({
                      ...e,
                      semantics: { ...facts, [key]: value },
                      ...(key === 'timeoutDisabled' && value ? { timeoutMs: undefined } : {}),
                    })
                  }}
                >
                  <option value="">Unknown</option>
                  <option value="true">Yes</option>
                  <option value="false">No</option>
                </select>
              </label>
            ))}
          <label>
            Alternative path
            <select
              value={facts.alternativeEdgeId || ''}
              onChange={(ev) => changeFacts({ alternativeEdgeId: ev.target.value || undefined })}
            >
              <option value="">None recorded</option>
              {g.edges
                .filter(
                  (other) =>
                    other.sourceNodeId === e.sourceNodeId &&
                    other.targetNodeId !== e.targetNodeId &&
                    other.dependencyType === 'OPTIONAL',
                )
                .map((other) => (
                  <option key={other.id} value={other.id}>
                    {g.nodes.find((n) => n.id === other.targetNodeId)?.displayName} · {other.protocol}
                  </option>
                ))}
            </select>
          </label>
          <small>Use an optional link from this caller to a different provider.</small>
        </div>
      </details>
      <label>
        Description
        <textarea
          value={e.description || ''}
          onChange={(ev) => update({ ...e, description: ev.target.value })}
        />
      </label>
    </div>
  )
}
export const tabs = [
  ['Properties', SlidersHorizontal],
  ['AI assistant', Sparkles],
  ['Recommendations', Lightbulb],
  ['Change proposals', GitPullRequest],
  ['Source citations', BookOpen],
  ['Decision history', FileCheck2],
] as const
export function Inspector({
  model,
  g,
  change,
  selection,
  select,
  tab,
  choose,
  connect,
  issues,
  validate,
}: {
  model: Architecture
  g: Graph
  change: (g: Graph) => void
  selection: string[]
  select: (ids: string[]) => void
  tab: number
  choose: (n: number) => void
  connect: (from: string, to: Component) => void
  issues: Issue[]
  validate: () => void
}) {
  const id = selection[0],
    node = g.nodes.find((n) => n.id === id),
    edge = g.edges.find((e) => e.id === id),
    group = g.groups.find((f) => f.id === id)
  const citations = (node ? [node] : g.nodes).flatMap(
    (n) => n.evidenceReferences?.map((ref) => ({ ...ref, name: n.displayName })) || [],
  )
  if (!node)
    for (const d of g.decisions)
      for (const r of d.evidenceReferences || []) citations.push({ ...r, name: d.title })
  return (
    <>
      <div className="row right-tabs">
        {tabs.map(([label, Icon], i) => (
          <IconButton key={i} label={label} aria-pressed={tab === i} onClick={() => choose(i)}>
            <Icon />
          </IconButton>
        ))}
      </div>
      <div className="pane-content column">
        <h3>{tabs[tab][0]}</h3>
        {model.branch.name !== 'main' && [1, 2, 3].includes(tab) && (
          <small>AI changes and reports open the main branch.</small>
        )}
        {tab === 0 ? (
          selection.length > 1 ? (
            <p>{selection.length} selected. Use the toolbar to group, duplicate or delete.</p>
          ) : node ? (
            <NodeForm
              key={id}
              node={node}
              g={g}
              update={(updated) => change({ ...g, nodes: g.nodes.map((n) => (n.id === id ? updated : n)) })}
              connect={(to) => connect(id, to)}
            />
          ) : edge ? (
            <EdgeForm
              edge={edge}
              g={g}
              update={(updated) => change({ ...g, edges: g.edges.map((e) => (e.id === id ? updated : e)) })}
            />
          ) : group ? (
            <>
              <label>
                Group name
                <input
                  value={group.name}
                  onChange={(e) =>
                    change({
                      ...g,
                      groups: g.groups.map((a) => (a.id === id ? { ...a, name: e.target.value } : a)),
                    })
                  }
                />
              </label>
              <p>
                {g.nodes.filter((n) => n.groupId === id).length} components. Drag the frame to move its
                members.
              </p>
            </>
          ) : (
            <>
              <p>Select a component or connection to edit it. Drag between handles to connect components.</p>
              <div className="section-title">Canvas</div>
              <div className="row spread">
                Components<strong>{g.nodes.length}</strong>
              </div>
              <div className="row spread">
                Connections<strong>{g.edges.length}</strong>
              </div>
              <div className="row spread">
                Groups<strong>{g.groups.length}</strong>
              </div>
              <div className="section-title">Layers</div>
              <div>
                {[...g.groups, ...g.nodes, ...g.edges].map((item) => (
                  <button className="side-link" key={item.id} onClick={() => select([item.id])}>
                    {'displayName' in item ? (
                      <>
                        <Glyph node={item} />
                        {item.displayName}
                      </>
                    ) : 'protocol' in item ? (
                      <>
                        <Link2 />
                        {item.protocol} · {item.id.slice(0, 6)}
                      </>
                    ) : (
                      item.name
                    )}
                  </button>
                ))}
              </div>
            </>
          )
        ) : tab === 1 ? (
          <>
            <p>Describe a new system and review a local model’s proposal before saving it.</p>
            <a className="btn primary" href={'#/generate/' + model.projectId}>
              <Sparkles />
              Generate with AI
            </a>
            <p>
              Request a change to the saved version. Inspect the patch and affected callers before approval.
            </p>
            <a className="btn" href={'#/modify/' + model.projectId + '/' + model.id}>
              <GitPullRequest />
              Modify with AI
            </a>
          </>
        ) : tab === 2 ? (
          <>
            <p>
              These checks use the current draft. Review design risks and simulated failures on the saved
              version.
            </p>
            <a className="text-link" href={'#/health/' + model.projectId + '/' + model.id}>
              View health report
            </a>
            <a className="text-link" href={'#/simulation/' + model.projectId + '/' + model.id}>
              Simulate a failure
            </a>
            <button className="btn" onClick={validate}>
              Check graph
            </button>
            {issues.map((issue, i) => (
              <div key={i}>
                <Unlink />
                <strong>{title(issue.code)}</strong>
                <p>
                  {issue.code === 'DISCONNECTED_COMPONENTS'
                    ? 'Check whether the separate clusters should communicate. Add a connection only if they do.'
                    : 'Review the affected component properties before saving.'}
                </p>
              </div>
            ))}
          </>
        ) : tab === 3 ? (
          <>
            <a className="btn" href={'#/modify/' + model.projectId + '/' + model.id}>
              Review AI changes
            </a>
            {g.proposals.map((p) => (
              <article key={p.id}>
                <span className="tag">{title(p.status)}</span>
                <p>{p.summary}</p>
              </article>
            ))}
            <a className="btn" href={'#/ground/' + model.projectId + '/' + model.id}>
              Review delivery requirements
            </a>
          </>
        ) : tab === 4 ? (
          <>
            {!citations.length && <p>No references attached.</p>}
            {citations.map((r) => (
              <article key={r.id}>
                <strong>{r.name}</strong>
                <small style={{ overflowWrap: 'anywhere' }}>Chunk {r.chunkId}</small>
                <Citation
                  project={model.projectId}
                  source={r}
                  label={'View excerpt · v' + r.documentRevision}
                />
              </article>
            ))}
            <small>Only accessible project documents can be opened.</small>
          </>
        ) : (
          <>
            <a
              className="btn"
              href={'#/decisions/' + model.projectId + '/' + model.id + '/' + model.branch.name}
            >
              Manage decisions
            </a>
            <DecisionHistory model={model} />
          </>
        )}
      </div>
    </>
  )
}

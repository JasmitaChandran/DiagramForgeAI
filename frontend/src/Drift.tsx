import { useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { ScanLine, Upload, GitPullRequest } from 'lucide-react'
import { type Architecture, type Graph, type Kind, blank, title } from './graph'
import { api, ask, cache, pages, notify, resource } from './state'
import { Busy, Failure } from './common'
import { Diagram, VersionPicker, useVersion } from './ExploreShared'
import { arrange } from './layout'
import { saved } from './History'
import './modify.css'

const formats = {
  COMPOSE: 'Docker Compose',
  OPENAPI: 'OpenAPI JSON or YAML',
  KUBERNETES: 'Kubernetes',
  SPRING_YAML: 'Spring Boot YAML',
  SPRING_PROPERTIES: 'Spring Boot properties',
} as const
type Format = keyof typeof formats
type FileInput = { format: Format; entity?: string; text: string }
type Input = {
  versionId: string
  files: FileInput[]
  mapping: Record<string, string>
  completeInventory: boolean
}
type Finding = {
  id: string
  classification: string
  kind: string
  nodeId?: string
  edgeId?: string
  entity?: string
  expected?: string
  observed?: string
  explanation: string
  actionable: boolean
}
type Material = {
  name: string
  type: Kind
  inventory: boolean
  images: string[]
  technologies: string[]
  ports: { number: number; protocol: string; scope: string }[]
  networks: string[]
  protocols: string[]
  endpoints: { method: string; path: string }[]
  inputs: number[]
}
type Connection = {
  from: string
  to: string
  protocol?: string
  port?: number
  relation: string
  input: number
}
type Report = {
  versionId: string
  observed: { services: Record<string, Material>; links: Connection[] }
  mapping: Record<string, string>
  findings: Finding[]
}
type Proposal = {
  id: string
  baseVersionId: string
  branch: string
  revision: number
  state: string
  createdAt: string
}
type Review = { proposal: Proposal; before: Graph; after: Graph; findings: Finding[] }

function ObservedGraph({ report }: { report: Report }) {
  const services = Object.values(report.observed.services)
  const names = Array.from(
    new Set([...services.map((s) => s.name), ...report.observed.links.flatMap((e) => [e.from, e.to])]),
  )
  const graph: Graph = {
    ...blank(),
    nodes: names.map((name, i) => {
      const service = report.observed.services[name]
      return {
        id: name,
        position: { x: 48 + (i % 4) * 240, y: 40 + Math.floor(i / 4) * 125 },
        dimensions: { width: 195, height: 75 },
        displayName: name,
        componentType: service?.type || 'CUSTOM',
        technology: service?.technologies.join(' / ') || (!service ? 'Unresolved target' : undefined),
      }
    }),
    edges: report.observed.links.map((e, i) => ({
      id: 'observed-' + i,
      sourceNodeId: e.from,
      targetNodeId: e.to,
      protocol: e.protocol || 'Startup order',
      communicationType:
        e.protocol === 'SQL'
          ? 'DATABASE_ACCESS'
          : e.protocol === 'RESP'
            ? 'CACHE_ACCESS'
            : e.relation === 'STARTUP_ORDER'
              ? 'SYNCHRONOUS'
              : 'EVENT_DRIVEN',
      dependencyType: 'OPTIONAL',
      failureBehavior: 'DEGRADE',
      criticality: 'LOW',
    })),
  }
  const layout = useQuery({
    queryKey: ['observed-layout', report.observed],
    queryFn: () => arrange(graph),
    staleTime: Infinity,
  })
  return (
    <Diagram
      key={layout.data ? 'arranged' : 'initial'}
      graph={layout.data || graph}
      label="Observed configuration graph"
      highlights={Object.fromEntries(
        services
          .filter((s) => s.inventory && !Object.values(report.mapping).includes(s.name))
          .map((s) => [s.name, 'added']),
      )}
    />
  )
}

function ObservedFacts({ report }: { report: Report }) {
  const services = Object.values(report.observed.services)
  return (
    <details className="card explore-details">
      <summary>Extracted configuration facts</summary>
      {!services.length && <p>No supported entities extracted.</p>}
      <div className="explore-grid">
        {services.map((s) => (
          <article key={s.name} className="fact">
            <h3>{s.name}</h3>
            <small>Input {s.inputs.join(', ')}</small>
            {s.images.length > 0 && <p>Image · {s.images.join(', ')}</p>}
            {s.ports.length > 0 && (
              <p>
                Ports ·{' '}
                {s.ports
                  .map((p) => p.number + '/' + p.protocol.toLowerCase() + ' (' + title(p.scope) + ')')
                  .join(', ')}
              </p>
            )}
            {s.networks.length > 0 && <p>Networks · {s.networks.join(', ')}</p>}
            {s.protocols.length > 0 && <p>Listeners · {s.protocols.join(', ')}</p>}
            {s.endpoints.length > 0 && (
              <ul>
                {s.endpoints.map((e) => (
                  <li key={e.method + e.path}>
                    <code>
                      {e.method} {e.path}
                    </code>
                  </li>
                ))}
              </ul>
            )}
          </article>
        ))}
      </div>
      {report.observed.links.length > 0 && (
        <ul>
          {report.observed.links.map((e, i) => (
            <li key={i}>
              {e.from} → {e.to} · {e.protocol || title(e.relation)}
              {e.port ? ' · port ' + e.port : ''} · Input {e.input}
            </li>
          ))}
        </ul>
      )}
    </details>
  )
}
const classes = ['CONFIRMED_MISMATCH', 'POSSIBLE_MISMATCH', 'UNVERIFIABLE', 'MATCH']
function FindingRows({
  findings,
  selected,
  toggle,
}: {
  findings: Finding[]
  selected?: string[]
  toggle?: (id: string) => void
}) {
  return (
    <div className="explore-findings">
      {findings.map((f) => (
        <div className="finding" key={f.id}>
          <div className="row flex-wrap">
            <span className={'drift-status ' + f.classification}>{title(f.classification)}</span>
            <strong>{title(f.kind)}</strong>
            {f.entity && <small>{f.entity}</small>}
          </div>
          <p>{f.explanation}</p>
          {f.expected && <small>Intended · {f.expected}</small>}
          {f.observed && <small>Configuration · {f.observed}</small>}
          {toggle && f.actionable && (
            <label className="row">
              <input type="checkbox" checked={selected?.includes(f.id)} onChange={() => toggle(f.id)} />
              Include this finding
            </label>
          )}
        </div>
      ))}
    </div>
  )
}

function ReviewProposal({ path, id, close }: { path: string; id: string; close: () => void }) {
  const query = useQuery({ queryKey: [path, id], queryFn: () => api<Review>(path + '/' + id) })
  const resolve = useMutation({
    mutationFn: (accept: boolean) =>
      api<{ review: Review; saved?: Architecture }>(path + '/' + id + '/resolve', 'POST', { accept }),
    onSuccess: (result) => {
      cache.setQueryData([path, id], result.review)
      void cache.invalidateQueries({ queryKey: [path] })
      if (result.saved) saved(result.saved)
      notify(result.saved ? 'Drift proposal applied' : 'Drift proposal rejected')
    },
  })
  const review = query.data
  const highlights = (g: Graph, other: Graph) =>
    Object.fromEntries(
      [...g.nodes, ...g.edges].flatMap((element) => {
        const existing = [...other.nodes, ...other.edges].find((v) => v.id === element.id)
        if (!existing) return [[element.id, 'added']]
        return JSON.stringify(existing) !== JSON.stringify(element) ? [[element.id, 'modified']] : []
      }),
    )
  return (
    <section className="column changes" aria-label="Drift proposal review">
      <div className="row spread">
        <h2>Drift proposal review</h2>
        <button className="btn" onClick={close}>
          Close review
        </button>
      </div>
      {query.error ? (
        <Failure error={query.error} />
      ) : !review ? (
        <Busy />
      ) : (
        <>
          <div className="row flex-wrap">
            <span className="tag">{title(review.proposal.state)}</span>
            <small>
              Base {review.proposal.baseVersionId.slice(0, 8)} · {review.proposal.branch}
            </small>
          </div>
          <div className="explore-grid">
            <Diagram
              graph={review.before}
              label="Original architecture"
              highlights={highlights(review.before, review.after)}
            />
            <Diagram
              graph={review.after}
              label="Proposed architecture"
              highlights={highlights(review.after, review.before)}
            />
          </div>
          <div className="card">
            <FindingRows findings={review.findings} />
          </div>
          {resolve.error && <Failure error={resolve.error} />}
          {review.proposal.state === 'OPEN' && (
            <div className="row end flex-wrap">
              <button
                className="btn"
                disabled={resolve.isPending}
                onClick={async () => {
                  if (await ask('Close this proposal?', 'Reject proposal')) resolve.mutate(false)
                }}
              >
                Reject
              </button>
              <button
                className="btn primary"
                disabled={resolve.isPending}
                onClick={async () => {
                  if (
                    await ask(
                      'Save the reviewed configuration changes as a new architecture version?',
                      'Apply proposal',
                    )
                  )
                    resolve.mutate(true)
                }}
              >
                Apply drift proposal
              </button>
            </div>
          )}
        </>
      )}
    </section>
  )
}

export default function Drift({ model }: { model: Architecture }) {
  const path = resource(model.projectId, model.id)
  const proposalPath = path + '/drift/proposals'
  const [versionId, setVersion] = useState(model.version.id)
  const version = useVersion(model, path, versionId)
  const [format, setFormat] = useState<Format>('COMPOSE')
  const [entity, setEntity] = useState('')
  const [files, setFiles] = useState<(FileInput & { filename: string })[]>([])
  const [mapping, setMapping] = useState<Record<string, string>>({})
  const [completeInventory, setComplete] = useState(false)
  const [selected, setSelected] = useState<string[]>([])
  const [filter, setFilter] = useState('')
  const [review, setReview] = useState('')
  const [inputError, setInputError] = useState('')
  const [dirty, setDirty] = useState(false)
  const [reading, setReading] = useState(false)
  const request: Input = {
    versionId,
    files: files.map(({ format, entity, text }) => ({ format, entity, text })),
    mapping,
    completeInventory,
  }
  const results = useMutation({
    mutationFn: (input: Input) => api<Report>(path + '/drift', 'POST', input),
    onSuccess: () => setSelected([]),
  })
  const history = useQuery({ queryKey: [proposalPath], queryFn: () => pages<Proposal>(proposalPath) })
  const proposal = useMutation({
    mutationFn: () =>
      api<Review>(proposalPath, 'POST', {
        input: request,
        branch: model.branch.name,
        revision: model.branch.revision,
        selected,
      }),
    onSuccess: (result) => {
      cache.setQueryData([proposalPath, result.proposal.id], result)
      void cache.invalidateQueries({ queryKey: [proposalPath] })
      setReview(result.proposal.id)
      notify('Drift proposal saved for review')
    },
  })
  const report = results.data?.versionId === versionId ? results.data : undefined
  const busy = results.isPending || proposal.isPending || reading
  async function upload(chosen: File[]) {
    setInputError('')
    setReading(true)
    try {
      if (
        files.length + chosen.length > 8 ||
        chosen.reduce((n, f) => n + f.size, 0) +
          files.reduce((n, f) => n + new TextEncoder().encode(f.text).length, 0) >
          100000
      )
        throw new Error('Choose at most eight files totalling 100 KB.')
      const next = await Promise.all(
        chosen.map(async (f) => ({
          format,
          entity: entity.trim() || undefined,
          filename: f.name,
          text: new TextDecoder('utf-8', { fatal: true }).decode(await f.arrayBuffer()),
        })),
      )
      setFiles([...files, ...next])
      setMapping({})
      setDirty(true)
    } catch (e) {
      setInputError(
        e instanceof Error && e.message.startsWith('Choose at most')
          ? e.message
          : 'Use UTF-8 configuration files.',
      )
    } finally {
      setReading(false)
    }
  }
  return (
    <div className="column exploration changes">
      <p>
        Compare a saved diagram with declarations in uploaded files. The report describes configuration
        evidence and does not measure production behavior.
      </p>
      <section className="card column">
        <VersionPicker
          model={model}
          path={path}
          value={versionId}
          change={(id) => {
            setVersion(id)
            setMapping({})
            setDirty(true)
          }}
        />
        <div className="explore-grid">
          <label>
            Configuration format
            <select disabled={busy} value={format} onChange={(e) => setFormat(e.target.value as Format)}>
              {Object.entries(formats).map(([key, label]) => (
                <option key={key} value={key}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          {(format === 'OPENAPI' || format.startsWith('SPRING')) && (
            <label>
              Configuration entity{format === 'OPENAPI' ? ' (required)' : ' (optional)'}
              <input
                value={entity}
                maxLength={80}
                onChange={(e) => setEntity(e.target.value)}
                placeholder="Enter the service name"
              />
            </label>
          )}
        </div>
        <label className="file-select">
          <Upload /> Add configuration files
          <input
            type="file"
            aria-label="Configuration files"
            accept=".yaml,.yml,.json,.properties"
            multiple
            disabled={busy || (format === 'OPENAPI' && !entity.trim())}
            onChange={(e) => {
              const selected = Array.from(e.target.files || [])
              e.target.value = ''
              if (selected.length) void upload(selected)
            }}
          />
        </label>
        {inputError && <p role="alert">{inputError}</p>}
        <ol className="staged-config">
          {files.map((file, index) => (
            <li key={index} className="row spread flex-wrap">
              <span>
                Input {index + 1} · {file.filename} · {formats[file.format]}
                {file.entity ? ' · ' + file.entity : ''}
              </span>
              <button
                className="btn small"
                disabled={busy}
                onClick={() => {
                  setFiles(files.filter((_, i) => i !== index))
                  setMapping({})
                  setDirty(true)
                }}
              >
                Remove input {index + 1}
              </button>
            </li>
          ))}
        </ol>
        <label className="row">
          <input
            type="checkbox"
            disabled={busy}
            checked={completeInventory}
            onChange={(e) => {
              setComplete(e.target.checked)
              setDirty(true)
            }}
          />
          Treat supplied Compose and Kubernetes files as a complete service inventory
        </label>
        <button
          className="btn primary self-start"
          disabled={!files.length || busy || !version.data}
          onClick={() => {
            setDirty(false)
            results.mutate(request)
          }}
        >
          <ScanLine />
          {results.isPending ? 'Comparing…' : 'Compare configuration'}
        </button>
        {results.error && <Failure error={results.error} />}
        {version.error && <Failure error={version.error} />}
      </section>
      {report && version.data && (
        <>
          {dirty && <p role="status">Run the comparison again to use the latest inputs and mappings.</p>}
          <div className="explore-grid" aria-label="Configuration comparison">
            <Diagram
              key={versionId}
              graph={version.data.graph}
              label="Intended architecture"
              highlights={Object.fromEntries(
                report.findings
                  .filter((f) => f.nodeId && f.classification.endsWith('MISMATCH'))
                  .map((f) => [f.nodeId!, 'modified']),
              )}
            />
            <ObservedGraph report={report} />
          </div>
          <ObservedFacts report={report} />
          <details className="card explore-details">
            <summary>Map architecture components</summary>
            <div className="explore-grid">
              {version.data.graph.nodes.map((n) => (
                <label key={n.id}>
                  {n.displayName}
                  <select
                    aria-label={'Map ' + n.displayName}
                    value={mapping[n.id] || ''}
                    disabled={busy}
                    onChange={(e) => {
                      const next = { ...mapping }
                      if (e.target.value) next[n.id] = e.target.value
                      else delete next[n.id]
                      setMapping(next)
                      setDirty(true)
                    }}
                  >
                    <option value="">
                      {report.mapping[n.id] ? 'Automatic · ' + report.mapping[n.id] : 'Automatic matching'}
                    </option>
                    {Object.keys(report.observed.services).map((name) => (
                      <option key={name}>{name}</option>
                    ))}
                  </select>
                </label>
              ))}
            </div>
          </details>
          <section className="card column">
            <div className="row spread flex-wrap">
              <h2>Drift findings</h2>
              <select aria-label="Filter findings" value={filter} onChange={(e) => setFilter(e.target.value)}>
                <option value="">All findings</option>
                {classes.map((c) => (
                  <option value={c} key={c}>
                    {title(c)} · {report.findings.filter((f) => f.classification === c).length}
                  </option>
                ))}
              </select>
            </div>
            <FindingRows
              findings={report.findings.filter((f) => !filter || f.classification === filter)}
              selected={selected}
              toggle={(id) =>
                setSelected(selected.includes(id) ? selected.filter((v) => v !== id) : [...selected, id])
              }
            />
            {proposal.error && <Failure error={proposal.error} />}
            {versionId !== model.version.id && (
              <small>Switch to the current branch head to create a change proposal.</small>
            )}
            <button
              className="btn primary self-start"
              disabled={
                busy || dirty || !selected.length || versionId !== model.version.id || selected.length > 100
              }
              onClick={() => proposal.mutate()}
            >
              <GitPullRequest />
              Create drift proposal {selected.length > 0 && '(' + selected.length + ')'}
            </button>
          </section>
        </>
      )}
      <section className="card column">
        <h2>Drift proposals</h2>
        {history.error ? (
          <Failure error={history.error} />
        ) : !history.data ? (
          <Busy />
        ) : !history.data.length ? (
          <p>No drift proposals saved.</p>
        ) : (
          history.data.map((p) => (
            <button key={p.id} className="btn self-start" onClick={() => setReview(p.id)}>
              {p.branch} · {title(p.state)} · {p.id.slice(0, 8)}
            </button>
          ))
        )}
      </section>
      {review && <ReviewProposal path={proposalPath} id={review} close={() => setReview('')} />}
    </div>
  )
}

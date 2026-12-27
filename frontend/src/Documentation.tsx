import { useEffect, useState } from 'react'
import { useMutation, useQueries, useQuery } from '@tanstack/react-query'
import { BookOpen, Clipboard, Download, FileUp, Sparkles } from 'lucide-react'
import { type Architecture, type Version, title } from './graph'
import { api, ask, base, cache, collection, download, go, notify, pages, resource } from './state'
import { Busy, Failure, Modal } from './common'
import { Diagram, VersionPicker, useVersion } from './ExploreShared'
import { Citation, type Hit } from './Evidence'
import { targets } from './Simulation'
import type { Report } from './Audit'
import { saved } from './History'
import { Activity } from './Activity'
import {
  composeDocument,
  sections,
  graphJson,
  markdown,
  mermaid,
  plantUml,
  svg,
  html,
  sources,
  type Section,
  type Commentary,
  type Workflow,
  type SimulationEvidence,
} from './documentEngine'
import './documentation.css'

const formats = {
  MARKDOWN: ['Markdown', 'md', 'text/markdown'],
  HTML: ['HTML', 'html', 'text/html'],
  JSON: ['JSON', 'json', 'application/json'],
  MERMAID: ['Mermaid', 'mmd', 'text/plain'],
  PLANTUML: ['PlantUML', 'puml', 'text/plain'],
  SVG: ['SVG', 'svg', 'image/svg+xml'],
  PNG: ['PNG', 'png', 'image/png'],
  PDF: ['PDF', 'pdf', 'application/pdf'],
} as const
type Format = keyof typeof formats
type Action = 'COPY' | 'DOWNLOAD' | 'PRINT'
type HistoryEntry = { id: string; versionId: string; format: Format; action: Action; createdAt: string }
type Job = { id: string; state: string; result?: Commentary; failure?: string }
type Scenario = SimulationEvidence['scenario']
const scenarioKinds = Object.keys(targets)
const isLink = (kind: string) => kind === 'NETWORK_TIMEOUT' || kind === 'INCREASED_LATENCY'
const mime = (format: Format) => formats[format][2]

async function rasterize(image: string) {
  const url = URL.createObjectURL(new Blob([image], { type: mime('SVG') }))
  try {
    const picture = new Image()
    picture.src = url
    await picture.decode()
    const canvas = document.createElement('canvas')
    canvas.width = picture.naturalWidth * 2
    canvas.height = picture.naturalHeight * 2
    const context = canvas.getContext('2d')
    if (!context) throw new Error('Canvas rendering is unavailable.')
    context.drawImage(picture, 0, 0, canvas.width, canvas.height)
    return await new Promise<Blob>((resolve, reject) =>
      canvas.toBlob(
        (blob) => (blob ? resolve(blob) : reject(new Error('Could not encode the diagram.'))),
        'image/png',
      ),
    )
  } finally {
    URL.revokeObjectURL(url)
  }
}
function printDocument(content: string) {
  return new Promise<void>((resolve, reject) => {
    const frame = document.createElement('iframe')
    frame.title = 'Printable architecture documentation'
    frame.className = 'document-print'
    frame.setAttribute('sandbox', 'allow-same-origin allow-modals')
    const cleanup = () => {
      frame.remove()
      window.clearTimeout(timer)
    }
    const timer = window.setTimeout(() => {
      cleanup()
      reject(new Error('The print preview did not load.'))
    }, 5000)
    frame.onload = () => {
      window.clearTimeout(timer)
      try {
        frame.contentWindow!.addEventListener('afterprint', cleanup, { once: true })
        frame.contentWindow!.focus()
        frame.contentWindow!.print()
        resolve()
        window.setTimeout(cleanup, 300000)
      } catch (error) {
        cleanup()
        reject(error)
      }
    }
    frame.srcdoc = content
    document.body.append(frame)
  })
}

export default function Documentation({ model }: { model: Architecture }) {
  const path = resource(model.projectId, model.id)
  const [versionId, setVersion] = useState(model.version.id)
  const version = useVersion(model, path, versionId)
  return (
    <div className="column docs-engine">
      <div className="card docs-card">
        <VersionPicker model={model} path={path} value={versionId} change={setVersion} />
      </div>
      {version.error ? (
        <Failure error={version.error} />
      ) : !version.data ? (
        <Busy />
      ) : (
        <DocumentEditor
          key={versionId}
          model={model}
          v={version.data}
          path={path}
          selectVersion={setVersion}
        />
      )}
    </div>
  )
}

function DocumentEditor({
  model,
  v,
  path,
  selectVersion,
}: {
  model: Architecture
  v: Version
  path: string
  selectVersion: (id: string) => void
}) {
  const [selected, select] = useState<Section[]>(sections.filter((s) => s !== 'AI-assisted commentary'))
  const [format, choose] = useState<Format>('MARKDOWN')
  const [showInputs, inputs] = useState(false)
  const [staged, setStaged] = useState<File>()
  const [editing, edit] = useState(false)
  const [error, fail] = useState<unknown>(null)
  const [exporting, working] = useState(false)
  const [query, search] = useState('')
  const [focus, component] = useState(v.graph.nodes[0]?.id || '')
  const [kind, setKind] = useState('NETWORK_TIMEOUT')
  const [target, setTarget] = useState('')
  const [latency, changeLatency] = useState(100)
  const exportsPath = path + '/documentation/exports'
  const jobPath = base(model.projectId) + '/jobs'
  const documentPath = base(model.projectId) + '/documents'
  const history = useQuery({
    queryKey: [path + '/timeline', model.version.id],
    queryFn: () => pages<Version>(path + '/timeline'),
  })
  const jobs = useMutation({
    mutationFn: () =>
      api<Job>(jobPath + '/documentation', 'POST', {
        architectureId: model.id,
        versionId: v.id,
        nodeId: focus,
      }),
    onSuccess: () =>
      select((value) =>
        value.includes('AI-assisted commentary') ? value : [...value, 'AI-assisted commentary'],
      ),
  })
  const jobId = jobs.data?.id
  const job = useQuery({
    queryKey: [jobPath, jobId],
    queryFn: () => api<Job>(jobPath + '/' + jobId),
    enabled: !!jobId,
    refetchInterval: (q) =>
      !q.state.data || ['QUEUED', 'RUNNING'].includes(q.state.data.state) ? 2500 : false,
  })
  const historyExports = useQuery({
    queryKey: [exportsPath],
    queryFn: () => api<HistoryEntry[]>(exportsPath),
  })
  const workflows = useQuery({
    queryKey: [path + '/workflows'],
    queryFn: () => pages<Workflow>(path + '/workflows'),
  })
  const audit = useQuery({
    queryKey: [path + '/documentation/audit', v.id],
    queryFn: () => api<Report>(path + '/audit', 'POST', { versionId: v.id }),
  })
  const scenario = useMutation({
    mutationFn: (scenario: Scenario) =>
      api<SimulationEvidence>(path + '/simulate', 'POST', { versionId: v.id, scenario }),
  })
  const evidence = useMutation({
    mutationFn: (query: string) =>
      api<{ hits: Hit[] }>(documentPath + '/search', 'POST', {
        query,
        mode: 'HYBRID',
        topK: 8,
        budget: 1800,
      }),
  })
  const attached = useQueries({
    queries: sources(v.graph)
      .filter(({ ref: r }) => [r.documentId, r.chunkId].every((s) => /^[0-9a-f-]{36}$/i.test(s)))
      .slice(0, 8)
      .map(({ ref: r }) => ({
        queryKey: [documentPath, r.documentId, r.chunkId, r.documentRevision],
        staleTime: 0,
        queryFn: async () => {
          const hit = await api<Hit>(documentPath + '/' + r.documentId + '/chunks/' + r.chunkId)
          if (hit.documentRevision !== r.documentRevision) throw new Error('Source revision has changed.')
          return hit
        },
      })),
  })
  const hits = evidence.data?.hits
  const content = composeDocument(v, {
    history: history.data,
    workflows: workflows.data,
    audit: audit.data,
    simulation: scenario.data,
    evidence: hits,
    attached: attached.flatMap((q) => (q.data ? [q.data] : [])),
    commentary: job.data?.result,
  }).filter((s) => selected.includes(s.name))
  const pending =
    history.isPending ||
    workflows.isPending ||
    audit.isPending ||
    scenario.isPending ||
    evidence.isPending ||
    attached.some((q) => q.isPending)
  const errors = [
    history.error,
    workflows.error,
    audit.error,
    scenario.error,
    evidence.error,
    jobs.error,
    job.error,
  ].filter(Boolean)
  const recorded = sources(
    v.graph,
    hits,
    attached.flatMap((q) => (q.data ? [q.data] : [])),
  )
  const running =
    jobs.isPending || (!!jobId && !job.error && (!job.data || ['QUEUED', 'RUNNING'].includes(job.data.state)))
  const onHead = model.branch.headId === v.id
  const requirements = useMutation({
    mutationFn: (form: FormData) => {
      const lines = (key: string) =>
        String(form.get(key) || '')
          .split(/\r?\n/)
          .map((s) => s.trim())
          .filter(Boolean)
      const requirements = { functional: lines('functional'), nonFunctional: lines('nonFunctional') }
      if (
        Object.values(requirements).some((lines) => lines.length > 32 || lines.some((s) => s.length > 4000))
      )
        throw new Error('Use up to 32 lines per category and 4,000 characters per line.')
      return api<Architecture>(path + '/commits', 'POST', {
        commit: {
          branch: model.branch.name,
          revision: model.branch.revision,
          message: 'Record documentation requirements',
        },
        graph: { ...v.graph, requirements },
      })
    },
    onSuccess: (next) => {
      saved(next)
      selectVersion(next.version.id)
      notify('Requirements saved in a new version')
    },
  })
  const importer = useMutation({
    mutationFn: async (file: File) => {
      if (file.size > 131072) throw new Error('The JSON architecture exceeds the upload limit.')
      const body = JSON.parse(await file.text())
      if (!body || body.schemaVersion !== 1 || typeof body.name !== 'string' || !body.graph)
        throw new Error('Select a DiagramForge architecture JSON export.')
      return api<Architecture>(collection(model.projectId) + '/import', 'POST', body)
    },
    onSuccess: (next) => {
      saved(next)
      notify('Architecture imported')
      go('editor/' + next.projectId + '/' + next.id)
    },
  })
  function value() {
    switch (format) {
      case 'MARKDOWN':
        return markdown(v, content)
      case 'HTML':
      case 'PDF':
        return html(v, content)
      case 'JSON':
        return graphJson(v)
      case 'MERMAID':
        return mermaid(v)
      case 'PLANTUML':
        return plantUml(v)
      case 'SVG':
      case 'PNG':
        return svg(v)
    }
  }
  async function execute(action: Action) {
    fail(null)
    working(true)
    try {
      const name =
        (v.name.replace(/[^a-zA-Z0-9_-]+/g, '-').slice(0, 80) || 'architecture') +
        '-' +
        v.id +
        '.' +
        formats[format][1]
      const data = value()
      if (action === 'PRINT') await printDocument(data)
      else if (action === 'COPY') {
        if (format === 'PNG')
          await navigator.clipboard.write([new ClipboardItem({ 'image/png': rasterize(data) })])
        else await navigator.clipboard.writeText(data)
      } else if (format === 'PNG') {
        const url = URL.createObjectURL(await rasterize(data))
        const a = document.createElement('a')
        a.href = url
        a.download = name
        a.click()
        setTimeout(() => URL.revokeObjectURL(url), 1000)
      } else download(name, data, mime(format))
      notify(
        action === 'COPY'
          ? 'Copied to clipboard'
          : action === 'PRINT'
            ? 'Print dialog opened'
            : 'Export prepared',
      )
      try {
        await api(exportsPath, 'POST', { versionId: v.id, format, action })
        void cache.invalidateQueries({ queryKey: [exportsPath] })
      } catch {
        fail(new Error('The export was prepared, but its history entry could not be saved.'))
      }
    } catch (e) {
      fail(e)
    } finally {
      working(false)
    }
  }
  const attachCount = attached.filter((q) => q.isError).length
  useEffect(() => {
    if (job.data?.state === 'SUCCEEDED' && job.data.result?.source.versionId !== v.id)
      fail(new Error('Commentary did not match the selected version.'))
  }, [job.data, v.id])
  return (
    <>
      <div className="card docs-card column">
        <div className="row spread flex-wrap">
          <strong>
            {v.name} · {v.id}
          </strong>
          {onHead && (
            <button className="btn" onClick={() => edit(true)}>
              Edit requirements
            </button>
          )}
        </div>
        <details>
          <summary>
            Select sections · {selected.length} of {sections.length}
          </summary>
          <button
            className="btn small"
            onClick={() => select(selected.length === sections.length ? [] : [...sections])}
          >
            {selected.length === sections.length ? 'Clear selection' : 'Select all'}
          </button>
          <div className="docs-sections">
            {sections.map((s) => (
              <label className="row" key={s}>
                <input
                  type="checkbox"
                  checked={selected.includes(s)}
                  onChange={() =>
                    select(selected.includes(s) ? selected.filter((v) => v !== s) : [...selected, s])
                  }
                />
                {s}
              </label>
            ))}
          </div>
        </details>
        <button
          className="text-link self-start"
          aria-expanded={showInputs}
          onClick={() => inputs(!showInputs)}
        >
          Evidence, simulation and commentary
        </button>
        {showInputs && (
          <div className="docs-inputs">
            <form
              className="column"
              onSubmit={(e) => {
                e.preventDefault()
                evidence.mutate(query.trim())
              }}
            >
              <h3 className="row">
                <BookOpen /> Project evidence
              </h3>
              <label>
                Evidence query
                <input value={query} maxLength={1000} required onChange={(e) => search(e.target.value)} />
              </label>
              <div className="row flex-wrap">
                <button className="btn" disabled={!query.trim() || evidence.isPending}>
                  Retrieve evidence
                </button>
                {hits && (
                  <button className="btn" type="button" onClick={() => evidence.reset()}>
                    Clear evidence search
                  </button>
                )}
              </div>
              {hits && <small>{hits.length} passages for review</small>}
            </form>
            <form
              className="column"
              onSubmit={(e) => {
                e.preventDefault()
                scenario.mutate({
                  kind,
                  targetId: target,
                  ...(kind === 'INCREASED_LATENCY' ? { addedLatencyMs: latency } : {}),
                })
              }}
            >
              <h3>Failure simulation</h3>
              <label>
                Fault
                <select
                  value={kind}
                  onChange={(e) => {
                    setKind(e.target.value)
                    setTarget('')
                  }}
                >
                  {scenarioKinds.map((k) => (
                    <option key={k} value={k}>
                      {title(k)}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Fault target
                <select value={target} required onChange={(e) => setTarget(e.target.value)}>
                  <option value="">Select a target</option>
                  {isLink(kind)
                    ? v.graph.edges.map((e) => (
                        <option key={e.id} value={e.id}>
                          {v.graph.nodes.find((n) => n.id === e.sourceNodeId)?.displayName} →{' '}
                          {v.graph.nodes.find((n) => n.id === e.targetNodeId)?.displayName} · {e.protocol}
                        </option>
                      ))
                    : v.graph.nodes
                        .filter((n) => targets[kind]?.includes(n.componentType))
                        .map((n) => (
                          <option key={n.id} value={n.id}>
                            {n.displayName}
                          </option>
                        ))}
                </select>
              </label>
              {kind === 'INCREASED_LATENCY' && (
                <label>
                  Extra latency assumption (ms)
                  <input
                    type="number"
                    value={latency}
                    required
                    min={1}
                    max={3600000}
                    onChange={(e) => changeLatency(Number(e.target.value))}
                  />
                </label>
              )}
              <div className="row flex-wrap">
                <button className="btn" disabled={!target || scenario.isPending}>
                  Include simulation
                </button>
                {scenario.data && (
                  <button type="button" className="btn" onClick={() => scenario.reset()}>
                    Clear simulation
                  </button>
                )}
              </div>
            </form>
            <div className="column">
              <h3 className="row">
                <Sparkles /> Local AI commentary
              </h3>
              <label>
                Component to explain
                <select value={focus} onChange={(e) => component(e.target.value)}>
                  {v.graph.nodes.map((n) => (
                    <option key={n.id} value={n.id}>
                      {n.displayName}
                    </option>
                  ))}
                </select>
              </label>
              <button className="btn self-start" disabled={!focus || running} onClick={() => jobs.mutate()}>
                Generate commentary
              </button>
              {running && <Busy text="Preparing commentary…" />}
              {running && jobId && <Activity path={jobPath} id={jobId} kind="Documentation" />}
              {job.data?.failure && <p role="status">Commentary unavailable · {title(job.data.failure)}</p>}
            </div>
          </div>
        )}
        {pending && <Busy text="Loading document sources…" />}
        {errors.map((e, i) => (
          <Failure key={i} error={e} />
        ))}
        {!!attachCount && (
          <small>
            {attachCount} attached excerpts could not be loaded. Their reference identifiers are preserved.
          </small>
        )}
        <div className="row flex-wrap">
          <label>
            Export format
            <select value={format} onChange={(e) => choose(e.target.value as Format)}>
              {Object.entries(formats).map(([id, [label]]) => (
                <option key={id} value={id}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <button
            className="btn primary"
            disabled={exporting || pending}
            onClick={() => void execute(format === 'PDF' ? 'PRINT' : 'DOWNLOAD')}
          >
            <Download />
            {format === 'PDF' ? 'Print / Save as PDF' : 'Download ' + formats[format][0]}
          </button>
          <button
            className="btn"
            disabled={exporting || pending || format === 'PDF'}
            onClick={() => void execute('COPY')}
          >
            <Clipboard />
            Copy to clipboard
          </button>
        </div>
        <small>
          Section selection applies to Markdown, HTML and PDF. Graph and diagram files include the saved
          graph.
        </small>
        {!!error && <Failure error={error} />}
      </div>
      <article className="card docs-card docs-preview" aria-label="Documentation preview">
        <h2>Document preview</h2>
        {!content.length && <p>Choose sections to preview.</p>}
        {content.map((s) => (
          <section key={s.name}>
            <h3>{s.name}</h3>
            <ul>
              {s.lines.map((l, i) => (
                <li key={i}>{l}</li>
              ))}
            </ul>
            {s.name === 'System architecture diagram' && (
              <Diagram graph={v.graph} label="Saved architecture diagram" />
            )}
            {s.name === 'Technical source citations' &&
              recorded.map(({ ref }) => (
                <Citation
                  key={ref.id}
                  project={model.projectId}
                  source={ref}
                  label={'Open citation · ' + ref.chunkId.slice(0, 8)}
                />
              ))}
          </section>
        ))}
      </article>
      <details className="card docs-card">
        <summary>Export history</summary>
        {historyExports.isPending ? (
          <Busy />
        ) : historyExports.error ? (
          <Failure error={historyExports.error} />
        ) : !historyExports.data?.length ? (
          <p>No exports recorded.</p>
        ) : (
          <ul>
            {historyExports.data.map((e) => (
              <li key={e.id}>
                {formats[e.format][0]} · {title(e.action)} · {e.versionId} ·{' '}
                {new Date(e.createdAt).toLocaleString()}
              </li>
            ))}
          </ul>
        )}
      </details>
      <div className="card docs-card column">
        <h3 className="row">
          <FileUp /> Import architecture JSON
        </h3>
        <label>
          DiagramForge JSON file
          <input
            type="file"
            accept=".json,application/json"
            onChange={(e) => setStaged(e.target.files?.[0])}
          />
        </label>
        <button
          className="btn self-start"
          disabled={!staged || importer.isPending}
          onClick={async () => {
            if (staged && (await ask('Create a separate architecture in this project?', 'Import JSON')))
              importer.mutate(staged)
          }}
        >
          Import as new architecture
        </button>
        {importer.error && <Failure error={importer.error} />}
      </div>
      {editing && (
        <Modal heading="Edit requirements" close={() => edit(false)}>
          <form
            className="column"
            onSubmit={(e) => {
              e.preventDefault()
              requirements.mutate(new FormData(e.currentTarget))
            }}
          >
            <p>Enter one requirement per line. Saving creates a new architecture version.</p>
            <label>
              Functional requirements
              <textarea
                name="functional"
                rows={5}
                defaultValue={v.graph.requirements?.functional.join('\n')}
              />
            </label>
            <label>
              Non-functional requirements
              <textarea
                name="nonFunctional"
                rows={5}
                defaultValue={v.graph.requirements?.nonFunctional.join('\n')}
              />
            </label>
            <button className="btn primary" disabled={requirements.isPending}>
              Save requirements
            </button>
            {requirements.error && <Failure error={requirements.error} />}
          </form>
        </Modal>
      )}
    </>
  )
}

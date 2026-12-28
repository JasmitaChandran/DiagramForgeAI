import { useState, useMemo, useRef } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ReactFlowProvider } from '@xyflow/react'
import { Sparkles, Check, Download } from 'lucide-react'
import {
  api,
  base,
  cache,
  collection,
  download,
  go,
  notify,
  resource,
  ask,
  useDocuments,
  useApp,
} from './state'
import { title, type Architecture, type Graph, type Project } from './graph'
import { Busy, Failure } from './common'
import { Sources, Citation, type EvidenceContext } from './Evidence'
import { Activity } from './Activity'
import { DraftFailure, type DraftIssue } from './DraftFailure'
import { Board } from './Board'
import { arrange } from './layout'
import { Checks, RetrievalNote } from './Compliance'
import { StepLabel } from './Journey'
import { downloadPng } from './png'

const examples = [
  [
    'Basic flow',
    'Design a system where users submit data and view saved records. Show how a request moves from a client through an API to a database.',
  ],
  [
    'Live updates',
    'Design a system where users see changes as they happen. Show how updates reach connected clients and how clients catch up after reconnecting.',
  ],
  [
    'Background tasks',
    'Design a system that accepts tasks, queues them for background processing and lets users check progress. Show how workers handle failures.',
  ],
] as const

const styles = [
  'AUTO',
  'MICROSERVICES',
  'MONOLITH',
  'MODULAR_MONOLITH',
  'EVENT_DRIVEN',
  'LAYERED',
  'HEXAGONAL',
  'SERVERLESS',
]
export type Proposal = {
  name: string
  graph: Graph
  summary: string
  model: string
  promptVersion: string
  style: string
  requirements: { functional: string[]; nonFunctional: string[] }
  assumptions: string[]
  risks: string[]
  warnings?: string[]
  context: EvidenceContext
  calls: { stage: string; attempt: number; latencyMs: number; inputTokens: number; outputTokens: number }[]
}
export type Job = {
  id: string
  state: string
  result: Proposal | null
  failure: string | null
  diagnostics?: DraftIssue[]
}
const terminal = (job?: Job) => !!job && ['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(job.state)

export default function Generate({ project }: { project: Project }) {
  const key = 'df-job-generation-' + project.id
  const path = base(project.id) + '/jobs'
  const [id, setId] = useState(sessionStorage.getItem(key) || '')
  const guided = useApp((s) => s.guided)
  const field = useRef<HTMLTextAreaElement>(null)
  const promptKey = 'df-job-prompt-' + project.id
  const styleKey = 'df-job-style-' + project.id
  const [prompt, update] = useState(() => sessionStorage.getItem(promptKey) || '')
  function edit(value: string) {
    update(value)
    sessionStorage.setItem(promptKey, value)
  }
  const docs = useDocuments(project.id)
  const indexed = docs.data?.filter((d) => d.state === 'INDEXED').length
  const [style, choose] = useState(() => sessionStorage.getItem(styleKey) || styles[0])
  const [busy, pending] = useState(false)
  const [error, fail] = useState<unknown>()
  const job = useQuery({
    queryKey: [path, id],
    queryFn: () => api<Job>(path + '/' + id),
    enabled: !!id,
    refetchInterval: (q) => (terminal(q.state.data) ? false : 8000),
  })
  const proposal = job.data?.result
  function reset() {
    sessionStorage.removeItem(key)
    setId('')
    fail(null)
  }
  function approved() {
    sessionStorage.removeItem(promptKey)
    sessionStorage.removeItem(styleKey)
    reset()
  }
  async function submit(cancel = false) {
    pending(true)
    fail(null)
    try {
      const result = cancel
        ? await api<Job>(path + '/' + id, 'DELETE')
        : await api<Job>(path, 'POST', { kind: 'GENERATION', prompt, style, rag: true })
      cache.setQueryData([path, result.id], result)
      sessionStorage.setItem(key, result.id)
      setId(result.id)
    } catch (e) {
      if (cancel) void job.refetch()
      fail(e)
    } finally {
      pending(false)
    }
  }
  return (
    <div className="generation column">
      <div className="row spread">
        <div>
          <StepLabel step={2} />
          <h1>{proposal ? 'Review proposal' : 'Generate architecture'}</h1>
        </div>
        {id && (terminal(job.data) || job.isError) && (
          <button className="btn" onClick={reset}>
            {proposal ? 'Dismiss proposal' : 'New request'}
          </button>
        )}
      </div>
      {!id ? (
        <form
          className="column card"
          onSubmit={(e) => {
            e.preventDefault()
            void submit()
          }}
        >
          <div>
            <h2>What are you building?</h2>
            <p>
              {guided ? (
                <>
                  Describe your system in <strong>System requirements</strong> or choose a starting point below and adapt it to your needs.
                </>
              ) : (
                'Describe who uses it, what they need to do and any technologies you already have in mind.'
              )}
            </p>
          </div>
          <div className="prompt-ideas">
            <small>Start with</small>
            {examples.map(([name, text]) => (
              <button
                type="button"
                key={name}
                onClick={async () => {
                  if (
                    !prompt.trim() ||
                    examples.some(([, example]) => example === prompt) ||
                    (await ask('Replace your current requirements with this example?', 'Use example'))
                  ) {
                    edit(text)
                    field.current?.focus()
                  }
                }}
              >
                {name}
              </button>
            ))}
          </div>
          <label>
            System requirements
            <textarea
              required
              ref={field}
              autoFocus={guided}
              maxLength={4000}
              rows={6}
              value={prompt}
              onChange={(e) => edit(e.target.value)}
              placeholder={
                guided
                  ? 'Who will use the system? What should they be able to do? Include any requirements or constraints.'
                  : 'Describe the system, its users, communication patterns and constraints…'
              }
            />
          </label>
          <div className="row spread">
            <small>{prompt.length} / 4000</small>
            <small>
              {indexed == null
                ? 'Project documents'
                : indexed
                  ? indexed + ' indexed · Relevant excerpts included automatically'
                  : 'No indexed documents · You can generate from the prompt alone'}
            </small>
          </div>
          <label>
            Architecture style
            <select
              value={style}
              onChange={(e) => {
                choose(e.target.value)
                sessionStorage.setItem(styleKey, e.target.value)
              }}
            >
              {styles.map((s) => (
                <option key={s} value={s}>
                  {s === 'AUTO' ? 'Recommend a style' : title(s)}
                </option>
              ))}
            </select>
          </label>
          <div className="row spread">
            <p>
              {guided ? (
                <>
                  {style === 'AUTO' && 'Unsure about style? Keep the default. '}
                  Click <strong>Generate proposal</strong> to review a draft.
                </>
              ) : (
                'Keep “Recommend a style” if unsure. You’ll review one draft before saving.'
              )}
            </p>
            <button className="btn primary" disabled={!prompt.trim() || busy}>
              <Sparkles />
              Generate proposal
            </button>
          </div>
        </form>
      ) : (
        <>
          {guided && (
            <p role="status">
              {proposal
                ? 'Check the diagram and review requirements. Choose Approve and save, then Create architecture to open the editor.'
                : job.isError || terminal(job.data)
                  ? 'Choose New request to edit the description, or go back to the dashboard to use a template.'
                  : 'Your diagram will appear here automatically. Follow the job activity below.'}
            </p>
          )}
          {job.isError && <Failure error={job.error} retry={job.refetch} />}
          {proposal?.graph && <Review proposal={proposal} project={project} clear={approved} />}
          {job.data?.failure === 'INVALID_DRAFT' ? (
            <DraftFailure issues={job.data.diagnostics} />
          ) : (
            job.data?.failure && (
              <p role="alert">
                {job.data.failure === 'MODEL_DISABLED'
                  ? 'Local generation is disabled on this server.'
                  : 'Generation failed · ' + title(job.data.failure)}{' '}
                No architecture was created.
              </p>
            )
          )}
          {job.data?.state === 'CANCELLED' && (
            <p role="status">Generation cancelled. No architecture was created.</p>
          )}
          <section className="card column">
            <div className="row spread">
              <h3>Job activity</h3>
              {!terminal(job.data) && (
                <button className="btn" disabled={busy} onClick={() => submit(true)}>
                  Cancel generation
                </button>
              )}
            </div>
            <Activity path={path} id={id} kind="Generation" />
          </section>
        </>
      )}
      {!!error && <Failure error={error} />}
      {guided && !proposal && (
        <div className="row spread generation-options">
          <a className="text-link" href={'#/dashboard/' + project.id}>
            Back to starting options
          </a>
          {!id && (
            <a className="text-link" href={'#/knowledge/' + project.id}>
              Add reference documents
            </a>
          )}
        </div>
      )}
    </div>
  )
}

function Review({
  proposal: p,
  project,
  clear,
}: {
  proposal: Proposal
  project: Project
  clear: () => void
}) {
  const guided = useApp((s) => s.guided)
  const approval = useRef<HTMLButtonElement>(null)
  const [selection, select] = useState<string[]>([])
  const [busy, pending] = useState(false)
  const [error, fail] = useState<unknown>()
  const layout = useQuery({
    queryKey: ['proposal-layout', p.graph.nodes[0].id],
    queryFn: () => arrange(p.graph),
  })
  const [draft, setDraft] = useState<Graph>()
  const graph = useMemo(
    () => draft ?? (layout.data && { ...layout.data, requirements: p.requirements }),
    [draft, layout.data, p.requirements],
  )
  if (!graph) return layout.isError ? <Failure error={layout.error} retry={layout.refetch} /> : <Busy />
  const payload = {
    schemaVersion: 1,
    name: p.name,
    description: p.summary,
    graph,
  }
  async function approve() {
    if (
      !(await ask(
        'Create “' + p.name + '” in ' + project.name + '? Existing architectures will stay unchanged.',
        'Create architecture',
      ))
    )
      return
    pending(true)
    try {
      const model = await api<Architecture>(collection(project.id) + '/import', 'POST', payload)
      cache.setQueryData([resource(project.id, model.id)], model)
      void cache.invalidateQueries({ queryKey: [collection(project.id)] })
      clear()
      notify('Architecture created')
      go('editor/' + project.id + '/' + model.id)
    } catch (e) {
      fail(e)
      pending(false)
    }
  }
  return (
    <>
      <section className="card column">
        <div className="row spread">
          <h2>{p.name}</h2>
          <span className="tag">
            {title(p.style)} · {p.model} · Prompt {p.promptVersion}
          </span>
        </div>
        <RetrievalNote context={p.context} />
        <p>{p.summary}</p>
        {draft && (
          <div className="row spread">
            <small>
              Edited draft · Original AI summary, decisions and assumptions may need review. Draft edits last
              until you leave this page.
            </small>
            <button className="btn" disabled={busy} onClick={() => setDraft(undefined)}>
              Reset draft fixes
            </button>
          </div>
        )}
        {p.warnings?.map((warning) => (
          <strong key={warning}>Review needed · {title(warning)}</strong>
        ))}
        <div className="proposal-board">
          <ReactFlowProvider>
            <Board graph={graph} change={() => {}} disabled selection={selection} select={select} />
          </ReactFlowProvider>
        </div>
        <div className="row spread">
          <small>
            New architecture · +{graph.nodes.length} components · +{graph.edges.length} links · +
            {graph.decisions.length} proposed {graph.decisions.length === 1 ? 'decision' : 'decisions'}
          </small>
          <div className="row">
            <button
              className="btn"
              disabled={busy}
              onClick={async () => {
                pending(true)
                fail(null)
                try {
                  await downloadPng(p.name, graph!, 'proposal')
                } catch (e) {
                  fail(e)
                } finally {
                  pending(false)
                }
              }}
            >
              <Download />
              Download PNG
            </button>
            <button
              className="btn"
              onClick={() => download('proposal.json', JSON.stringify({ ...p, graph }, null, 2))}
            >
              <Download />
              Proposal JSON
            </button>
            <button
              className="btn"
              onClick={() => document.getElementById('requirements-checks')?.scrollIntoView()}
            >
              Review requirements
            </button>
            <button
              className="btn primary"
              disabled={busy || p.warnings?.some((w) => w.startsWith('CONFLICTING_'))}
              ref={approval}
              onClick={approve}
            >
              <Check />
              Approve and save
            </button>
          </div>
        </div>
        {!!error && <Failure error={error} />}
      </section>
      <Checks
        project={project.id}
        graph={graph}
        sources={p.context.sources}
        blocked={busy}
        apply={async (next) => {
          setDraft(next)
          notify('Fix applied to draft. Review before saving.')
        }}
      />
      {guided && (
        <button
          className="text-link back-to-proposal"
          onClick={() => {
            approval.current?.scrollIntoView({ block: 'center' })
            approval.current?.focus({ preventScroll: true })
          }}
        >
          Return to diagram and approval
        </button>
      )}
      <div className="proposal-details">
        <section className="card column">
          <h3>User requirements</h3>
          <Lines heading="Functional" items={p.requirements.functional} />
          <Lines heading="Non-functional" items={p.requirements.nonFunctional} />
          <h3>Project evidence</h3>
          <Sources project={project.id} context={p.context} />
        </section>
        <section className="card column">
          <h3>Technology choices</h3>
          {graph.nodes.map((n) => (
            <div key={n.id}>
              <strong>{n.technology}</strong> ·{' '}
              {n.configuration?.technologyBasis === 'DOCUMENT_REQUIREMENT'
                ? 'Document requirement'
                : n.configuration?.technologyBasis === 'USER_SELECTION'
                  ? 'User selection'
                  : 'AI recommendation'}
              <p>{n.displayName}</p>
              {n.evidenceReferences?.map((ref) => (
                <Citation key={ref.id} project={project.id} source={ref} />
              ))}
            </div>
          ))}
          <h3>Proposed decisions</h3>
          {graph.decisions.map((d) => (
            <div key={d.id}>
              <strong>{d.title}</strong>
              <p>{d.rationale}</p>
              {d.evidenceReferences?.length ? (
                d.evidenceReferences.map((ref) => <Citation key={ref.id} project={project.id} source={ref} />)
              ) : (
                <small>AI recommendation</small>
              )}
            </div>
          ))}
          <Lines heading="Unresolved assumptions" items={p.assumptions} />
          <Lines heading="Potential risks" items={p.risks} />
        </section>
      </div>
      <details className="card">
        <summary>Review components, links and inference metrics</summary>
        {graph.nodes.map((n) => (
          <p key={n.id}>
            <strong>
              {n.displayName} · {n.technology}
            </strong>{' '}
            — {n.responsibilities?.join(', ')} {n.evidenceReferences?.map((ref) => ref.chunkId).join(', ')}
          </p>
        ))}
        {graph.edges.map((e) => (
          <p key={e.id}>
            {graph.nodes.find((n) => n.id === e.sourceNodeId)?.displayName} →{' '}
            {graph.nodes.find((n) => n.id === e.targetNodeId)?.displayName} · {e.protocol} ·{' '}
            {title(e.communicationType)}{' '}
            {e.retryPolicy && ' · ' + e.retryPolicy.maxAttempts + ' total attempts'}
          </p>
        ))}
        {p.calls.map((c) => (
          <p key={c.stage + c.attempt}>
            {title(c.stage)} #{c.attempt} · {c.latencyMs} ms · {c.inputTokens} input / {c.outputTokens} output
            tokens
          </p>
        ))}
      </details>
    </>
  )
}

function Lines({ heading, items }: { heading: string; items: string[] }) {
  return (
    <div>
      <strong>{heading}</strong>
      {items.length ? items.map((s, i) => <p key={i}>{s}</p>) : <p>None identified</p>}
    </div>
  )
}

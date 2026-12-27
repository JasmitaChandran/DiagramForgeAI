import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { BookOpen, Search } from 'lucide-react'
import type { Architecture, Graph } from './graph'
import { title } from './graph'
import { api, base, cache, ask, go, resource, collection, notify } from './state'
import { Busy, Failure, Modal } from './common'
import { Activity } from './Activity'

export type CitationRef = { documentId: string; documentRevision: string; chunkId: string }
export type Hit = CitationRef & {
  key: string
  title: string
  section: string
  page?: number
  excerpt: string
  score: number
}
export type EvidenceContext = { status: string; mode?: string; latencyMs?: number; sources: Hit[] }
export function Citation({
  project,
  source,
  label,
}: {
  project: string
  source: CitationRef
  label?: string
}) {
  const [open, show] = useState(false)
  const valid = [source.documentId, source.chunkId].every((s) => /^[a-f0-9-]{36}$/i.test(s))
  const url = base(project) + '/documents/' + source.documentId + '/chunks/' + source.chunkId
  const query = useQuery({
    queryKey: [url],
    queryFn: () => api<Hit>(url),
    enabled: open && valid,
    staleTime: 0,
    gcTime: 0,
  })
  return (
    <>
      <button type="button" className="text-link row" onClick={() => show(true)}>
        <BookOpen />
        {label || 'View excerpt'}
      </button>
      {open && (
        <Modal heading="Source excerpt" close={() => show(false)}>
          {!valid ? (
            <p>This reference has no indexed chunk.</p>
          ) : query.isFetching ? (
            <Busy />
          ) : query.isError ? (
            <Failure error={query.error} />
          ) : query.data?.documentRevision !== source.documentRevision ? (
            <p>Revision mismatch.</p>
          ) : (
            <>
              <h3>
                {query.data.title} · v{query.data.documentRevision}
              </h3>
              <p>
                {query.data.section} {query.data.page && '· Page ' + query.data.page}
              </p>
              <pre className="document">{query.data.excerpt}</pre>
              <small>Chunk {query.data.chunkId}</small>
            </>
          )}
        </Modal>
      )}
    </>
  )
}
export function Sources({ context, project }: { context: EvidenceContext; project: string }) {
  return (
    <div className="column">
      <small>
        {title(context.status)} {context.mode && ' · ' + title(context.mode)}{' '}
        {context.latencyMs != null && ' · Retrieval ' + context.latencyMs + ' ms'}
      </small>
      {context.sources.map((s) => (
        <article key={s.chunkId}>
          <Citation project={project} source={s} label={s.key + ' · ' + s.title} />
          <small>
            {s.section}
            {s.page ? ' · Page ' + s.page : ''}
          </small>
          <p>{s.excerpt}</p>
        </article>
      ))}
    </div>
  )
}

export function EvidenceSearch({ project }: { project: string }) {
  const [result, setResult] = useState<EvidenceContext>()
  const [error, fail] = useState<unknown>()
  const [busy, setBusy] = useState(false)
  return (
    <form
      className="card column evidence-search"
      onSubmit={async (e) => {
        e.preventDefault()
        const form = new FormData(e.currentTarget)
        fail(null)
        setBusy(true)
        setResult(undefined)
        try {
          const data = await api<{ mode: string; latencyMs: number; hits: Hit[] }>(
            base(project) + '/documents/search',
            'POST',
            {
              query: form.get('query'),
              mode: form.get('mode'),
              section: form.get('section') || undefined,
              topK: Number(form.get('k')),
              rerank: form.has('rerank'),
            },
          )
          setResult({
            status: data.hits.length ? 'RETRIEVED' : 'NO_MATCH',
            mode: data.mode,
            latencyMs: data.latencyMs,
            sources: data.hits,
          })
        } catch (err) {
          fail(err)
        } finally {
          setBusy(false)
        }
      }}
    >
      <label>
        Search project evidence
        <input required name="query" maxLength={4000} placeholder="What delivery guarantees are required?" />
      </label>
      <div className="row wrap">
        <label>
          Search mode
          <select name="mode">
            <option value="HYBRID">Hybrid</option>
            <option value="SEMANTIC">Semantic</option>
            <option value="LEXICAL">Full text</option>
          </select>
        </label>
        <label>
          Section
          <input name="section" placeholder="Any section" />
        </label>
        <label>
          Results
          <input name="k" type="number" min="1" max="20" defaultValue="5" />
        </label>
        <label className="row">
          <input name="rerank" type="checkbox" defaultChecked />
          Rerank
        </label>
        <button className="btn primary" disabled={busy}>
          <Search />
          Search evidence
        </button>
      </div>
      {busy && <Busy />}
      {!!error && <Failure error={error} />}
      {result && <Sources context={result} project={project} />}
    </form>
  )
}
type ReviewJob = {
  state: string
  failure?: string
  result?: {
    evidence: CitationRef
    recommendation: string
    risk: string
    model: string
    promptVersion: string
  }
}
type Change = {
  decisionConflicts?: string[]
  jobId?: string
  revision: number
  context: EvidenceContext
  warnings: string[]
  additions: Record<string, NonNullable<Graph['nodes'][number]['evidenceReferences']>>
  edges: string[]
  retry?: { maxAttempts: number; backoffMs: number }
  decision?: Graph['decisions'][number]
}
export function GroundChanges({ model }: { model: Architecture }) {
  const [result, review] = useState<Change>()
  const [error, fail] = useState<unknown>()
  const [busy, pending] = useState(false)
  const project = model.projectId
  const path = base(project) + '/jobs'
  const id = result?.jobId
  const job = useQuery({
    queryKey: [path, id],
    enabled: !!id,
    queryFn: () => api<ReviewJob>(path + '/' + id),
    refetchInterval: (q) => (['QUEUED', 'RUNNING'].includes(q.state.data?.state || '') ? 5000 : false),
  })
  const advice = job.data?.result
  const reviewing = !!id && !job.error && (!job.data || ['QUEUED', 'RUNNING'].includes(job.data.state))
  const g = model.version.graph
  const name = (id: string) => g.nodes.find((n) => n.id === id)?.displayName
  async function apply(c: Change) {
    if (
      !c.decision ||
      !!c.decisionConflicts?.length ||
      !(await ask(
        'Add the reviewed citations and decision, and update the listed retry policies?',
        'Save new version',
      ))
    )
      return
    pending(true)
    const graph = {
      ...g,
      decisions: [...g.decisions, c.decision],
      nodes: g.nodes.map((n) =>
        c.additions[n.id]
          ? { ...n, evidenceReferences: [...(n.evidenceReferences || []), ...c.additions[n.id]] }
          : n,
      ),
      edges: g.edges.map((e) => (c.edges.includes(e.id) ? { ...e, retryPolicy: c.retry } : e)),
    }
    try {
      const url = resource(project, model.id)
      const next = await api<Architecture>(url + '/graph?revision=' + c.revision, 'PUT', graph)
      cache.setQueryData([url], next)
      void cache.invalidateQueries({ queryKey: [collection(project)] })
      notify('Evidence changes saved')
      go('editor/' + project + '/' + model.id)
    } catch (e) {
      fail(e)
    } finally {
      pending(false)
    }
  }
  return (
    <section className="card column">
      <h2>Review delivery requirements</h2>
      <p>Check the saved message brokers and asynchronous links against your project documents.</p>
      <form
        className="column"
        onSubmit={async (e) => {
          e.preventDefault()
          pending(true)
          review(undefined)
          fail(null)
          try {
            const form = new FormData(e.currentTarget)
            review(
              await api<Change>(base(project) + '/jobs/ground', 'POST', {
                architectureId: model.id,
                revision: model.branch.revision,
                query: form.get('query'),
                review: form.has('review'),
              }),
            )
          } catch (e) {
            fail(e)
          } finally {
            pending(false)
          }
        }}
      >
        <label>
          Requirement to check
          <input
            required
            name="query"
            maxLength={1000}
            defaultValue="Asynchronous message delivery and retry attempts"
          />
        </label>
        <label className="row">
          <input type="checkbox" name="review" /> Ask local AI to review the change
        </label>
        <button className="btn" disabled={busy || reviewing}>
          Find supported changes
        </button>
      </form>
      {!!error && <Failure error={error} />}
      {result && (
        <>
          <Sources context={result.context} project={project} />
          {result.warnings.map((w) => (
            <strong key={w}>{title(w)}</strong>
          ))}
          {result.decision ? (
            <>
              <h3>Proposed decision · {result.decision.title}</h3>
              <p>{result.decision.rationale}</p>
              {Object.entries(result.additions).map(([id, refs]) => (
                <p key={id}>
                  {name(id)} · +{refs.length} sources
                </p>
              ))}
              {g.edges
                .filter((e) => result.edges.includes(e.id))
                .map((e) => (
                  <p key={e.id}>
                    {name(e.sourceNodeId)} → {name(e.targetNodeId)} · Attempts{' '}
                    {e.retryPolicy?.maxAttempts ?? 'unset'} → {result.retry?.maxAttempts} · Backoff{' '}
                    {result.retry?.backoffMs} ms
                  </p>
                ))}
              {id && (
                <>
                  <Activity path={path} id={id} kind="Review" />
                  {job.error && <Failure error={job.error} retry={job.refetch} />}
                  {job.data?.failure && (
                    <p role="alert">
                      AI review unavailable · {title(job.data.failure)}. The rule-based proposal is still
                      available.
                    </p>
                  )}
                  {advice && (
                    <article>
                      <h3>AI recommendation</h3>
                      <small>
                        {advice.model} · Prompt {advice.promptVersion}
                      </small>
                      <p>{advice.recommendation}</p>
                      <p>Risk · {advice.risk}</p>
                      <Citation project={project} source={advice.evidence} label="Review source" />
                    </article>
                  )}
                  {reviewing && (
                    <button
                      className="btn"
                      onClick={async () => {
                        try {
                          await api(path + '/' + id, 'DELETE')
                          await job.refetch()
                        } catch (e) {
                          fail(e)
                        }
                      }}
                    >
                      Cancel AI review
                    </button>
                  )}
                </>
              )}
              {result.decisionConflicts?.map((id) => (
                <p key={id} role="alert">
                  Changing delivery attempts could conflict with {g.decisions.find((d) => d.id === id)?.title}
                  . Review the retry assumptions in{' '}
                  <a className="text-link" href={'#/decisions/' + project + '/' + model.id}>
                    Decision records
                  </a>{' '}
                  or use{' '}
                  <a className="text-link" href={'#/modify/' + project + '/' + model.id}>
                    Modify with AI
                  </a>{' '}
                  to propose a replacement.
                </p>
              ))}
              <button
                className="btn primary"
                disabled={busy || reviewing || !!result.decisionConflicts?.length}
                onClick={() => apply(result)}
              >
                Approve evidence changes
              </button>
            </>
          ) : (
            <p>No unambiguous messaging change for this graph.</p>
          )}
        </>
      )}
    </section>
  )
}

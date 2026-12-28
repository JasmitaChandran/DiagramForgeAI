import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ClipboardCheck, RefreshCw } from 'lucide-react'
import { differences, type Architecture, type Graph } from './graph'
import { assess, statuses, type Finding } from './requirementChecks'
import { api, base, cache, collection, notify, resource, ApiError } from './state'
import { Citation, type Hit, type EvidenceContext } from './Evidence'
import { Busy, Failure, Modal } from './common'

const empty: Hit[] = []

export function Checks({
  project,
  graph,
  sources,
  apply,
  saved = false,
  blocked = false,
}: {
  project: string
  graph: Graph
  sources: Hit[]
  apply: (next: Graph, finding: Finding) => Promise<void>
  saved?: boolean
  blocked?: boolean
}) {
  const rows = useMemo(() => assess(graph, sources), [graph, sources])
  const [filter, setFilter] = useState('All')
  const [review, setReview] = useState<{ row: Finding; next: Graph; description: string }>()
  const [error, fail] = useState<unknown>()
  const [busy, pending] = useState(false)
  const close = () => {
    if (busy) return
    setReview(undefined)
    fail(null)
  }
  async function approve() {
    if (!review || busy || blocked) return
    pending(true)
    try {
      await apply(review.next, review.row)
      setReview(undefined)
      setFilter('All')
    } catch (e) {
      fail(e)
    } finally {
      pending(false)
    }
  }
  const visible = rows.filter((r) => filter === 'All' || filter === r.status)
  return (
    <section id="requirements-checks" className="card column checks" aria-label="Requirements compliance">
      <div className="row spread">
        <h2 className="row">
          <ClipboardCheck />
          {saved ? 'Graph checks' : 'Requirements compliance'}
        </h2>
        <small>
          {sources.length} source {sources.length === 1 ? 'excerpt' : 'excerpts'} · {rows.length}{' '}
          {rows.length === 1 ? 'check' : 'checks'}
        </small>
      </div>
      <p>
        Checks compare declarations in this graph with retrieved excerpts, extracted requirements and accepted
        decisions. Satisfied applies only to the named check. Review scope, runtime behavior and unsupported
        wording manually.
      </p>
      <details>
        <summary>How checks work</summary>
        <p>
          Technology checks look for a matching database, cache or broker. A different known technology in
          that role flags a potential conflict. WebSocket and asynchronous checks look for a declaration
          anywhere. Retry and dead-letter checks inspect each asynchronous link. One initial attempt plus
          three retries means four total attempts.
        </p>
        <p>
          Search can miss requirements or return partial sentences. Review the source before applying changes.
          Changes affect the diagram only. Check dependent services and accepted decisions before migrating
          technologies.
        </p>
      </details>
      {!rows.length ? (
        <p>
          No requirements to assess.{' '}
          <a className="text-link" href={'#/knowledge/' + project}>
            Upload or index a requirements document
          </a>
          .
        </p>
      ) : (
        <>
          <div className="row" role="group" aria-label="Filter findings">
            {['All', ...statuses].map((status) => (
              <button
                key={status}
                className="btn small"
                aria-pressed={filter === status}
                onClick={() => setFilter(status)}
              >
                {status} {status === 'All' ? rows.length : rows.filter((r) => r.status === status).length}
              </button>
            ))}
          </div>
          {!visible.length && <small>No findings in this category.</small>}
          {visible.map((row, i) => (
            <article className="check-item" key={i} data-status={row.status}>
              <div className="row">
                <span className="tag">{row.status}</span>
                <strong>{row.check}</strong>
                {row.source ? (
                  <Citation
                    project={project}
                    source={row.source}
                    label={row.origin + ' · v' + row.source.documentRevision}
                  />
                ) : (
                  <small>{row.origin}</small>
                )}
              </div>
              <p>{row.text}</p>
              <small>{row.detail}</small>
              {row.status !== 'Satisfied' && !row.fixes.length && (
                <small>
                  {saved
                    ? 'Review manually in the editor or correct the source requirement.'
                    : 'Review the source or edit manually in the workspace after approval.'}
                </small>
              )}
              {!!row.fixes.length && (
                <div className="row">
                  <button
                    className="btn small"
                    disabled={blocked}
                    onClick={() => {
                      const fix = row.fixes[0]
                      setReview({ row, description: fix.description, next: fix.apply() })
                    }}
                  >
                    Review fix
                  </button>
                </div>
              )}
            </article>
          ))}
        </>
      )}
      {review && (
        <Modal heading="Review requirement fix" close={close}>
          <p>{review.row.text}</p>
          {review.row.fixes.length > 1 && (
            <label>
              Change target
              <select
                disabled={busy}
                onChange={(e) => {
                  const fix = review.row.fixes[Number(e.target.value)]
                  setReview({ row: review.row, description: fix.description, next: fix.apply() })
                }}
              >
                {review.row.fixes.map((fix, i) => (
                  <option key={i} value={i}>
                    {fix.description}
                  </option>
                ))}
              </select>
            </label>
          )}
          <strong>{review.description}</strong>
          {differences(graph, review.next).map((d, i) => (
            <small key={i}>
              {d.type} · {d.name} {d.fields.join(', ')}
            </small>
          ))}
          {graph.decisions
            .filter((d) => d.status === 'ACCEPTED')
            .map((d) => (
              <p key={d.id}>
                Check accepted decision · {d.title} — {d.decision || d.rationale}
              </p>
            ))}
          <p>
            {saved
              ? 'Approval creates a new version. The previous snapshot remains available.'
              : 'This edits only the draft. Review the diagram before saving.'}
          </p>
          {!!error && <Failure error={error} />}
          {error instanceof ApiError && error.status === 409 && (
            <button className="btn" onClick={() => location.reload()}>
              Reload latest version
            </button>
          )}
          <div className="row end">
            <button className="btn" disabled={busy} onClick={close}>
              Cancel
            </button>
            <button
              className="btn primary"
              disabled={busy || blocked || (error instanceof ApiError && error.status === 409)}
              onClick={approve}
            >
              {busy ? 'Applying…' : saved ? 'Approve and save version' : 'Apply to draft'}
            </button>
          </div>
        </Modal>
      )}
    </section>
  )
}

export function RetrievalNote({ context }: { context: EvidenceContext }) {
  if (context.sources.length)
    return (
      <small>
        Generated with {context.sources.length} project{' '}
        {context.sources.length === 1 ? 'excerpt' : 'excerpts'} · {context.mode} · Retrieval{' '}
        {context.latencyMs} ms
      </small>
    )
  return (
    <p role="status">
      {context.status === 'UNAVAILABLE'
        ? 'Knowledge search was unavailable.'
        : context.status === 'DISABLED'
          ? 'Retrieval was disabled for this saved job.'
          : 'No matching indexed evidence.'}{' '}
      Generated from your prompt only. Verify recommendations before saving.
    </p>
  )
}

export default function Compliance({ model }: { model: Architecture }) {
  const { projectId, id, version, branch } = model
  const root = resource(projectId, id)
  const path = root + (branch.name === 'main' ? '' : '/branches/' + branch.name)
  const [query, setQuery] = useState('')
  const lookup = () =>
    api<{ hits: Hit[]; mode: string; latencyMs: number }>(base(projectId) + '/documents/search', 'POST', {
      query:
        query ||
        'shall required requires mandatory use prohibited forbidden never retries retry dead letter queue asynchronous database cache messaging tracking kafka redis postgres https websocket oauth',
      mode: 'LEXICAL',
      topK: 20,
      budget: 6000,
      rerank: true,
    })
  const search = useQuery({
    queryKey: [base(projectId) + '/documents/search', 'compliance', query],
    staleTime: 0,
    gcTime: 0,
    queryFn: lookup,
  })
  async function save(graph: Graph, row: Finding) {
    const fresh = await lookup()
    const identity = (hits: Hit[]) =>
      hits.map((h) => [h.documentId, h.documentRevision, h.chunkId, h.excerpt])
    if (JSON.stringify(identity(fresh.hits)) !== JSON.stringify(identity(search.data?.hits || [])))
      throw Error('The evidence changed. Close this review and check requirements again.')
    const updated = await api<Architecture>(root + '/commits', 'POST', {
      commit: {
        branch: branch.name,
        revision: branch.revision,
        message: ('Requirements compliance · ' + row.check).slice(0, 500),
      },
      graph,
    })
    cache.setQueryData([path], updated)
    for (const key of [collection(projectId), root + '/timeline', root + '/branches'])
      void cache.invalidateQueries({ queryKey: [key] })
    notify('Fix saved as version ' + (updated.branch.revision + 1))
  }
  return (
    <div className="generation column">
      <section className="card column">
        <div className="row spread">
          <h2>{version.name}</h2>
          <span className="tag">
            {branch.name} · v{branch.revision + 1} · {version.id.slice(0, 8)}
          </span>
        </div>
        <p>
          Search current indexed project documents for requirements. Up to 20 matching excerpts are checked
          locally without generating another architecture.
        </p>
        <form
          className="row"
          onSubmit={(e) => {
            e.preventDefault()
            const next = String(new FormData(e.currentTarget).get('query')).trim()
            if (next === query) void search.refetch()
            else setQuery(next)
          }}
        >
          <input
            style={{ flex: '1 1 230px' }}
            name="query"
            aria-label="Requirement keywords"
            maxLength={500}
            placeholder="Default requirement terms or enter keywords, e.g. Kafka"
          />
          <button className="btn" disabled={search.isFetching}>
            <RefreshCw />
            Check requirements
          </button>
        </form>
        <div className="row spread">
          <a className="text-link" href={'#/knowledge/' + projectId}>
            Knowledge base
          </a>
          <a className="text-link" href={'#/editor/' + projectId + '/' + id + '/' + branch.name}>
            Edit graph manually
          </a>
        </div>
        {search.isError ? (
          <Failure error={search.error} retry={search.refetch} />
        ) : search.isFetching ? (
          <Busy />
        ) : (
          <small>
            {search.data?.mode} · {search.data?.latencyMs} ms ·{' '}
            {search.data?.hits.length
              ? 'Latest document revisions'
              : 'No matching evidence. Try different keywords or check indexing.'}
          </small>
        )}
      </section>
      {!search.isFetching && (
        <Checks
          blocked={search.isError}
          key={version.id + query}
          project={projectId}
          graph={version.graph}
          sources={search.isError ? empty : search.data?.hits || empty}
          saved
          apply={save}
        />
      )}
    </div>
  )
}

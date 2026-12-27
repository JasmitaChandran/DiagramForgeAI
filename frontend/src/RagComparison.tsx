import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { GitCompare } from 'lucide-react'
import { type Project, title } from './graph'
import { base, api } from './state'
import { Busy, Failure } from './common'
import { Activity } from './Activity'
import { Sources } from './Evidence'
import type { Job, Proposal } from './Generate'
import { DraftFailure } from './DraftFailure'

function useJob(path: string, id?: string) {
  return useQuery({
    queryKey: [path, id],
    queryFn: () => api<Job>(path + '/' + id),
    enabled: !!id,
    refetchInterval: (q) => (['QUEUED', 'RUNNING'].includes(q.state.data?.state || '') ? 6000 : false),
  })
}

function rows(p: Proposal) {
  const names = new Map(p.graph.nodes.map((n) => [n.id, n.displayName]))
  return [
    ...p.graph.nodes.map((n) => n.displayName + ' · ' + n.technology),
    ...p.graph.edges.map(
      (e) =>
        names.get(e.sourceNodeId) +
        ' → ' +
        names.get(e.targetNodeId) +
        ' · ' +
        e.protocol +
        ' · ' +
        title(e.communicationType) +
        (e.retryPolicy ? ' · ' + e.retryPolicy.maxAttempts + ' attempts' : ''),
    ),
    ...p.graph.decisions.map((d) => d.title + ' — ' + d.rationale),
  ]
}
type Pair = { prompt: string; ids: string[] }
export default function RagComparison({ project }: { project: Project }) {
  const key = 'df-job-comparison-' + project.id
  const [pair, track] = useState<Pair | undefined>(() => JSON.parse(sessionStorage.getItem(key) || 'null'))
  const [busy, setBusy] = useState(false)
  const [error, fail] = useState<unknown>()
  const path = base(project.id) + '/jobs'
  const jobs = [useJob(path, pair?.ids[0]), useJob(path, pair?.ids[1])]
  const done = jobs.every((j) => j.data?.result)
  return (
    <div className="generation column">
      <h1>RAG comparison</h1>
      <p>
        Generate twice with the same request and model settings. Compare suggested designs with and without
        retrieved evidence. Neither run creates an architecture.
      </p>
      {!pair ? (
        <form
          className="card column"
          onSubmit={async (e) => {
            e.preventDefault()
            const prompt = String(new FormData(e.currentTarget).get('prompt'))
            setBusy(true)
            fail(null)
            const ids: string[] = []
            try {
              for (const rag of [true, false]) {
                const job = await api<Job>(path, 'POST', { prompt, kind: 'GENERATION', rag })
                ids.push(job.id)
              }
              const next = { ids, prompt }
              sessionStorage.setItem(key, JSON.stringify({ ids, prompt: '' }))
              track(next)
            } catch (e) {
              if (ids[0]) await api(path + '/' + ids[0], 'DELETE').catch(() => {})
              fail(e)
            } finally {
              setBusy(false)
            }
          }}
        >
          <label>
            Comparison requirements
            <textarea required name="prompt" rows={4} maxLength={4000} />
          </label>
          <button className="btn primary" disabled={busy}>
            <GitCompare />
            Run comparison
          </button>
        </form>
      ) : (
        <>
          <div className="row spread">
            <strong>{pair.prompt || 'Previous comparison'}</strong>
            <button
              className="btn"
              disabled={busy}
              onClick={async () => {
                setBusy(true)
                for (const [i, id] of pair.ids.entries())
                  if (!jobs[i].data || ['QUEUED', 'RUNNING'].includes(jobs[i].data!.state))
                    await api(path + '/' + id, 'DELETE').catch(() => {})
                sessionStorage.removeItem(key)
                track(undefined)
                setBusy(false)
              }}
            >
              {done ? 'New comparison' : 'Stop comparison'}
            </button>
          </div>
          <div className="proposal-details">
            {jobs.map((j, i) => {
              const p = j.data?.result,
                other = jobs[1 - i].data?.result
              return (
                <section className="card column" key={pair.ids[i]}>
                  <h2>{i ? 'Without RAG' : 'With RAG'}</h2>
                  {j.error ? (
                    <Failure error={j.error} retry={j.refetch} />
                  ) : j.isPending ? (
                    <Busy />
                  ) : p ? (
                    <>
                      <small>
                        {p.model} · Prompt {p.promptVersion} · {title(p.style)}
                      </small>
                      <strong>Model latency · {p.calls.reduce((sum, c) => sum + c.latencyMs, 0)} ms</strong>
                      {i ? <p>Retrieval disabled</p> : <Sources context={p.context} project={project.id} />}
                      <p>{p.summary}</p>
                      <h3>Technology choices</h3>
                      {Array.from(
                        new Set(
                          p.graph.nodes.map(
                            (n) =>
                              n.technology +
                              ' · ' +
                              (n.configuration?.technologyBasis === 'DOCUMENT_REQUIREMENT'
                                ? 'Document requirement'
                                : 'AI recommendation'),
                          ),
                        ),
                      ).map((line) => (
                        <small key={line}>{line}</small>
                      ))}
                      {p.warnings?.map((w) => (
                        <strong key={w}>{title(w)}</strong>
                      ))}
                      {other && (
                        <>
                          <h3>Unique to this result</h3>
                          {rows(p).filter((x) => !rows(other).includes(x)).length === 0 && (
                            <p>Identical components, links and decisions.</p>
                          )}
                          {rows(p)
                            .filter((x) => !rows(other).includes(x))
                            .map((x, i) => (
                              <p key={i}>{x}</p>
                            ))}
                        </>
                      )}
                      <h3>Risks</h3>
                      {p.risks.map((x, i) => (
                        <p key={i}>{x}</p>
                      ))}
                    </>
                  ) : j.data?.failure === 'INVALID_DRAFT' ? (
                    <DraftFailure issues={j.data.diagnostics} />
                  ) : (
                    <strong role={j.data?.failure ? 'alert' : undefined}>
                      {title(j.data?.failure || j.data?.state || 'QUEUED')}
                    </strong>
                  )}
                  <Activity path={path} id={pair.ids[i]} kind="Generation" />
                </section>
              )
            })}
          </div>
        </>
      )}
      {!!error && <Failure error={error} />}
    </div>
  )
}

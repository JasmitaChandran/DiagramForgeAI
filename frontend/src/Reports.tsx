import { useInfiniteQuery } from '@tanstack/react-query'
import { ArrowRight, TriangleAlert, CheckCircle2, GitCommitHorizontal } from 'lucide-react'
import { title, type Architecture, type Version, type Issue, type Graph } from './graph'
import { api, download, resource } from './state'
import { Busy, Failure } from './common'
import { lazy, Suspense } from 'react'
import { Guide } from './Journey'
import { Audit } from './Audit'
import { Simulation } from './Simulation'

const Documentation = lazy(() => import('./Documentation'))

function useHistory(model: Architecture) {
  const path = resource(model.projectId, model.id) + '/versions/'
  const history = useInfiniteQuery({
    queryKey: [path, model.version.id],
    initialPageParam: model.version.parentId,
    enabled: !!model.version.parentId,
    queryFn: ({ pageParam }) => api<Version>(path + pageParam),
    getNextPageParam: (last) => last.parentId,
    staleTime: Infinity,
  })
  return { history, all: [model.version, ...(history.data?.pages || [])] }
}
function Older({ query }: { query: ReturnType<typeof useHistory>['history'] }) {
  if (query.isError) return <Failure error={query.error} retry={() => query.fetchNextPage()} />
  return query.isFetching ? (
    <Busy />
  ) : query.hasNextPage ? (
    <button className="btn small" onClick={() => query.fetchNextPage()}>
      Load older version
    </button>
  ) : null
}
export function Versions({ model }: { model: Architecture }) {
  const { all, history } = useHistory(model)
  return (
    <div className="history">
      {all.map((v, i) => (
        <div key={v.id} className="row">
          <GitCommitHorizontal />
          <strong>{i <= model.branch.revision ? 'v' + (model.branch.revision + 1 - i) : 'Ancestor'}</strong>
          <span>{v.name}</span>
          <small>{new Date(v.createdAt).toLocaleString()}</small>
          <code>{v.id.slice(0, 8)}</code>
          <button
            className="text-link"
            onClick={() =>
              download(
                v.name + '.json',
                JSON.stringify({
                  schemaVersion: 1,
                  name: v.name,
                  description: v.description,
                  graph: v.graph,
                }),
              )
            }
          >
            Export
          </button>
        </div>
      ))}
      <Older query={history} />
    </div>
  )
}
export function DecisionHistory({ model }: { model: Architecture }) {
  const { history, all } = useHistory(model)
  return (
    <div className="column">
      {all.map((version, index) => (
        <section key={version.id}>
          <small>
            {index <= model.branch.revision ? 'v' + (model.branch.revision + 1 - index) : 'Ancestor'} ·{' '}
            {new Date(version.createdAt).toLocaleDateString()}
          </small>
          {!version.graph.decisions.length && <p>No decisions recorded.</p>}
          {version.graph.decisions.map((d) => (
            <article key={d.id}>
              <span className="tag">{title(d.status)}</span>
              <h3>{d.title}</h3>
              <p>{d.rationale}</p>
            </article>
          ))}
        </section>
      ))}
      <Older query={history} />
    </div>
  )
}
export function Issues({ issues, g }: { issues: Issue[]; g: Graph }) {
  if (!issues.length)
    return (
      <p className="row">
        <CheckCircle2 className="ok" />
        No graph validation issues.
      </p>
    )
  return (
    <>
      {issues.map((issue, i) => (
        <div key={i} className="issue row">
          <TriangleAlert />
          <div>
            <strong>{title(issue.code)}</strong>
            <p>
              {issue.code === 'DISCONNECTED_COMPONENTS' ? 'Separate clusters represented by ' : ''}
              {issue.elementIds
                .map((id) => g.nodes.find((n) => n.id === id)?.displayName || id.slice(0, 8))
                .join(', ')}
            </p>
          </div>
        </div>
      ))}
    </>
  )
}
function SimulationPage({ model }: { model: Architecture }) {
  const { all, history } = useHistory(model)
  return <Simulation model={model} versions={all} older={<Older query={history} />} />
}

export function Reports({ model, page }: { model: Architecture; page: string }) {
  const g = model.version.graph
  return (
    <div className="column">
      <div className="row spread flex-wrap">
        <small>
          {model.branch.name} · v{model.branch.revision + 1} · Saved{' '}
          {new Date(model.version.createdAt).toLocaleString()}
        </small>
        <a className="btn" href={'#/editor/' + model.projectId + '/' + model.id + '/' + model.branch.name}>
          Open workspace <ArrowRight />
        </a>
      </div>
      {page === 'documentation' ? (
        <Guide step={6} action="Back to dashboard" href={'dashboard/' + model.projectId}>
          Choose a saved version and an export format. Select PNG for a diagram or Markdown for a written
          guide, then click Download.
        </Guide>
      ) : (
        <Guide
          step={5}
          action="Next · Export"
          href={'documentation/' + model.projectId + '/' + model.id + '/' + model.branch.name}
        >
          {page === 'simulation' ? (
            'Choose a failure scenario and a target, then click Run simulation to see the affected components.'
          ) : (
            <>
              Read the rule checks below. To try an outage, open{' '}
              <a className="text-link" href={'#/simulation/' + model.projectId + '/' + model.id}>
                Failure simulation
              </a>
              .
            </>
          )}
        </Guide>
      )}
      {page === 'simulation' ? (
        <SimulationPage key={model.version.id} model={model} />
      ) : page === 'documentation' ? (
        <Suspense fallback={<Busy />}>
          <Documentation key={model.id} model={model} />
        </Suspense>
      ) : (
        <>
          <Audit model={model} key={model.version.id} />
          <div className="card report column">
            <h2>Graph validation</h2>
            <p>
              {g.nodes.length} components · {g.edges.length} connections · {model.issues.length} issues
            </p>
            <Issues issues={model.issues} g={g} />
          </div>
        </>
      )}
    </div>
  )
}

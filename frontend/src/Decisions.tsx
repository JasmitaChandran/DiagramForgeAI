import { useState } from 'react'
import { useQuery, useMutation } from '@tanstack/react-query'
import { GitBranch, Plus, Sparkles } from 'lucide-react'
import { type Architecture, type Graph, title, uuid } from './graph'
import { api, base, resource, ask, notify } from './state'
import { Busy, Failure } from './common'
import { Citation, type Hit } from './Evidence'
import { saved } from './History'
import './history.css'

type ADR = Graph['decisions'][number]
type Revision = {
  versionId: string
  branchName: string
  createdAt: string
  decision: ADR | null
  message: string
}
type Job = {
  id: string
  state: string
  failure?: string
  result?: { suggestion: Partial<ADR>; model: string; target: { nodeId: string; versionId: string } }
}
const fields = {
  context: 'Context',
  decision: 'Decision',
  rationale: 'Rationale',
  alternatives: 'Alternatives considered',
  benefits: 'Benefits',
  tradeOffs: 'Trade-offs',
  constraints: 'Constraints',
}
const keys = Object.keys(fields) as (keyof typeof fields)[]
function Body({ d, model }: { d: ADR; model: Architecture }) {
  return (
    <>
      <dl className="decision-fields">
        {keys.map(
          (k) =>
            d[k] && (
              <div key={k}>
                <dt>{fields[k]}</dt>
                <dd>{d[k]}</dd>
              </div>
            ),
        )}
      </dl>
      <div className="row flex-wrap">
        {d.nodeIds.map((id) => (
          <span key={id} title={id} className="tag">
            {model.version.graph.nodes.find((n) => n.id === id)?.displayName || id.slice(0, 8)}
          </span>
        ))}
        {d.supersedes?.map((id) => (
          <small key={id}>
            Supersedes {model.version.graph.decisions.find((x) => x.id === id)?.title || id.slice(0, 8)}
          </small>
        ))}
        {d.evidenceReferences?.map((r) => (
          <Citation
            key={r.id}
            project={model.projectId}
            source={r}
            label={'View evidence · v' + r.documentRevision}
          />
        ))}
      </div>
    </>
  )
}

function History({ model, id }: { model: Architecture; id: string }) {
  const key = resource(model.projectId, model.id) + '/decisions'
  const history = useQuery({
    queryKey: [key, id, model.version.id],
    queryFn: () => api<Revision[]>(key + '/' + id + '/history'),
    staleTime: 0,
  })
  if (history.error) return <Failure error={history.error} />
  return (
    <section className="column">
      {!history.data ? (
        <Busy />
      ) : (
        history.data.map((r) => (
          <details key={r.versionId} className="diff-row">
            <summary>
              {r.branchName} · {r.versionId.slice(0, 8)} · {r.decision ? title(r.decision.status) : 'Removed'}{' '}
              · {new Date(r.createdAt).toLocaleString()}
            </summary>
            <p>{r.message}</p>
            {r.decision && (
              <>
                <h3>{r.decision.title}</h3>
                <Body model={model} d={r.decision} />
              </>
            )}
          </details>
        ))
      )}
    </section>
  )
}

function Suggest({ model, apply }: { model: Architecture; apply: (d: ADR) => void }) {
  const path = base(model.projectId) + '/jobs'
  const [nodeId, pick] = useState(model.version.graph.nodes[0]?.id || '')
  const [question, setQuestion] = useState('')
  const submit = useMutation({
    mutationFn: () =>
      api<Job>(path + '/decision', 'POST', {
        question,
        nodeId,
        architectureId: model.id,
        baseVersionId: model.version.id,
        revision: model.branch.revision,
      }),
  })
  const id = submit.data?.id
  const result = useQuery({
    queryKey: [path, id],
    queryFn: () => api<Job>(path + '/' + id),
    enabled: !!id,
    refetchInterval: (q) => (['QUEUED', 'RUNNING'].includes(q.state.data?.state || '') ? 3000 : false),
  })
  const data = result.data?.result
  const busy =
    submit.isPending ||
    (!!id && !result.error && (!result.data || ['QUEUED', 'RUNNING'].includes(result.data.state)))
  return (
    <section className="column card">
      <h2>Propose a decision with local AI</h2>
      <label>
        Component
        <select value={nodeId} disabled={busy} onChange={(e) => pick(e.target.value)}>
          {model.version.graph.nodes.map((n) => (
            <option key={n.id} value={n.id}>
              {n.displayName}
            </option>
          ))}
        </select>
      </label>
      <label>
        Decision to consider
        <textarea
          maxLength={1000}
          value={question}
          disabled={busy}
          onChange={(e) => setQuestion(e.target.value)}
        />
      </label>
      <button
        disabled={!nodeId || !question.trim() || busy}
        className="btn self-start"
        onClick={() => submit.mutate()}
      >
        Generate ADR draft
      </button>
      {busy && <Busy text="Preparing a proposal…" />}
      {(result.error || submit.error) && <Failure error={result.error || submit.error} />}
      {result.data?.failure && <p role="alert">{title(result.data.failure)}</p>}
      {data && (
        <>
          <h3>{data.suggestion.title}</h3>
          <p>{data.suggestion.decision}</p>
          <small>AI suggestion · {data.model} · No decision has been saved.</small>
          <button
            className="btn primary self-start"
            disabled={model.version.id !== data.target.versionId}
            onClick={() =>
              apply({
                title: '',
                rationale: '',
                ...data.suggestion,
                id: uuid(),
                nodeIds: [data.target.nodeId],
                status: 'PROPOSED',
              })
            }
          >
            Review draft
          </button>
        </>
      )}
    </section>
  )
}

function Sources({ model, d, edit }: { model: Architecture; d: ADR; edit: (d: ADR) => void }) {
  const [query, write] = useState('')
  const search = useMutation({
    mutationFn: () =>
      api<{ hits: Hit[] }>(base(model.projectId) + '/documents/search', 'POST', {
        query,
        mode: 'HYBRID',
        topK: 5,
        budget: 1100,
      }),
  })
  const refs = d.evidenceReferences || []
  return (
    <details>
      <summary>Source evidence · {refs.length}</summary>
      <div className="column">
        {refs.map((r) => (
          <div key={r.id} className="row spread">
            <Citation
              project={model.projectId}
              label={'View excerpt · ' + r.chunkId.slice(0, 8)}
              source={r}
            />
            <button
              type="button"
              className="text-link"
              onClick={() => edit({ ...d, evidenceReferences: refs.filter((x) => x.id !== r.id) })}
            >
              Detach
            </button>
          </div>
        ))}
        <label>
          Find evidence
          <input value={query} maxLength={1000} onChange={(e) => write(e.target.value)} />
        </label>
        <button
          className="btn"
          type="button"
          disabled={!query.trim() || search.isPending}
          onClick={() => search.mutate()}
        >
          Search sources
        </button>
        {search.error && <Failure error={search.error} />}
        {search.data?.hits.length === 0 && <small>No matching passages</small>}
        {search.data?.hits.map((h) => (
          <div key={h.chunkId}>
            <b>{h.title}</b>
            <p>{h.excerpt}</p>
            <button
              className="btn small"
              type="button"
              disabled={refs.length === 16 || refs.some((r) => r.chunkId === h.chunkId)}
              onClick={() =>
                edit({
                  ...d,
                  evidenceReferences: [
                    ...refs,
                    {
                      id: uuid(),
                      documentId: h.documentId,
                      documentRevision: h.documentRevision,
                      chunkId: h.chunkId,
                    },
                  ],
                })
              }
            >
              Attach evidence
            </button>
          </div>
        ))}
      </div>
    </details>
  )
}

export default function Decisions({ model }: { model: Architecture }) {
  const graph = model.version.graph
  const path = resource(model.projectId, model.id)
  const [query, search] = useState('')
  const [status, filter] = useState('')
  const [draft, edit] = useState<ADR>()
  const [suggest, ai] = useState(false)
  const [history, view] = useState('')
  const [revision, start] = useState(model.branch.revision)
  const prior = graph.decisions.find((d) => d.id === draft?.id)
  const submit = useMutation({
    mutationFn: (d: ADR) =>
      api<Architecture>(path + '/decisions', 'POST', {
        commit: {
          branch: model.branch.name,
          revision,
          message:
            (d.supersedes?.length && !prior ? 'Supersede' : prior ? 'Revise' : 'Record') +
            ' ADR · ' +
            d.title,
        },
        decision: d,
        create: !prior,
      }),
    onSuccess: (next) => {
      saved(next)
      edit(undefined)
      search('')
      filter('')
      notify('Decision revision saved')
    },
  })
  function open(d: ADR) {
    start(model.branch.revision)
    submit.reset()
    edit(d)
    ai(false)
  }
  const list = graph.decisions.filter(
    (d) =>
      (!status || d.status === status) &&
      [d.title, ...keys.map((k) => d[k])].join(' ').toLowerCase().includes(query.toLowerCase().trim()),
  )
  return (
    <div className="lineage column">
      <div className="row spread flex-wrap">
        <a className="btn" href={'#/history/' + model.projectId + '/' + model.id + '/' + model.branch.name}>
          <GitBranch />
          {model.branch.name} · {model.version.id.slice(0, 8)}
        </a>
        {!draft && (
          <div className="row flex-wrap">
            {model.branch.name === 'main' && (
              <button className="btn" disabled={!graph.nodes.length} onClick={() => ai(!suggest)}>
                <Sparkles />
                Propose with AI
              </button>
            )}
            <button
              className="btn primary"
              onClick={() => open({ id: uuid(), title: '', rationale: '', status: 'PROPOSED', nodeIds: [] })}
            >
              <Plus />
              New decision
            </button>
          </div>
        )}
      </div>
      {suggest && <Suggest model={model} apply={open} />}
      {draft ? (
        <form
          className="column card"
          onSubmit={async (e) => {
            e.preventDefault()
            if (
              draft.status === 'ACCEPTED' &&
              !(await ask(
                draft.supersedes?.length && !prior
                  ? 'Accept the new decision and supersede its predecessor?'
                  : 'Save this as an accepted architecture decision?',
                'Confirm acceptance',
              ))
            )
              return
            submit.mutate(draft)
          }}
        >
          <h2>{prior ? 'Edit decision' : draft.supersedes ? 'Supersede decision' : 'Record a decision'}</h2>
          <label>
            Title
            <input
              maxLength={120}
              required
              value={draft.title}
              onChange={(e) => edit({ ...draft, title: e.target.value })}
            />
          </label>
          <label>
            Status
            <select
              disabled={prior?.status === 'ACCEPTED' || !!draft.supersedes?.length}
              value={draft.status}
              onChange={(e) => edit({ ...draft, status: e.target.value })}
            >
              {['PROPOSED', 'ACCEPTED', 'REJECTED'].map((s) => (
                <option key={s} value={s}>
                  {title(s)}
                </option>
              ))}
            </select>
          </label>
          <div className="decision-fields">
            {keys.map((k) => (
              <label key={k}>
                {fields[k]}
                <textarea
                  required={k === 'rationale' || k === 'decision'}
                  maxLength={2000}
                  value={draft[k] || ''}
                  onChange={(e) => edit({ ...draft, [k]: e.target.value })}
                />
              </label>
            ))}
          </div>
          <fieldset>
            <legend>Related components</legend>
            <div className="row flex-wrap">
              {graph.nodes.map((n) => (
                <label className="row" key={n.id}>
                  <input
                    type="checkbox"
                    checked={draft.nodeIds.includes(n.id)}
                    onChange={(e) =>
                      edit({
                        ...draft,
                        nodeIds: e.target.checked
                          ? [...draft.nodeIds, n.id]
                          : draft.nodeIds.filter((i) => i !== n.id),
                      })
                    }
                  />
                  {n.displayName}
                </label>
              ))}
            </div>
          </fieldset>
          <Sources model={model} d={draft} edit={edit} />
          {submit.error && <Failure error={submit.error} />}
          <div className="row end">
            <button className="btn" type="button" onClick={() => edit(undefined)}>
              Cancel
            </button>
            <button className="btn primary" disabled={submit.isPending}>
              Save decision
            </button>
          </div>
        </form>
      ) : (
        <>
          <div className="row">
            <input
              type="search"
              aria-label="Search decisions"
              placeholder="Search decisions, alternatives and constraints"
              value={query}
              onChange={(e) => search(e.target.value)}
            />
            <select aria-label="Filter decisions" value={status} onChange={(e) => filter(e.target.value)}>
              <option value="">All statuses</option>
              {['PROPOSED', 'ACCEPTED', 'REJECTED', 'SUPERSEDED'].map((s) => (
                <option key={s} value={s}>
                  {title(s)}
                </option>
              ))}
            </select>
          </div>
          {!list.length && (
            <div className="card empty">
              {graph.decisions.length ? 'No matching decisions.' : 'No decisions recorded for this version.'}
            </div>
          )}
          {list.map((d) => (
            <section className="card column" key={d.id}>
              <div className="row spread flex-wrap">
                <h2>{d.title}</h2>
                <span className={'tag ' + (d.status === 'ACCEPTED' ? 'ok' : '')}>{title(d.status)}</span>
              </div>
              <small>
                ADR · {d.id.slice(0, 8)} · Version {model.version.id.slice(0, 8)}
              </small>
              <Body model={model} d={d} />
              <div className="row flex-wrap">
                <button className="btn small" onClick={() => view(history === d.id ? '' : d.id)}>
                  Revision history
                </button>
                {['PROPOSED', 'ACCEPTED'].includes(d.status) && (
                  <button
                    className="btn small"
                    onClick={() => open({ ...d, decision: d.decision || d.title })}
                  >
                    Edit decision
                  </button>
                )}
                {d.status === 'ACCEPTED' && (
                  <button
                    className="btn small"
                    onClick={() =>
                      open({
                        id: uuid(),
                        title: '',
                        status: 'ACCEPTED',
                        rationale: '',
                        context: 'Revisit ' + d.title,
                        nodeIds: d.nodeIds,
                        supersedes: [d.id],
                      })
                    }
                  >
                    Supersede
                  </button>
                )}
              </div>
              {history === d.id && <History model={model} id={d.id} />}
            </section>
          ))}
        </>
      )}
    </div>
  )
}

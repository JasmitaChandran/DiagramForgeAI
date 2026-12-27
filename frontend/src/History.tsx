import { useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { GitBranch, GitMerge, GitCommitHorizontal, ArrowRight, RotateCcw, GitCompare } from 'lucide-react'
import { type Architecture, type Graph, type Version, title } from './graph'
import { api, ask, cache, collection, go, notify, pages, resource } from './state'
import { Busy, Failure, Modal } from './common'
import { Canvas } from './Modify'
import './history.css'

type Entry = Omit<Version, 'graph' | 'description'> & { author: string }
type Branch = Architecture['branch']
type Side = 'TARGET' | 'SOURCE'
type Conflict = { path: string; base: unknown; source: unknown; target: unknown }
type Preview = {
  baseId: string
  candidate: { graph: Graph; conflicts: Conflict[] }
  validation: { valid: boolean; issues: { code: string }[] }
}
type Diff = {
  layoutOnly: boolean
  changes: { path: string; type: string; category: string; before: unknown; after: unknown }[]
}
const short = (id: string) => id.slice(0, 8)
function conflictLabel(path: string, graph: Graph) {
  const [, kind, id, ...fields] = path.split('/')
  const node = (key: string) => graph.nodes.find((n) => n.id === key)?.displayName || short(key)
  const link = graph.edges.find((e) => e.id === id)
  const name =
    kind === 'nodes'
      ? node(id)
      : link
        ? node(link.sourceNodeId) + ' → ' + node(link.targetNodeId)
        : graph.groups.find((g) => g.id === id)?.name ||
          graph.decisions.find((d) => d.id === id)?.title ||
          (id ? short(id) : 'Architecture')
  const property = (fields.join(' / ') || (id ? kind.replace(/s$/, '') : kind))
    .replace(/([A-Z])/g, ' $1')
    .toLowerCase()
  return name + ' · ' + property
}
const display = (e: Entry) => (e.label || e.message) + ' · ' + short(e.id) + ' · ' + e.branchName
const value = (v: unknown) => (v == null ? 'Absent' : typeof v === 'string' ? v : JSON.stringify(v, null, 2))
export function saved(next: Architecture) {
  const path = resource(next.projectId, next.id)
  const branch = next.branch.name
  cache.setQueryData([path + (branch === 'main' ? '' : '/branches/' + branch)], next)
  for (const key of [
    collection(next.projectId),
    path + '/timeline',
    path + '/branches',
    path + '/decisions',
    'decision-index',
  ])
    void cache.invalidateQueries({ queryKey: [key] })
}
function Description({ entry }: { entry: Entry }) {
  return (
    <div className="commit-summary">
      <div className="row flex-wrap">
        <strong>{entry.message}</strong>
        {entry.label && <span className="tag">{entry.label}</span>}
      </div>
      {entry.notes && <p>{entry.notes}</p>}
      <small>
        {entry.author.endsWith('@example.invalid') ? 'Demo author' : entry.author} ·{' '}
        {new Date(entry.createdAt).toLocaleString()}
      </small>
      <div className="row flex-wrap">
        <code title={entry.id}>{short(entry.id)}</code>
        <small>{entry.branchName}</small>
        {entry.parentId && <small title={entry.parentId}>Parent {short(entry.parentId)}</small>}
        {entry.mergeParentId && (
          <small title={entry.mergeParentId}>Merged {short(entry.mergeParentId)}</small>
        )}
        {entry.restoredFromId && (
          <small title={entry.restoredFromId}>Restored {short(entry.restoredFromId)}</small>
        )}
      </div>
    </div>
  )
}
export default function HistoryPage({ model, compare }: { model: Architecture; compare: boolean }) {
  const path = resource(model.projectId, model.id)
  const history = useQuery({
    queryKey: [path + '/timeline', model.version.id],
    queryFn: () => pages<Entry>(path + '/timeline'),
    staleTime: 0,
  })
  const heads = useQuery({
    queryKey: [path + '/branches'],
    queryFn: () => api<Branch[]>(path + '/branches'),
    staleTime: 0,
  })
  if (history.error || heads.error)
    return (
      <Failure
        error={history.error || heads.error}
        retry={() => {
          void history.refetch()
          void heads.refetch()
        }}
      />
    )
  if (!history.data || !heads.data) return <Busy />
  return compare ? (
    <Compare path={path} entries={history.data} model={model} />
  ) : (
    <Timeline key={model.version.id} model={model} path={path} entries={history.data} branches={heads.data} />
  )
}

function Timeline({
  model,
  path,
  entries,
  branches,
}: {
  model: Architecture
  path: string
  entries: Entry[]
  branches: Branch[]
}) {
  const { name, revision } = model.branch
  const suffix = model.projectId + '/' + model.id + '/'
  const [action, show] = useState<'branch' | 'commit' | 'restore' | 'merge' | ''>('')
  const [point, select] = useState(model.version.id)
  const [source, pick] = useState(branches.find((b) => b.name !== name)?.name || '')
  const [message, describe] = useState('')
  const [choices, choose] = useState<Record<string, Side>>({})
  const commit = { branch: name, revision, message: message.trim() || 'Merge ' + source + ' into ' + name }
  const merge = {
    commit,
    source,
    sourceHead: branches.find((b) => b.name === source)?.headId,
    targetHead: model.version.id,
    resolutions: choices,
  }
  const preview = useQuery({
    queryKey: [path + '/merge/preview', source, merge.sourceHead, merge.targetHead, choices],
    enabled: action === 'merge' && !!source,
    queryFn: () => api<Preview>(path + '/merge/preview', 'POST', merge),
  })
  const submit = useMutation({
    mutationFn: (data: FormData) => {
      const metadata = { ...commit, label: data.get('label'), notes: data.get('notes') }
      if (action === 'branch')
        return api<Architecture>(path + '/branches', 'POST', { name: data.get('branch'), versionId: point })
      if (action === 'merge')
        return api<Architecture>(path + '/merge', 'POST', { ...merge, commit: metadata })
      return api<Architecture>(path + (action === 'restore' ? '/restore' : '/commits'), 'POST', {
        commit: metadata,
        ...(action === 'restore' ? { versionId: point } : {}),
      })
    },
    onSuccess: (next) => {
      saved(next)
      notify(action === 'branch' ? 'Branch created' : 'Version saved')
      show('')
      go('history/' + suffix + next.branch.name)
    },
  })
  function open(which: typeof action, version = model.version.id) {
    select(version)
    choose({})
    submit.reset()
    describe(
      which === 'restore'
        ? 'Restore ' + short(version)
        : which === 'merge'
          ? 'Merge ' + source + ' into ' + name
          : '',
    )
    show(which)
  }
  const label = {
    branch: 'Create branch',
    restore: 'Restore version',
    merge: 'Merge branches',
    commit: 'Create commit',
    '': '',
  }[action]
  const current = entries.find((v) => v.id === point)
  const ready =
    action !== 'merge' ||
    (preview.data?.validation.valid &&
      !preview.isFetching &&
      !preview.error &&
      preview.data.candidate.conflicts.every((c) => choices[c.path]))
  return (
    <div className="lineage column">
      <div className="card row spread flex-wrap">
        <div className="row flex-wrap">
          <GitBranch />
          <select
            aria-label="Current branch"
            value={name}
            onChange={(e) => go('history/' + suffix + e.target.value)}
          >
            {branches.map((b) => (
              <option key={b.name}>{b.name}</option>
            ))}
          </select>
          <a className="btn" href={'#/editor/' + suffix + name}>
            Edit branch
          </a>
          <a className="text-link" href={'#/decisions/' + suffix + name}>
            Decisions
          </a>
        </div>
        <div className="row flex-wrap">
          <button className="btn" onClick={() => open('branch')}>
            New branch
          </button>
          <button className="btn" disabled={branches.length < 2} onClick={() => open('merge')}>
            <GitMerge />
            Merge
          </button>
          <button className="btn primary" onClick={() => open('commit')}>
            <GitCommitHorizontal />
            New commit
          </button>
        </div>
      </div>
      <div className="row spread">
        <h2>Commit timeline</h2>
        <a className="btn" href={'#/compare/' + suffix}>
          <GitCompare />
          Compare versions
        </a>
      </div>
      <section className="card timeline">
        {entries.map((v) => (
          <article key={v.id}>
            <div className="commit-icon">
              {v.mergeParentId ? <GitMerge /> : v.restoredFromId ? <RotateCcw /> : <GitCommitHorizontal />}
            </div>
            <Description entry={v} />
            <div className="row flex-wrap">
              {branches
                .filter((b) => b.headId === v.id)
                .map((b) => (
                  <span key={b.name} className="tag">
                    <GitBranch />
                    {b.name}
                  </span>
                ))}
              <button className="btn small" onClick={() => open('branch', v.id)}>
                Branch here
              </button>
              <button
                className="btn small"
                disabled={v.id === model.version.id}
                onClick={() => open('restore', v.id)}
              >
                Restore
              </button>
            </div>
          </article>
        ))}
      </section>
      {action && (
        <Modal heading={label} close={() => show('')}>
          <form
            className="column lineage"
            onSubmit={async (e) => {
              e.preventDefault()
              const data = new FormData(e.currentTarget)
              if (
                action === 'restore' &&
                !(await ask(
                  'Append a copy of this snapshot to ' +
                    name +
                    '? Its graph and decisions will become current.',
                  'Confirm restore',
                ))
              )
                return
              submit.mutate(data)
            }}
          >
            {action === 'branch' || action === 'restore' ? current && <Description entry={current} /> : null}
            {action === 'branch' ? (
              <label>
                Branch name
                <input name="branch" required pattern="[A-Za-z0-9][A-Za-z0-9._\-]{0,79}" maxLength={80} />
              </label>
            ) : (
              <>
                {action === 'merge' && (
                  <>
                    <label>
                      Merge into {name} from
                      <select
                        aria-label="Source branch"
                        value={source}
                        onChange={(e) => {
                          pick(e.target.value)
                          describe('Merge ' + e.target.value + ' into ' + name)
                          choose({})
                        }}
                      >
                        {branches
                          .filter((b) => b.name !== name)
                          .map((b) => (
                            <option key={b.name}>{b.name}</option>
                          ))}
                      </select>
                    </label>
                    {preview.isPending ? (
                      <Busy />
                    ) : preview.error ? (
                      <Failure error={preview.error} />
                    ) : (
                      <>
                        <small>
                          Common ancestor {short(preview.data.baseId)} ·{' '}
                          {preview.data.candidate.conflicts.length}{' '}
                          {preview.data.candidate.conflicts.length === 1 ? 'conflict' : 'conflicts'}
                        </small>
                        {preview.data.candidate.conflicts.map((c) => (
                          <fieldset key={c.path} className="conflict-choice">
                            <legend title={c.path}>{conflictLabel(c.path, model.version.graph)}</legend>
                            <small>Ancestor · {value(c.base)}</small>
                            {(['TARGET', 'SOURCE'] as const).map((side) => (
                              <label className="row" key={side}>
                                <input
                                  type="radio"
                                  name={c.path}
                                  required
                                  checked={choices[c.path] === side}
                                  onChange={() => choose({ ...choices, [c.path]: side })}
                                />
                                <span>
                                  <b>{side === 'TARGET' ? name : source}</b> ·{' '}
                                  {value(side === 'TARGET' ? c.target : c.source)}
                                </span>
                              </label>
                            ))}
                          </fieldset>
                        ))}
                        {!preview.data.validation.valid && (
                          <p role="alert">
                            Resolve incompatible references before merging.{' '}
                            {preview.data.validation.issues.map((i) => title(i.code)).join(', ')}
                          </p>
                        )}
                      </>
                    )}
                  </>
                )}
                <label>
                  Commit message
                  <input
                    required
                    maxLength={500}
                    value={message}
                    onChange={(e) => describe(e.target.value)}
                  />
                </label>
                <label>
                  Version name
                  <input name="label" maxLength={120} />
                </label>
                <label>
                  Description
                  <textarea name="notes" maxLength={2000} />
                </label>
              </>
            )}
            {submit.error && <Failure error={submit.error} />}
            <button
              className="btn primary"
              disabled={submit.isPending || !ready || (action !== 'branch' && !message.trim())}
            >
              {label}
            </button>
          </form>
        </Modal>
      )}
    </div>
  )
}

function Compare({ entries, model, path }: { entries: Entry[]; model: Architecture; path: string }) {
  const [left, setLeft] = useState(
    model.version.parentId || entries.find((v) => v.id !== model.version.id)?.id || '',
  )
  const [right, setRight] = useState(model.version.id)
  const [category, filter] = useState('')
  const results = useQuery({
    queryKey: [path + '/compare', left, right],
    enabled: !!left,
    staleTime: Infinity,
    queryFn: () =>
      Promise.all([
        api<Version>(path + '/versions/' + left),
        api<Version>(path + '/versions/' + right),
        api<Diff>(path + '/compare?from=' + left + '&to=' + right),
      ]),
  })
  if (!left) return <div className="card empty">Save a second revision to compare changes.</div>
  const options = entries.map((v) => (
    <option value={v.id} key={v.id}>
      {display(v)}
    </option>
  ))
  const [a, b, diff] = results.data || []
  const changes = diff?.changes || []
  const shown = changes.filter((c) => !category || c.category === category)
  const ops = shown.map((c) => ({
    type: c.path.split('/').length > 3 ? 'MODIFIED' : c.type,
    targetId: c.path.split('/')[2],
  }))
  const names = new Map<string, string>()
  for (const g of [a?.graph, b?.graph])
    if (g) {
      for (const n of g.nodes) names.set(n.id, n.displayName)
      for (const e of g.edges) names.set(e.id, names.get(e.sourceNodeId) + ' → ' + names.get(e.targetNodeId))
      for (const d of g.decisions) names.set(d.id, d.title)
      for (const group of g.groups) names.set(group.id, group.name)
    }
  return (
    <div className="changes column lineage">
      <div className="row spread flex-wrap">
        <div className="row version-pickers">
          <select
            aria-label="Base version"
            value={left}
            onChange={(e) => {
              setLeft(e.target.value)
              filter('')
            }}
          >
            {options}
          </select>
          <ArrowRight />
          <select
            aria-label="Target version"
            value={right}
            onChange={(e) => {
              setRight(e.target.value)
              filter('')
            }}
          >
            {options}
          </select>
        </div>
        <a className="btn" href={'#/history/' + model.projectId + '/' + model.id}>
          <GitBranch />
          Version history
        </a>
      </div>
      {results.error ? (
        <Failure error={results.error} />
      ) : !a || !b ? (
        <Busy />
      ) : (
        <>
          <div className="change-grid">
            <Canvas key={'a' + left} graph={a.graph} name={'Base · ' + short(left)} ops={ops} />
            <Canvas key={'b' + right} graph={b.graph} name={'Target · ' + short(right)} ops={ops} />
          </div>
          <div className="row spread flex-wrap">
            <h2>
              {diff?.layoutOnly ? 'Layout only' : 'Semantic changes'} · {changes.length}
            </h2>
            <select aria-label="Change category" value={category} onChange={(e) => filter(e.target.value)}>
              <option value="">All categories</option>
              {Array.from(new Set(changes.map((c) => c.category))).map((c) => (
                <option key={c} value={c}>
                  {title(c)}
                </option>
              ))}
            </select>
          </div>
          <div className="card">
            {!changes.length && <p>No changes between these versions.</p>}
            {shown.map((c) => {
              const [, kind, id, ...fields] = c.path.split('/')
              return (
                <details key={c.path} className={'diff-row ' + c.type.toLowerCase()}>
                  <summary>
                    <b>{title(c.type)}</b> · {names.get(id) || kind}{' '}
                    {fields.length > 0 ? ' / ' + fields.join(' / ') : ''}{' '}
                    <span className="tag">{title(c.category)}</span>
                  </summary>
                  <div className="change-grid">
                    <pre>{value(c.before)}</pre>
                    <pre>{value(c.after)}</pre>
                  </div>
                </details>
              )
            })}
          </div>
        </>
      )}
    </div>
  )
}

import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  ChevronDown,
  SlidersHorizontal,
  CircleHelp,
  ShieldCheck,
  AlertTriangle,
} from 'lucide-react'
import { type Architecture, title } from './graph'
import { api, resource } from './state'
import { Busy, Failure } from './common'
import { Explain } from './Explain'

type Settings = {
  style: string
  maxFanOut: number
  chainLength: number
  fragmentCount: number
  weights: Record<string, number>
}
type Score = {
  score: number | null
  coverage: number
  applicableRules: number
  assessedChecks: number
  unknownChecks: number
}
type Result = {
  rule: {
    id: string
    name: string
    description: string
    category: string
    severity: string
    recommendation: string
    version: string
    defaultWeight: number
    styles: string[]
  }
  weight: number
  status: string
  passed: number
  reviews: number
  unknown: number
  findings: { status: string; nodes: string[]; edges: string[]; explanation: string }[]
}
export type Report = {
  results: Result[]
  overall: Score
  categories: Record<string, Score>
  settings: Settings
  formula: string
}
const styles = [
  'UNSPECIFIED',
  'MICROSERVICES',
  'MONOLITH',
  'MODULAR_MONOLITH',
  'EVENT_DRIVEN',
  'LAYERED',
  'HEXAGONAL',
  'SERVERLESS',
]
function Rubric({ report, apply }: { report: Report; apply: (s?: Settings) => void }) {
  const s = report.settings
  return (
    <details className="card audit-settings">
      <summary>
        <span className="row">
          <SlidersHorizontal />
          Scoring formula and rule settings
        </span>
        <ChevronDown />
      </summary>
      <form
        className="column"
        onSubmit={(e) => {
          e.preventDefault()
          const form = new FormData(e.currentTarget)
          apply({
            style: String(form.get('style')),
            maxFanOut: Number(form.get('maxFanOut')),
            chainLength: Number(form.get('chainLength')),
            fragmentCount: Number(form.get('fragmentCount')),
            weights: Object.fromEntries(report.results.map((r) => [r.rule.id, Number(form.get(r.rule.id))])),
          })
        }}
      >
        <p>{report.formula}</p>
        <div className="rubric-grid">
          <label>
            Architecture type
            <select name="style" defaultValue={s.style}>
              {styles.map((t) => (
                <option key={t} value={t}>
                  {title(t)}
                </option>
              ))}
            </select>
          </label>
          <label>
            Maximum fan-out
            <input type="number" name="maxFanOut" required min={1} max={99} defaultValue={s.maxFanOut} />
          </label>
          <label>
            Critical chain length
            <input type="number" name="chainLength" required min={2} max={99} defaultValue={s.chainLength} />
          </label>
          <label>
            Minimum leaf services
            <input
              type="number"
              name="fragmentCount"
              required
              min={2}
              max={100}
              defaultValue={s.fragmentCount}
            />
          </label>
        </div>
        <h3>Rule weights</h3>
        <small>
          Choose 0 to disable a rule or 1–10 to adjust its weight for this report. Settings stay in this view.
        </small>
        <div className="weights-grid">
          {report.results.map((r) => (
            <label key={r.rule.id} className="row spread">
              {r.rule.name}
              <input name={r.rule.id} type="number" defaultValue={r.weight} min={0} max={10} required />
            </label>
          ))}
        </div>
        <div className="row">
          <button type="submit" className="btn primary">
            Apply settings
          </button>
          <button
            type="button"
            className="btn"
            onClick={(e) => {
              e.currentTarget.form?.reset()
              apply()
            }}
          >
            Restore defaults
          </button>
        </div>
      </form>
    </details>
  )
}

function Summary({ report: r }: { report: Report }) {
  const s = r.overall
  return (
    <section className="card health-summary">
      <div className="health-primary">
        <div className="score-circle">
          <svg viewBox="0 0 100 100" aria-hidden="true">
            <circle cx="50" cy="50" r="44" fill="none" stroke="var(--line)" strokeWidth="7" />
            <circle
              cx="50"
              cy="50"
              r="44"
              fill="none"
              stroke="var(--accent)"
              strokeWidth="7"
              pathLength="100"
              strokeDasharray={String(s.score ?? 0) + ' 100'}
              transform="rotate(-90 50 50)"
              strokeLinecap="round"
            />
          </svg>
          <span>
            {s.score ?? '—'}
            <small>/ 100</small>
          </span>
        </div>
        <div>
          <h2>Design score</h2>
          <strong>{s.coverage}% coverage</strong>
          <p>
            {s.assessedChecks} assessed · {s.unknownChecks} unknown
          </p>
        </div>
      </div>
      <div className="category-grid">
        {Object.entries(r.categories).map(([category, c]) => (
          <article key={category}>
            <div className="row spread">
              <strong>{title(category)}</strong>
              <b>{c.score ?? '—'}</b>
            </div>
            <div className="score-track">
              <div style={{ width: (c.score ?? 0) + '%' }} />
            </div>
            <small className={c.applicableRules && c.coverage < 50 ? 'limited-coverage' : ''}>
              {c.applicableRules === 0
                ? 'No applicable rules'
                : c.coverage + '% coverage' + (c.coverage < 50 ? ' · Limited' : '')}
            </small>
          </article>
        ))}
      </div>
      <p className="health-note">
        <CircleHelp />A design heuristic based on saved metadata. Production reliability is unmeasured. A dash
        means there is no assessed score.
      </p>
    </section>
  )
}

export function Audit({ model }: { model: Architecture }) {
  const path = resource(model.projectId, model.id) + '/audit'
  const versionId = model.version.id
  const [settings, apply] = useState<Settings>()
  const [filter, choose] = useState('ALL')
  const query = useQuery({
    queryKey: [path, versionId, settings],
    queryFn: () => api<Report>(path, 'POST', { versionId, settings }),
  })
  if (query.isPending) return <Busy text="Checking saved architecture…" />
  if (query.isError)
    return (
      <>
        <Failure error={query.error} retry={query.refetch} />
        <button className="btn" onClick={() => apply(undefined)}>
          Restore defaults
        </button>
      </>
    )
  const r = query.data
  const g = model.version.graph
  const name = (id: string) => g.nodes.find((n) => n.id === id)?.displayName || id.slice(0, 8)
  const resultOrder = ['REVIEW', 'UNKNOWN', 'PASS', 'NOT_APPLICABLE', 'DISABLED']
  const rows = r.results
    .filter((x) => filter === 'ALL' || (filter === 'UNKNOWN' ? x.unknown > 0 : x.status === filter))
    .sort((a, b) => resultOrder.indexOf(a.status) - resultOrder.indexOf(b.status))
  return (
    <div className="assessment column">
      <Summary report={r} />
      <Rubric
        key={JSON.stringify(settings)}
        report={r}
        apply={(s) => {
          choose('ALL')
          apply(s)
        }}
      />
      <section className="card audit-list" key={'rules' + JSON.stringify(settings)}>
        <div className="row spread flex-wrap audit-head">
          <h2 className="row">
            <Activity />
            Rule checks
          </h2>
          <div className="assessment-tabs row">
            {['ALL', 'REVIEW', 'UNKNOWN', 'PASS'].map((f) => (
              <button key={f} aria-pressed={filter === f} onClick={() => choose(f)}>
                {title(f)}{' '}
                {
                  r.results.filter((x) => f === 'ALL' || (f === 'UNKNOWN' ? x.unknown > 0 : x.status === f))
                    .length
                }
              </button>
            ))}
          </div>
        </div>
        {!rows.length && <p className="empty">No rules match this filter.</p>}
        {rows.map((item) => {
          const { rule, status } = item
          const Icon = status === 'PASS' ? ShieldCheck : status === 'REVIEW' ? AlertTriangle : CircleHelp
          return (
            <details key={rule.id + filter} className="audit-rule">
              <summary>
                <span className={'check-state ' + status}>
                  <Icon />
                  {title(status)}
                </span>
                <span>
                  <strong>{rule.name}</strong>
                  <small>
                    {title(rule.category)} · {title(rule.severity)} severity · Weight {item.weight}
                  </small>
                </span>
                <small className="counts">
                  {item.reviews} review · {item.unknown} unknown · {item.passed} pass
                </small>
                <ChevronDown />
              </summary>
              <div className="rule-body column">
                <p>{rule.description}</p>
                <small>
                  {rule.id} · v{rule.version} ·{' '}
                  {rule.styles.length === styles.length
                    ? 'All architecture types'
                    : rule.styles.map(title).join(', ')}{' '}
                  · Default weight {rule.defaultWeight}
                </small>
                {status === 'NOT_APPLICABLE' && <p>No matching elements or style for this rule.</p>}
                {status === 'DISABLED' && <p>Disabled by a zero weight.</p>}
                {item.findings.map((f, index) => {
                  if (
                    (filter === 'UNKNOWN' && f.status !== 'UNKNOWN') ||
                    (filter === 'REVIEW' && f.status !== 'REVIEW')
                  )
                    return null
                  const links = g.edges.filter((e) => f.edges.includes(e.id))
                  return (
                    <article key={index}>
                      <strong>
                        <span className={'assessment-chip ' + f.status}>{title(f.status)}</span>{' '}
                        {f.nodes.map(name).join(' · ')}
                      </strong>
                      {links.map((e) => (
                        <small key={e.id}>
                          {name(e.sourceNodeId)} → {name(e.targetNodeId)} · {e.protocol}
                        </small>
                      ))}
                      <p>{f.explanation}</p>
                      <Explain
                        model={model}
                        request={{ kind: 'AUDIT', versionId, settings: r.settings, ruleId: rule.id, index }}
                      />
                    </article>
                  )
                })}
                {!!item.findings.length && (
                  <p>
                    <strong>Recommendation</strong> · {rule.recommendation}
                  </p>
                )}
              </div>
            </details>
          )
        })}
      </section>
    </div>
  )
}

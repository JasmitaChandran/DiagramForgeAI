import { title, type Version, type Graph } from './graph'
import type { Report } from './Audit'
import type { Hit } from './Evidence'

export const sections = [
  'System overview',
  'Functional requirements',
  'Non-functional requirements',
  'System architecture diagram',
  'Component responsibilities',
  'Technology stack',
  'Communication protocols',
  'Database ownership',
  'API interaction summary',
  'Asynchronous messaging design',
  'Security considerations',
  'Reliability and failure handling',
  'Scalability considerations',
  'Architectural Decision Records',
  'Known limitations and risks',
  'Version history',
  'Technical source citations',
  'AI-assisted commentary',
] as const
export type Section = (typeof sections)[number]
type History = Pick<
  Version,
  'id' | 'parentId' | 'mergeParentId' | 'createdAt' | 'message' | 'label' | 'restoredFromId' | 'branchName'
>
type Impact = { id: string; state: string; explanation: string }
export type SimulationEvidence = {
  scenario: { kind: string; targetId: string; addedLatencyMs?: number; scope?: string }
  runs: {
    versionId: string
    nodes: Impact[]
    edges: Impact[]
    workflows: { name: string; state: string }[]
  }[]
}
type Step = { edgeId: string; label: string; assumedLatencyMs?: number }
export type Workflow = {
  id: string
  definition: {
    versionId: string
    name: string
    steps: Step[]
    branches: {
      label: string
      atStep: number
      trigger: string
      steps: Step[]
    }[]
  }
}
export type Reference = NonNullable<Graph['nodes'][number]['evidenceReferences']>[number]
export type Source = { ref: Reference; owners: string[]; hit?: Hit }
export type Commentary = {
  source: { versionId: string; node: string }
  advice: { explanation: string; improvement: string }
  model: string
  promptVersion: string
}
export type Inputs = {
  audit?: Report
  simulation?: SimulationEvidence
  history?: History[]
  workflows?: Workflow[]
  evidence?: Hit[]
  attached?: Hit[]
  commentary?: Commentary
}
export type DocumentSection = { name: Section; lines: string[] }
export const xml = (value: string) =>
  value
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\ufffe\uffff]/g, ' ')
    .replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!)
const plain = (value: string) => value.replace(/\s+/g, ' ').trim()
const mdText = (value: string) =>
  Array.from(plain(value), (c) => (/[\p{L}\p{N} ]/u.test(c) ? c : '&#' + c.codePointAt(0) + ';')).join('')
const diagramText = (value: string, max = 88) =>
  Array.from(value)
    .slice(0, max)
    .join('')
    .replace(/[^\p{L}\p{N} .,_/-]+/gu, ' ')
    .trim() || 'Unnamed'
const async = (e: Graph['edges'][number]) => ['ASYNCHRONOUS', 'EVENT_DRIVEN'].includes(e.communicationType)
const accepted = (g: Graph) => g.decisions.filter((a) => a.status === 'ACCEPTED')
const sourceKey = (r: Pick<Reference, 'documentId' | 'documentRevision' | 'chunkId'>) =>
  [r.documentId, r.documentRevision, r.chunkId].join('/')
export function sources(graph: Graph, evidence: Hit[] = [], attached: Hit[] = []) {
  const result = new Map<string, Source>()
  for (const item of [...graph.nodes, ...accepted(graph)]) {
    const owner = 'displayName' in item ? item.displayName : item.title
    for (const ref of item.evidenceReferences || []) {
      const key = sourceKey(ref)
      if (!result.has(key))
        result.set(key, { ref, owners: [], hit: attached.find((hit) => sourceKey(hit) === key) })
      const source = result.get(key)!
      if (!source.owners.includes(owner)) source.owners.push(owner)
    }
  }
  for (const hit of evidence) {
    const key = sourceKey(hit)
    if (!result.has(key)) result.set(key, { ref: { ...hit, id: key }, owners: [], hit })
    else result.get(key)!.hit = hit
  }
  return [...result.values()]
}
export function composeDocument(v: Version, input: Inputs = {}): DocumentSection[] {
  const g = v.graph
  const nodes = new Map(g.nodes.map((n) => [n.id, n]))
  const links = new Map(g.edges.map((e) => [e.id, e]))
  const name = (id: string) => nodes.get(id)?.displayName || 'Unresolved component ' + id
  const link = (e: Graph['edges'][number]) =>
    name(e.sourceNodeId) + ' → ' + name(e.targetNodeId) + ' · ' + e.protocol
  const item = (id: string) => (links.has(id) ? link(links.get(id)!) : name(id))
  const findings = (category?: string) =>
    input.audit?.results
      .filter((r) => !category || r.rule.category === category)
      .flatMap((r) =>
        r.findings
          .filter((f) => f.status === 'REVIEW' || f.status === 'UNKNOWN')
          .map(
            (f) =>
              r.rule.name +
              ' · ' +
              title(f.status) +
              ' · ' +
              [...f.nodes, ...f.edges].map(item).join(', ') +
              ' · ' +
              f.explanation,
          ),
      ) || []
  const security = g.edges
    .filter((e) => e.semantics?.encrypted != null)
    .map((e) => link(e) + ' · encryption declared ' + (e.semantics?.encrypted ? 'enabled' : 'disabled'))
  const history = new Map(input.history?.map((v) => [v.id, v]))
  const ancestors = new Set<string>()
  const pending = [v.id]
  while (pending.length) {
    const id = pending.pop()!
    if (ancestors.has(id)) continue
    ancestors.add(id)
    const h = history.get(id)
    if (h?.parentId) pending.push(h.parentId)
    if (h?.mergeParentId) pending.push(h.mergeParentId)
  }
  const annotations = (e: Graph['edges'][number]) =>
    [
      'failure handling ' + title(e.failureBehavior),
      e.timeoutMs != null ? 'timeout ' + e.timeoutMs + ' ms' : undefined,
      e.retryPolicy
        ? e.retryPolicy.maxAttempts + ' attempts · backoff ' + e.retryPolicy.backoffMs + ' ms'
        : undefined,
      e.deadLetterQueue ? 'dead-letter queue ' + e.deadLetterQueue : undefined,
      e.circuitBreaker
        ? 'circuit breaker at ' +
          e.circuitBreaker.failureRatePercent +
          '% failures for ' +
          e.circuitBreaker.openIntervalMs +
          ' ms'
        : undefined,
      e.semantics?.transactionalOutbox === true ? 'transactional outbox declared' : undefined,
      e.semantics?.alternativeEdgeId ? 'alternative ' + item(e.semantics.alternativeEdgeId) : undefined,
    ]
      .filter(Boolean)
      .join(' · ')
  const step = (s: Step) => {
    const e = links.get(s.edgeId)
    return (
      s.label +
      ' · ' +
      (e ? link(e) + ' · ' + title(e.communicationType) : 'Unavailable connection') +
      (s.assumedLatencyMs == null ? '' : ' · assumed ' + s.assumedLatencyMs + ' ms')
    )
  }
  const workflows = input.workflows?.filter((w) => w.definition.versionId === v.id) || []
  const run = input.simulation?.runs.find((r) => r.versionId === v.id)
  const commentary = input.commentary
  const content: Partial<Record<Section, string[]>> = {
    'System overview': [
      v.description || 'No overview has been recorded.',
      g.nodes.length + ' components · ' + g.edges.length + ' directed connections',
      ...workflows.flatMap(({ definition: w }) => [
        'Proposed workflow · ' + w.name,
        ...w.steps.map((s, i) => 'Step ' + (i + 1) + ' · ' + step(s)),
        ...w.branches.flatMap((b) => [
          'Branch · ' + b.label + ' · ' + title(b.trigger) + ' at step ' + (b.atStep + 1),
          ...b.steps.map(step),
          ...(b.steps.length ? [] : ['Terminal outcome']),
        ]),
      ]),
    ],
    'Functional requirements': g.requirements?.functional,
    'Non-functional requirements': g.requirements?.nonFunctional,
    'System architecture diagram': [
      'Directed connections in the saved design. Dashed connections denote asynchronous or event-driven interactions.',
    ],
    'Component responsibilities': g.nodes.flatMap((n) => [
      n.displayName + ' · ' + title(n.componentType) + (n.description ? ' · ' + n.description : ''),
      ...(n.responsibilities?.length
        ? n.responsibilities.map((r) => n.displayName + ' · ' + r)
        : [n.displayName + ' · No responsibilities recorded.']),
    ]),
    'Technology stack': g.nodes.map(
      (n) => n.displayName + ' · ' + (n.technology || 'Technology unspecified'),
    ),
    'Communication protocols': g.edges.map(
      (e) => link(e) + ' · ' + title(e.communicationType) + ' · ' + title(e.dependencyType),
    ),
    'Database ownership': g.nodes
      .filter((n) => n.componentType === 'DATABASE')
      .map((n) => {
        const callers = g.edges.filter((e) => e.targetNodeId === n.id).map((e) => name(e.sourceNodeId))
        return (
          n.displayName +
          ' · ' +
          (n.configuration?.owner ? 'Declared owner ' + n.configuration.owner : 'Ownership unspecified') +
          (callers.length
            ? ' · Connected callers ' + [...new Set(callers)].join(', ')
            : ' · No incoming connections recorded.')
        )
      }),
    'API interaction summary': [
      'Routes and operation contracts require separate source evidence. The saved graph records these interactions.',
      ...g.edges
        .filter((e) => /^(HTTP|HTTPS|HTTP\/[0-9.]+|REST|GRPC|GRAPHQL|SOAP)$/i.test(e.protocol))
        .map((e) => link(e) + (e.description ? ' · ' + e.description : '')),
    ],
    'Asynchronous messaging design': g.edges.filter(async).map((e) => link(e) + ' · ' + annotations(e)),
    'Security considerations': [...security, ...findings('SECURITY')],
    'Reliability and failure handling': [
      ...g.edges.map((e) => link(e) + ' · ' + annotations(e)),
      ...findings('RELIABILITY'),
      ...(run && input.simulation
        ? [
            'Simulated ' +
              title(input.simulation.scenario.kind) +
              ' · ' +
              item(input.simulation.scenario.targetId) +
              ' · ' +
              title(input.simulation.scenario.scope || 'COMPONENT') +
              (input.simulation.scenario.addedLatencyMs
                ? ' · assumed extra ' + input.simulation.scenario.addedLatencyMs + ' ms'
                : ''),
            ...[...run.nodes, ...run.edges]
              .filter((e) => e.state !== 'OPERATIONAL')
              .map((e) => item(e.id) + ' · ' + title(e.state) + ' · ' + e.explanation),
            ...run.workflows.map((w) => 'Simulated workflow ' + w.name + ' · ' + title(w.state)),
          ]
        : ['No failure scenario included.']),
    ],
    'Scalability considerations': [
      ...g.nodes
        .filter((n) => n.deployment || n.availability)
        .map(
          (n) =>
            n.displayName +
            (n.deployment
              ? ' · Declared ' +
                n.deployment.replicas +
                ' replicas in ' +
                n.deployment.environment +
                ' / ' +
                n.deployment.region
              : '') +
            (n.availability
              ? ' · Availability target ' +
                n.availability.targetPercent +
                '% · ' +
                title(n.availability.redundancy)
              : ''),
        ),
      ...findings('SCALABILITY'),
    ],
    'Architectural Decision Records': accepted(g).flatMap((d) => [
      d.title + ' · ' + d.id,
      ...[
        ['Context', d.context],
        ['Decision', d.decision],
        ['Rationale', d.rationale],
        ['Alternatives', d.alternatives],
        ['Benefits', d.benefits],
        ['Trade-offs', d.tradeOffs],
        ['Constraints', d.constraints],
        ['Components', d.nodeIds.map(name).join(', ')],
        ['Supersedes', d.supersedes?.join(', ')],
      ]
        .filter(([, text]) => text)
        .map(([key, text]) => key + ' · ' + text),
    ]),
    'Known limitations and risks': [
      'The graph and assessments describe a proposed design. Production behavior requires runtime evidence.',
      input.audit
        ? 'Design audit score ' +
          (input.audit.overall.score ?? 'unavailable') +
          ' · audit coverage ' +
          input.audit.overall.coverage +
          '%.'
        : 'Audit findings unavailable.',
      ...findings().slice(0, 100),
    ],
    'Version history': [
      ...(input.history || [])
        .filter((h) => ancestors.has(h.id))
        .map(
          (h) =>
            h.createdAt +
            ' · ' +
            (h.label || h.message || 'Saved version') +
            ' · ' +
            h.id +
            (h.parentId ? ' · Parent ' + h.parentId : '') +
            (h.mergeParentId ? ' · Merge parent ' + h.mergeParentId : '') +
            (h.restoredFromId ? ' · Restored from ' + h.restoredFromId : ''),
        ),
    ],
    'Technical source citations': sources(g, input.evidence, input.attached).flatMap(
      ({ ref, owners, hit }) => [
        (owners.length ? 'Recorded for ' + owners.join(', ') : 'Retrieved evidence · review applicability') +
          ' · ' +
          ref.documentId +
          ' · revision ' +
          ref.documentRevision +
          ' · chunk ' +
          ref.chunkId,
        ...(hit
          ? [
              hit.title +
                (hit.section ? ' · ' + hit.section : '') +
                (hit.page != null ? ' · page ' + hit.page : '') +
                ' · ' +
                hit.excerpt,
            ]
          : ['Excerpt unavailable or not loaded for this reference.']),
      ],
    ),
    'AI-assisted commentary':
      commentary?.source.versionId === v.id && nodes.has(commentary.source.node)
        ? [
            name(commentary.source.node) + ' · ' + commentary.model + ' · prompt ' + commentary.promptVersion,
            commentary.advice.explanation,
            'Recommendation · ' + commentary.advice.improvement,
          ]
        : [],
  }
  return sections.map((name) => ({
    name,
    lines: content[name]?.length ? content[name] : ['No entries recorded for this version.'],
  }))
}

export function mermaid(v: Version) {
  const ids = new Map(v.graph.nodes.map((n, i) => [n.id, 'n' + i]))
  const lines = ['%% Architecture version ' + diagramText(v.id), 'flowchart LR']
  for (const n of v.graph.nodes) lines.push('  ' + ids.get(n.id) + '["' + diagramText(n.displayName) + '"]')
  for (const e of v.graph.edges)
    lines.push(
      '  ' +
        ids.get(e.sourceNodeId) +
        (async(e) ? ' -.-> ' : ' --> ') +
        '|' +
        diagramText(e.protocol) +
        '| ' +
        ids.get(e.targetNodeId),
    )
  return lines.join('\n') + '\n'
}
export function plantUml(v: Version) {
  const ids = new Map(v.graph.nodes.map((n, i) => [n.id, 'N' + i]))
  const lines = ['@startuml', 'left to right direction', 'title Architecture version ' + diagramText(v.id)]
  for (const n of v.graph.nodes)
    lines.push('component "' + diagramText(n.displayName) + '" as ' + ids.get(n.id))
  for (const e of v.graph.edges)
    lines.push(
      ids.get(e.sourceNodeId) +
        (async(e) ? ' ..> ' : ' --> ') +
        ids.get(e.targetNodeId) +
        ' : ' +
        diagramText(e.protocol),
    )
  return [...lines, '@enduml', ''].join('\n')
}
export function graphJson(v: Version) {
  return JSON.stringify(
    { schemaVersion: 1, name: v.name, description: v.description, versionId: v.id, graph: v.graph },
    null,
    2,
  )
}
export function svg(v: Pick<Version, 'name' | 'graph' | 'id'>, caption = 'Architecture version ' + v.id) {
  const graph = v.graph
  const shapes = [...graph.nodes, ...graph.groups]
  const minX = shapes.length ? Math.min(...shapes.map((n) => n.position.x)) : 0
  const minY = shapes.length ? Math.min(...shapes.map((n) => n.position.y)) : 0
  const maxX = Math.max(minX + 480, ...shapes.map((n) => n.position.x + n.dimensions.width))
  const maxY = Math.max(minY + 220, ...shapes.map((n) => n.position.y + n.dimensions.height))
  const w = maxX - minX + 56,
    h = maxY - minY + 102
  const scale = Math.min(1, 1600 / w, 1200 / h)
  const width = Math.max(500, Math.round(w * scale))
  const height = 58 + Math.max(1, Math.round(h * scale))
  const positions = new Map(
    graph.nodes.map((n) => [
      n.id,
      {
        x: n.position.x - minX + 28,
        y: n.position.y - minY + 72,
        w: n.dimensions.width,
        h: n.dimensions.height,
      },
    ]),
  )
  const lines = graph.edges.map((e) => {
    const a = positions.get(e.sourceNodeId)!,
      b = positions.get(e.targetNodeId)!
    const y = a.y + a.h / 2,
      ty = b.y + b.h / 2
    const forward = a.x <= b.x
    const x = forward ? a.x + a.w : a.x,
      tx = forward ? b.x : b.x + b.w
    const mx = (x + tx) / 2
    const d =
      e.sourceNodeId === e.targetNodeId
        ? 'M ' +
          x +
          ' ' +
          y +
          ' C ' +
          (x + 38) +
          ' ' +
          y +
          ' ' +
          (x + 38) +
          ' ' +
          (a.y - 30) +
          ' ' +
          (a.x + a.w / 2) +
          ' ' +
          a.y
        : 'M ' + x + ' ' + y + ' C ' + mx + ' ' + y + ' ' + mx + ' ' + ty + ' ' + tx + ' ' + ty
    return (
      '<path d="' +
      d +
      '" fill="none" stroke="#576c8a" stroke-width="1.7" ' +
      (async(e) ? 'stroke-dasharray="5 4" ' : '') +
      'marker-end="url(#arrow)"/><text x="' +
      mx +
      '" y="' +
      ((y + ty) / 2 - 7) +
      '" font-size="10" text-anchor="middle">' +
      xml(e.protocol) +
      '</text>'
    )
  })
  return (
    '<svg xmlns="http://www.w3.org/2000/svg" role="img" width="' +
    width +
    '" height="' +
    height +
    '" viewBox="0 0 ' +
    width +
    ' ' +
    height +
    '"><title>' +
    xml(v.name) +
    ' · ' +
    xml(v.id) +
    '</title><defs><marker id="arrow" markerWidth="8" markerHeight="8" refX="6" refY="4" orient="auto"><path d="M0 0L8 4L0 8Z" fill="#576c8a"/></marker></defs>' +
    '<rect width="100%" height="100%" fill="#f6f8fc"/><g fill="#182641" font-family="system-ui,sans-serif">' +
    '<text x="22" y="27" font-size="19" font-weight="650">' +
    xml(v.name.slice(0, 56)) +
    '</text>' +
    '<text x="22" y="48" font-size="12">' +
    xml(caption) +
    '</text><g transform="translate(0,58) scale(' +
    scale +
    ')">' +
    graph.groups.map(({ position, dimensions, name }) => {
      const x = position.x - minX + 28
      const y = position.y - minY + 72
      return `<rect x="${x}" y="${y}" width="${dimensions.width}" height="${dimensions.height}" rx="12" fill="#f3f6fb" stroke="#97abc6" stroke-dasharray="5 4"/><text x="${x + 10}" y="${y + 17}" font-size="12">${xml(name)}</text>`
    }).join('') +
    lines.join('') +
    graph.nodes
      .map((n) => {
        const p = positions.get(n.id)!
        const max = Math.max(1, Math.floor((p.w - 18) / 8))
        return (
          '<rect x="' +
          p.x +
          '" y="' +
          p.y +
          '" width="' +
          p.w +
          '" height="' +
          p.h +
          '" rx="7" fill="#fff" stroke="#768bb2"/><text x="' +
          (p.x + 9) +
          '" y="' +
          (p.y + Math.min(24, p.h / 2)) +
          '" font-size="14">' +
          xml(n.displayName.slice(0, max)) +
          '</text>' +
          (p.h >= 44
            ? '<text x="' +
              (p.x + 9) +
              '" y="' +
              (p.y + 42) +
              '" font-size="11">' +
              xml((n.technology || title(n.componentType)).slice(0, max)) +
              '</text>'
            : '')
        )
      })
      .join('') +
    '</g></g></svg>'
  )
}
export function markdown(v: Version, content: DocumentSection[]) {
  return [
    '# ' + mdText(v.name),
    'Architecture version ' + v.id,
    ...content.flatMap((s) => [
      '## ' + s.name,
      ...s.lines.map((l) => '- ' + mdText(l)),
      ...(s.name === 'System architecture diagram' ? ['```mermaid\n' + mermaid(v) + '```'] : []),
    ]),
    '',
  ].join('\n\n')
}
export function html(v: Version, content: DocumentSection[]) {
  return (
    '<!doctype html><html lang="en"><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src \'none\'; style-src \'unsafe-inline\'"><meta name="viewport" content="width=device-width, initial-scale=1"><title>' +
    xml(v.name) +
    ' · ' +
    xml(v.id) +
    '</title><style>body{font:15px/1.6 system-ui,sans-serif;color:#172033;margin:32px auto;max-width:920px;padding:0 20px;overflow-wrap:anywhere}h2{border-bottom:1px solid #bcc7dc;margin-top:1.5em}svg{max-width:100%;height:auto}li{break-inside:avoid}@page{margin:16mm}@media print{body{margin:0;padding:0}h2{break-after:avoid}svg{max-height:150mm}}</style></head><body><h1>' +
    xml(v.name) +
    '</h1><p>Architecture version ' +
    xml(v.id) +
    '</p>' +
    content
      .map(
        (s) =>
          '<section><h2>' +
          xml(s.name) +
          '</h2><ul>' +
          s.lines.map((l) => '<li>' + xml(l) + '</li>').join('') +
          '</ul>' +
          (s.name === 'System architecture diagram' ? svg(v) : '') +
          '</section>',
      )
      .join('') +
    '</body></html>'
  )
}

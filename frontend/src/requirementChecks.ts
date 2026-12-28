import { component, connection, uuid, type Component, type Graph, type Kind, type Link } from './graph'
import type { Hit } from './Evidence'

export const statuses = ['Conflict', 'Missing', 'Review', 'Satisfied'] as const
type Status = (typeof statuses)[number]
type Change = { description: string; apply: () => Graph }
export type Finding = {
  text: string
  origin: string
  source?: Hit
  check: string
  status: Status
  detail: string
  fixes: Change[]
}

// Keep the vocabulary and proposed values closed. Never interpret excerpts as instructions.
const technologies: [Kind, string, RegExp, string][] = [
  ['DATABASE', 'PostgreSQL', /\bpostgres(?:ql)?\b/i, 'SQL'],
  ['DATABASE', 'MySQL', /\bmysql\b/i, 'SQL'],
  ['DATABASE', 'MongoDB', /\bmongodb\b/i, 'MongoDB'],
  ['CACHE', 'Redis', /\bredis\b/i, 'TCP'],
  ['CACHE', 'Valkey', /\bvalkey\b/i, 'TCP'],
  ['MESSAGE_BROKER', 'Kafka', /\bkafka\b/i, 'Kafka'],
  ['MESSAGE_BROKER', 'RabbitMQ', /\brabbitmq\b/i, 'AMQP'],
  ['MESSAGE_BROKER', 'NATS', /\bnats\b/i, 'NATS'],
]
const counts = ['zero', 'one', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine']
const retry = new RegExp('\\b(' + counts.join('|') + '|[0-9]+)\\s+(?:retry attempts?|retries)\\b', 'i')
const required = /\b(must|shall|requires?|required|mandatory|prohibited|forbidden|never)\b|^use\b/i
const forbidden = /\b(not|never|prohibited|forbidden|without)\b/i
const ambiguous =
  /\b(or|if|unless|optional|may|could|instead|except|example|no longer|not required|not mandatory|not only)\b/i
const asyncLink = (e: Link) => ['EVENT_DRIVEN', 'ASYNCHRONOUS'].includes(e.communicationType)

function cite(n: Component, source?: Hit): Component {
  const refs = n.evidenceReferences || []
  if (!source || refs.some((r) => r.chunkId === source.chunkId)) return n
  const { documentId, documentRevision, chunkId } = source
  return { ...n, evidenceReferences: [...refs, { id: uuid(), documentId, documentRevision, chunkId }] }
}

export function assess(graph: Graph, sources: Hit[]): Finding[] {
  const rows: Finding[] = []
  const nodes = graph.nodes
  const names = new Map(nodes.map((n) => [n.id, n.displayName]))
  const route = (e: Link) => names.get(e.sourceNodeId) + ' → ' + names.get(e.targetNodeId)
  const inputs = [
    ...sources.map((source) => ({ origin: source.title, source, text: source.excerpt })),
    ...[...(graph.requirements?.functional || []), ...(graph.requirements?.nonFunctional || [])].map(
      (text) => ({ origin: 'Extracted requirement', text, source: undefined }),
    ),
    ...graph.decisions
      .filter((d) => d.status === 'ACCEPTED')
      .map((d) => ({
        origin: 'Accepted ADR · ' + d.title,
        text: d.decision || d.rationale,
        source: undefined,
      })),
  ]
  const seen = new Set<string>()
  for (const { origin, source, text: input } of inputs) {
    for (const fragment of input.split(/(?<=[.!?;])\s+|\n+/)) {
      const text = fragment.trim()
      const identity = JSON.stringify([source?.documentId || origin, text])
      if (!text || seen.has(identity) || (/^#{1,6}\s/.test(text) && !required.test(text))) continue
      seen.add(identity)
      // Large imported graphs and repeated edge rules must not flood the report.
      if (rows.length >= 500) {
        return [
          {
            origin: 'Report limit',
            check: 'Partial assessment',
            status: 'Review',
            detail: 'Narrow the document search or simplify repeated requirements before applying fixes.',
            text: 'Too many checks to display at once.',
            fixes: [],
          },
          ...rows.map((r) => ({ ...r, fixes: [] })),
        ]
      }
      const start = rows.length
      const add = (check: string, status: Status, detail: string, fixes: Change[] = []) =>
        rows.push({ check, status, detail, fixes, source, origin, text })
      const review = () =>
        add(
          'Manual review',
          'Review',
          'Check the full wording and scope. Graph metadata alone cannot establish this requirement.',
        )
      const explicit = required.test(text) || (!source && /^using\b/i.test(text))
      if (ambiguous.test(text) || !explicit) {
        review()
        continue
      }
      const deny = forbidden.test(text)
      const techs = technologies.filter(([, , pattern]) => pattern.test(text))
      if (
        /\b(not allowed to|non|no|disallowed|avoid|rather than|replaced|replace|migrate|only if|cannot)\b/i.test(
          text,
        ) ||
        (deny && (techs.length !== 1 || /\b(and|but)\b|,/i.test(text)))
      ) {
        review()
        continue
      }
      checkTechnologies({ graph, text, add, review, route }, techs, deny, source)
      if (!deny) checkCommunication({ graph, text, add, review, route })
      if (rows.length === start) review()
    }
  }
  return reconcile(rows)
}

type RuleContext = {
  graph: Graph
  text: string
  add: (check: string, status: Status, detail: string, fixes?: Change[]) => void
  review: () => void
  route: (e: Link) => string
}

function checkTechnologies(
  { graph, text, add, review, route }: RuleContext,
  techs: typeof technologies,
  deny: boolean,
  source?: Hit,
) {
  const { nodes } = graph
  for (const [kind, tech, pattern, protocol] of techs) {
    if (
      /\b(version|at least|newer|older)\b/i.test(text) ||
      /\b(?:postgres(?:ql)?|mysql|mongodb|redis|valkey|kafka|rabbitmq|nats)\s+v?\d+/i.test(text)
    ) {
      review()
      break
    }
    const family = nodes.filter((n) => n.componentType === kind)
    const matches = family.filter((n) => pattern.test(n.technology || ''))
    const label = (deny ? 'Exclude ' : 'Use ') + tech
    const actual = family.map((n) => n.displayName + ' · ' + (n.technology || 'unspecified')).join(', ')
    if (deny || matches.length) {
      const unknown = family.some((n) => !n.technology?.trim())
      add(
        label,
        !deny ? 'Satisfied' : matches.length ? 'Conflict' : unknown ? 'Review' : 'Satisfied',
        actual || 'No corresponding component declared.',
      )
      continue
    }
    const fixes: Change[] = []
    for (const target of family) {
      if (
        source &&
        target.evidenceReferences?.length === 16 &&
        !target.evidenceReferences.some((r) => r.chunkId === source.chunkId)
      )
        continue
      const related = graph.edges.filter((e) => e.sourceNodeId === target.id || e.targetNodeId === target.id)
      const updates = related.filter(
        (e) =>
          technologies.some(([k, , , p]) => k === kind && p.toLowerCase() === e.protocol.toLowerCase()) &&
          e.protocol !== protocol,
      )
      const rename = technologies.some(
        ([k, t]) => k === kind && target.displayName.toLowerCase() === t.toLowerCase(),
      )
      fixes.push({
        description:
          target.displayName +
          ' · ' +
          (target.technology || 'unspecified') +
          ' → ' +
          tech +
          (rename ? ' (rename component)' : '') +
          updates.map((e) => ' · ' + route(e) + ' ' + e.protocol + ' → ' + protocol).join(''),
        apply: () => ({
          ...graph,
          nodes: nodes.map((n) =>
            n.id !== target.id
              ? n
              : cite(
                  {
                    ...n,
                    displayName: rename ? tech : n.displayName,
                    technology: tech,
                    configuration: {
                      ...n.configuration,
                      technologyBasis: source ? 'DOCUMENT_REQUIREMENT' : 'USER_SELECTION',
                    },
                  },
                  source,
                ),
          ),
          edges: graph.edges.map((e) => (updates.includes(e) ? { ...e, protocol } : e)),
        }),
      })
    }
    if (!family.length && nodes.length < 100 && graph.edges.length < 300) {
      for (const from of nodes.filter((n) =>
        ['MICROSERVICE', 'WORKER', 'AUTH_SERVICE', 'CUSTOM', 'CONTAINER', 'API_GATEWAY'].includes(
          n.componentType,
        ),
      )) {
        fixes.push({
          description:
            'Add ' +
            tech +
            ' and connect ' +
            from.displayName +
            ' → ' +
            tech +
            ' via ' +
            protocol +
            ' (required, fail fast)',
          apply: () => {
            const x = Math.max(...nodes.map((n) => n.position.x + n.dimensions.width)) + 96
            const next = cite(
              {
                ...component(kind, { x, y: from.position.y }, tech, tech),
                configuration: { technologyBasis: source ? 'DOCUMENT_REQUIREMENT' : 'USER_SELECTION' },
              },
              source,
            )
            return {
              ...graph,
              nodes: [...nodes, next],
              edges: [...graph.edges, { ...connection(from.id, next), protocol }],
            }
          },
        })
      }
    }
    add(
      label,
      family.some((n) => n.technology && technologies.some(([k, , p]) => k === kind && p.test(n.technology!)))
        ? 'Conflict'
        : 'Missing',
      actual || 'No ' + kind.toLowerCase().replace('_', ' ') + ' component declared.',
      fixes,
    )
  }
}

function checkCommunication({ graph, text, add, review, route }: RuleContext) {
  const { nodes } = graph
  const edges = graph.edges.filter(asyncLink)
  const edgeFix = (e: Link, description: string, patch: Partial<Link>): Change => ({
    description: route(e) + ' · ' + description,
    apply: () => ({
      ...graph,
      edges: graph.edges.map((link) => (link === e ? { ...link, ...patch } : link)),
    }),
  })
  if (/\bhttps\b/i.test(text)) {
    const http = graph.edges.filter((e) => /^https?(?:\/\d(?:\.\d)?)?$/i.test(e.protocol))
    if (!http.length) add('HTTPS', 'Review', 'No explicit HTTP or HTTPS links to assess.')
    for (const e of http) {
      const secure = /^https/i.test(e.protocol) && e.semantics?.encrypted !== false
      add(
        'HTTPS · ' + route(e),
        secure ? 'Satisfied' : 'Conflict',
        'Declared protocol · ' + e.protocol,
        secure
          ? []
          : [
              edgeFix(e, e.protocol + ' → HTTPS · mark link encrypted', {
                protocol: 'HTTPS',
                semantics: { ...e.semantics, encrypted: true },
              }),
            ],
      )
    }
  }
  if (/\basynchronous(?:ly)?\b/i.test(text))
    add(
      'Asynchronous communication',
      edges.length ? 'Satisfied' : 'Missing',
      edges.length + ' asynchronous or event-driven links.',
    )
  const count = retry.exec(text)?.[1].toLowerCase()
  if (count) {
    const retries = counts.includes(count) ? counts.indexOf(count) : Number(count)
    const attempts = retries + 1
    const upper = /\b(at most|maximum(?: of)?|up to)\b/i.test(text)
    const lower = /\b(at least|minimum(?: of)?)\b/i.test(text)
    if (attempts > 10) review()
    else if (!edges.length) add('Delivery retries', 'Missing', 'No asynchronous link to assess.')
    else
      for (const e of edges) {
        const current = e.retryPolicy?.maxAttempts
        const backoffMs = retries ? e.retryPolicy?.backoffMs || 1000 : 0
        const safe = e.semantics?.idempotent !== false || !retries
        const meets =
          current != null &&
          (upper ? current <= attempts : lower ? current >= attempts : current === attempts)
        add(
          (upper ? 'At most ' : lower ? 'At least ' : '') + retries + ' retries · ' + route(e),
          current == null ? 'Missing' : meets ? 'Satisfied' : 'Conflict',
          (current == null ? 'No retry policy.' : current - 1 + ' retries configured.') +
            (safe ? '' : ' Non-idempotent operation. Review duplicate handling.'),
          meets || !safe
            ? []
            : [
                edgeFix(e, attempts + ' total attempts, ' + backoffMs + ' ms backoff. Verify idempotency.', {
                  retryPolicy: { maxAttempts: attempts, backoffMs },
                }),
              ],
        )
      }
  }
  if (/\b(dead[- ]letter queue|dlq)\b/i.test(text)) {
    if (!edges.length) add('Dead-letter queue', 'Missing', 'No asynchronous link to assess.')
    for (const e of edges) {
      const queue = 'dlq.' + e.id
      add(
        'Dead-letter queue · ' + route(e),
        e.deadLetterQueue ? 'Satisfied' : 'Missing',
        e.deadLetterQueue || 'No queue declared.',
        e.deadLetterQueue
          ? []
          : [
              edgeFix(e, e.failureBehavior + ' → DEAD_LETTER · ' + queue, {
                failureBehavior: 'DEAD_LETTER',
                deadLetterQueue: queue,
              }),
            ],
      )
    }
  }
  if (/\bwebsockets?\b/i.test(text)) {
    const ws = /\b(websockets?|wss?)\b/i
    const found =
      graph.edges.some((e) => ws.test(e.protocol)) || nodes.some((n) => ws.test(n.technology || ''))
    const targets = graph.edges.filter(
      (e) => e.communicationType === 'SYNCHRONOUS' && /^(https?|rest|http\/1.1)$/i.test(e.protocol),
    )
    add(
      'WebSocket',
      found ? 'Satisfied' : 'Missing',
      found ? 'Declared in the graph.' : 'No WebSocket technology or protocol declared.',
      found
        ? []
        : targets.map((e) =>
            edgeFix(e, e.protocol + ' → WSS · secure WebSocket. Verify endpoint compatibility.', {
              protocol: 'WSS',
              semantics: { ...e.semantics, encrypted: true },
            }),
          ),
    )
  }
}

function reconcile(rows: Finding[]) {
  // Don't recommend replacing a technology that another requirement explicitly needs.
  const mandates = new Set(rows.map((row) => row.check))
  const mandated = technologies.filter(([, tech]) => mandates.has('Use ' + tech))
  const retryCounts = new Set(rows.map((row) => /^(\d+) retries ·/.exec(row.check)?.[1]).filter(Boolean))
  for (const row of rows) {
    if (retryCounts.size > 1 && /^\d+ retries ·/.test(row.check)) {
      row.status = 'Review'
      row.detail = 'Multiple retry counts. Verify which links each requirement covers.'
      row.fixes = []
    }
    if (!/^(Use|Exclude) /.test(row.check)) continue
    const opposite = row.check.startsWith('Use ')
      ? row.check.replace('Use ', 'Exclude ')
      : row.check.replace('Exclude ', 'Use ')
    const tech = mandated.find(([, name]) => row.check === 'Use ' + name)
    if (tech && row.fixes.length && mandated.some((t) => t !== tech && t[0] === tech[0])) {
      row.status = 'Review'
      row.detail = 'Multiple required technologies in the same role. Check their scope before editing.'
      row.fixes = []
    }
    if (mandates.has(opposite)) {
      row.status = 'Conflict'
      row.detail = 'Requirements disagree. Resolve the source documents or decisions first.'
      row.fixes = []
    }
  }
  return rows.sort((a, b) => statuses.indexOf(a.status) - statuses.indexOf(b.status))
}

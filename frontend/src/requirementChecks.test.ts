import { expect, it } from 'vitest'
import { template } from './graph'
import type { Hit } from './Evidence'
import { assess } from './requirementChecks'

function source(excerpt: string): Hit {
  return {
    key: 'D1',
    documentId: crypto.randomUUID(),
    chunkId: crypto.randomUUID(),
    title: 'Delivery',
    documentRevision: '2',
    excerpt,
    score: 1,
    section: 'Overview',
  }
}

it('checks explicit constraints and cites the correct chunk on a stable replacement', () => {
  const original = template()
  const doc = source('Apache Kafka must be used. RabbitMQ must not be used. PostgreSQL is required.')
  const rows = assess(original, [doc])
  expect(rows.map((r) => r.status)).toEqual(['Conflict', 'Conflict', 'Satisfied'])
  const next = rows[0].fixes[0].apply()
  expect(next.nodes[5].id).toBe(original.nodes[5].id)
  expect(original.nodes[5].technology).toBe('RabbitMQ')
  expect(next.nodes[5].evidenceReferences?.[0].chunkId).toBe(doc.chunkId)
  expect(next.edges.filter((e) => e.targetNodeId === next.nodes[5].id).map((e) => e.protocol)).toEqual([
    'Kafka',
    'Kafka',
  ])
  expect(assess(next, [doc]).every((r) => r.status === 'Satisfied')).toBe(true)
})

it('adds a missing broker with a real source and rechecks without changing other nodes', () => {
  const graph = template(2)
  const doc = source('Must use Kafka.')
  const [row] = assess(graph, [doc])
  expect(row.status).toBe('Missing')
  const next = row.fixes[0].apply()
  expect(next.edges.at(-1)).toMatchObject({
    sourceNodeId: graph.nodes[1].id,
    targetNodeId: next.nodes.at(-1)?.id,
  })
  expect(next.nodes.slice(0, 4)).toEqual(graph.nodes)
  expect(assess(next, [doc])[0].status).toBe('Satisfied')
})

it('uses initial attempt plus retries, respects idempotency, and sets valid dead-letter behavior', () => {
  const g = template()
  g.edges[4].semantics = { idempotent: false }
  const doc = source(
    'Must use asynchronous delivery with three retry attempts. A dead-letter queue is required.',
  )
  const checks = assess(g, [doc])
  const retries = checks.filter((r) => r.check.startsWith('3 retries'))
  expect(retries[0].fixes).toEqual([])
  const retry = retries[1].fixes[0].apply()
  expect(retry.edges[5].retryPolicy).toEqual({ maxAttempts: 4, backoffMs: 1000 })
  const dlq = assess(retry, [doc])
    .find((r) => r.check.startsWith('Dead-letter'))!
    .fixes[0].apply()
  expect(dlq.edges[4]).toMatchObject({
    failureBehavior: 'DEAD_LETTER',
    deadLetterQueue: 'dlq.' + dlq.edges[4].id,
  })
})

it('keeps ambiguous, conflicting and unsupported evidence out of automatic fixes', () => {
  const graph = template()
  expect(assess(graph, [])).toEqual([])
  const rows = assess(graph, [
    source('Kafka must be used. Kafka is prohibited. Use MySQL or PostgreSQL. Support 100000 users.'),
  ])
  expect(rows.map((r) => r.status)).toEqual(['Conflict', 'Conflict', 'Review', 'Review'])
  expect(rows.every((r) => !r.fixes.length)).toBe(true)
  expect(assess(graph, [source('Kafka must be used. RabbitMQ is required.')])[0].status).toBe('Review')
})

it('includes only accepted decisions and keeps source-free checks separate', () => {
  const graph = template()
  graph.requirements = { functional: ['Use PostgreSQL'], nonFunctional: [] }
  graph.decisions = ['ACCEPTED', 'SUPERSEDED', 'REJECTED'].map((status) => ({
    id: crypto.randomUUID(),
    status,
    title: 'Cache',
    rationale: 'Redis is mandatory.',
    nodeIds: [],
  }))
  const rows = assess(graph, [])
  expect(rows.map((r) => r.origin)).toEqual(['Accepted ADR · Cache', 'Extracted requirement'])
  expect(rows[0].fixes[0].apply().nodes[6].evidenceReferences).toBeUndefined()
})

it('checks maximum retry counts conservatively and declines contradictory exact counts', () => {
  const graph = template()
  graph.edges[4].retryPolicy = { maxAttempts: 2, backoffMs: 200 }
  const rows = assess(graph, [source('Delivery must use at most three retries.')])
  expect(rows.map((r) => r.status)).toEqual(['Missing', 'Satisfied'])
  const conflict = assess(graph, [source('Use three retries. Use two retries.')])
  expect(conflict.every((r) => r.status === 'Review' && !r.fixes.length)).toBe(true)
})

it('proposes HTTPS and WSS only for compatible paths and avoids claiming version compliance', () => {
  const graph = template(2)
  graph.edges[0].protocol = 'HTTP'
  const checks = assess(graph, [source('Use HTTPS. Use WebSocket. Use PostgreSQL 18.')])
  expect(checks.map((r) => r.status)).toEqual(['Conflict', 'Missing', 'Review'])
  expect(checks[0].fixes[0].apply().edges[0].protocol).toBe('HTTPS')
  expect(checks[1].fixes[0].apply().edges[0].protocol).toBe('WSS')
})

it('skips Markdown headings and checks explicit extracted technology choices', () => {
  const graph = template()
  graph.requirements = { functional: ['Using PostgreSQL'], nonFunctional: [] }
  const rows = assess(graph, [source('# Delivery guarantees\nRabbitMQ must be used.')])
  expect(rows.map((row) => row.status)).toEqual(['Satisfied', 'Satisfied'])
})

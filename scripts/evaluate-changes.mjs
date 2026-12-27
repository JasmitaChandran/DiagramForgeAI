// Black-box evaluation against the local gateway. Only synthetic documents are uploaded.
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { writeFile } from 'node:fs/promises'
import { setTimeout as delay } from 'node:timers/promises'

const port = Number(process.env.WEB_PORT || 5173)
assert.ok(Number.isInteger(port) && port >= 1 && port <= 65535)
const root = 'http://127.0.0.1:' + port + '/api/v1'
let token
async function api(path, body, method = body ? 'POST' : 'GET', expected) {
  const response = await fetch(root + path, {
    method,
    headers: {
      ...(token ? { Authorization: 'Bearer ' + token } : {}),
      ...(body && !(body instanceof FormData) ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body == null ? undefined : body instanceof FormData ? body : JSON.stringify(body),
  })
  if (expected) {
    assert.equal(response.status, expected, path)
    return
  }
  if (!response.ok) throw Error(path + ' HTTP ' + response.status)
  return response.json()
}
const register = async () =>
  (
    await api('/auth/register', {
      email: randomUUID() + '@example.invalid',
      password: randomUUID() + randomUUID(),
    })
  ).accessToken
const other = await register()
token = undefined
const owner = (token = await register())
const base = '/projects/' + (await api('/projects', { name: 'Change evaluation' })).id

const nodes = [
  ['CLIENT', 'Web App', 'React'],
  ['API_GATEWAY', 'API Gateway', 'Spring Cloud'],
  ['MICROSERVICE', 'Template Service', 'Java'],
  ['MICROSERVICE', 'User Service', 'Java'],
  ['DATABASE', 'Shared Database', 'PostgreSQL'],
  ['MESSAGE_BROKER', 'RabbitMQ', 'RabbitMQ'],
  ['WORKER', 'Email Worker', 'Java'],
].map(([componentType, displayName, technology], i) => ({
  id: randomUUID(),
  displayName,
  technology,
  componentType,
  position: { x: i * 260, y: 0 },
  dimensions: { width: 190, height: 72 },
}))
const edges = [
  [0, 1],
  [1, 2],
  [2, 3],
  [2, 4],
  [3, 4],
  [2, 5],
  [5, 6],
].map(([from, to]) => ({
  id: randomUUID(),
  sourceNodeId: nodes[from].id,
  targetNodeId: nodes[to].id,
  protocol: to === 4 ? 'SQL' : to >= 5 ? 'AMQP' : 'HTTP',
  communicationType: to === 4 ? 'DATABASE_ACCESS' : to >= 5 ? 'EVENT_DRIVEN' : 'SYNCHRONOUS',
  dependencyType: 'REQUIRED',
  failureBehavior: 'FAIL_FAST',
  criticality: 'HIGH',
}))
const graph = {
  nodes,
  edges,
  decisions: [
    {
      id: randomUUID(),
      title: 'Shared store',
      status: 'ACCEPTED',
      rationale: 'Single source for user templates.',
      nodeIds: [nodes[4].id],
    },
    {
      id: randomUUID(),
      title: 'Use RabbitMQ',
      decision: 'Keep RabbitMQ for notification delivery.',
      status: 'ACCEPTED',
      rationale: 'Straightforward routing and work queues.',
      constraints: 'Preserve work queue behavior.',
      nodeIds: [nodes[5].id],
    },
  ],
}
const cases = [
  ['Add Redis caching to Template Service.', 'ADD_CACHE', 2],
  ['Replace RabbitMQ with Kafka.', 'REPLACE_BROKER', 5],
  ['Separate Authentication Service from User Service.', 'EXTRACT_AUTH', 3],
  ['Introduce retry and dead-letter queue mechanisms.', 'RETRY_DLQ', 2],
  ['Remove the shared database.', 'REMOVE_DATABASE', 4],
  ['Add a circuit breaker between Template Service and User Service.', 'CIRCUIT_BREAKER', 2],
]
const results = []
for (const [requestedChange, action, index] of cases) {
  let evidence
  if (action === 'RETRY_DLQ') {
    evidence = await api(base + '/documents', {
      title: 'Delivery policy',
      content: 'The notification platform must use asynchronous message delivery with three retry attempts.',
    })
    for (let attempt = 0; attempt < 30 && evidence.state === 'QUEUED'; attempt++) {
      await delay(1000)
      evidence = await api(base + '/documents/' + evidence.id)
    }
    assert.equal(evidence.state, 'INDEXED')
  }
  const head = await api(base + '/architectures/import', {
    schemaVersion: 1,
    name: action,
    description: 'Synthetic modification workflow',
    graph,
  })
  const input = {
    architectureId: head.id,
    baseVersionId: head.version.id,
    revision: head.branch.revision,
    requestedChange,
  }
  let job = await api(base + '/jobs/modify', input)
  for (let i = 0; i < 115 && ['QUEUED', 'RUNNING'].includes(job.state); i++) {
    await delay(2000)
    job = await api(base + '/jobs/' + job.id)
  }
  console.log(
    action,
    job.state,
    job.failure,
    job.result?.action,
    nodes.find((n) => n.id === job.result?.targetId)?.displayName,
  )
  results.push(job.result?.action === action && job.result?.targetId === nodes[index].id)
  if (process.env.PLAN_ONLY === 'true' || !results.at(-1)) continue
  const path = base + '/architectures/' + head.id
  const review = await api(path + '/proposals', { jobId: job.id })
  assert.equal((await api(path)).version.id, head.version.id)
  const { proposal } = review
  const ids = proposal.operations.map((op) => op.id)
  const changes = path + '/proposals/' + proposal.id
  const selection = { operationIds: ids }
  token = other
  await api(changes + '/accept', selection, 'POST', 404)
  token = owner
  if (evidence) {
    assert.equal(job.result.supportingEvidence[0].documentId, evidence.id)
    assert.equal(review.after.decisions.at(-1).evidenceReferences[0].documentId, evidence.id)
    const subset = await api(changes + '/preview', { operationIds: [ids[0]] })
    assert.equal(subset.impact.changedPaths.length, 1)
    assert.equal(subset.after.decisions.length, graph.decisions.length)
    await api(base + '/documents/' + evidence.id, undefined, 'DELETE', 204)
  }
  if (action === 'ADD_CACHE') {
    await api(changes + '/preview', { operationIds: [ids[0]] }, 'POST', 422)
    await api(changes + '/accept', { operationIds: [randomUUID()] }, 'POST', 422)
  }
  if (action === 'REPLACE_BROKER' || action === 'REMOVE_DATABASE') {
    const prior = graph.decisions[action === 'REPLACE_BROKER' ? 1 : 0]
    assert.deepEqual(
      review.decisionConflicts.map((c) => c.decisionId),
      [prior.id],
    )
    await api(changes + '/accept', selection, 'POST', 422)
    assert.equal((await api(path)).version.id, head.version.id)
    selection.acknowledgedDecisions = [prior.id]
    assert.deepEqual(review.after.decisions.at(-1).supersedes, [prior.id])
    assert.equal(review.after.decisions.at(-1).status, 'ACCEPTED')
    assert.equal(review.after.decisions.find((d) => d.id === prior.id).status, 'SUPERSEDED')
  }
  const approved = await api(changes + '/accept', selection)
  assert.equal(approved.version.parentId, head.version.id)
  assert.deepEqual(approved.version.graph, review.after)
  const g = approved.version.graph
  if (action === 'EXTRACT_AUTH') assert.equal(g.nodes.at(-1).componentType, 'AUTH_SERVICE')
  if (action === 'ADD_CACHE') assert.equal(g.nodes.at(-1).technology, 'Redis')
  if (action === 'CIRCUIT_BREAKER') assert.ok(g.edges[2].circuitBreaker)
  if (action === 'REPLACE_BROKER') assert.equal(g.edges.filter((e) => e.protocol === 'Kafka').length, 2)
  if (action === 'RETRY_DLQ')
    assert.equal(g.edges.filter((e) => e.deadLetterQueue && e.retryPolicy.maxAttempts === 4).length, 2)
  if (action === 'REMOVE_DATABASE') assert.equal(review.impact.brokenDependencies.length, 2)
  await api(changes + '/accept', selection, 'POST', 409)
  console.log(
    'PASS approved',
    proposal.operations.map((op) => op.type),
  )
  if (action === 'REPLACE_BROKER' && process.env.DECISION_OUTPUT) {
    await writeFile(process.env.DECISION_OUTPUT, JSON.stringify(review, null, 2) + '\n')
  }
  if (action === 'ADD_CACHE')
    await writeFile(
      process.env.REVIEW_OUTPUT || 'demo-data/change-review.json',
      JSON.stringify(review, null, 2) + '\n',
    )
}
assert.ok(results.every(Boolean), 'Each request must resolve to its expected edit and target')

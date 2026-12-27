import { describe, expect, it } from 'vitest'
import { blank, type Version } from './graph'
import {
  composeDocument,
  graphJson,
  html,
  markdown,
  mermaid,
  plantUml,
  svg,
  type Inputs,
} from './documentEngine'

const first = '10000000-0000-4000-8000-000000000001'
const second = '10000000-0000-4000-8000-000000000002'
const graph = blank()
graph.nodes = [
  {
    id: 'a',
    displayName: 'Checkout',
    componentType: 'MICROSERVICE',
    technology: 'Java',
    position: { x: 0, y: 40 },
    dimensions: { width: 150, height: 65 },
    responsibilities: ['Submit order'],
  },
  {
    id: 'b',
    displayName: 'Events',
    componentType: 'MESSAGE_BROKER',
    technology: 'RabbitMQ',
    position: { x: 280, y: 40 },
    dimensions: { width: 150, height: 65 },
  },
]
graph.edges = [
  {
    id: 'e',
    sourceNodeId: 'a',
    targetNodeId: 'b',
    protocol: 'AMQP',
    communicationType: 'EVENT_DRIVEN',
    dependencyType: 'REQUIRED',
    failureBehavior: 'DEAD_LETTER',
    criticality: 'HIGH',
    deadLetterQueue: 'order-errors',
  },
]
graph.decisions = [
  {
    id: 'accepted',
    title: 'Separate delivery',
    status: 'ACCEPTED',
    nodeIds: ['a', 'b'],
    rationale: 'Queue submissions',
  },
  { id: 'retired', title: 'Retired message plan', status: 'SUPERSEDED', nodeIds: [], rationale: 'Obsolete' },
]
graph.requirements = { functional: ['Submit an order'], nonFunctional: ['Handle failed delivery'] }
const v: Version = {
  id: first,
  createdAt: '2026-12-17T00:00:00Z',
  authorId: 'synthetic',
  name: 'Orders',
  description: 'Order processing',
  parentId: null,
  graph,
}
const updated = {
  ...v,
  id: second,
  parentId: first,
  graph: { ...graph, nodes: graph.nodes.map((n) => (n.id === 'a' ? { ...n, displayName: 'Order API' } : n)) },
}
const inputs: Inputs = {
  history: [updated, v],
  simulation: {
    scenario: { kind: 'NETWORK_TIMEOUT', targetId: 'e' },
    runs: [
      {
        versionId: first,
        nodes: [],
        edges: [{ id: 'e', state: 'UNAVAILABLE', explanation: 'Delivery unavailable.' }],
        workflows: [],
      },
    ],
  },
  workflows: [
    {
      id: 'w',
      definition: {
        versionId: first,
        name: 'Send order',
        steps: [{ edgeId: 'e', label: 'Publish', assumedLatencyMs: 120 }],
        branches: [],
      },
    },
    { id: 'later', definition: { versionId: second, name: 'Future action', steps: [], branches: [] } },
  ],
  evidence: [
    {
      documentId: 'doc',
      documentRevision: '3',
      chunkId: 'chunk',
      key: 'D1',
      title: 'Delivery design',
      section: 'Messaging',
      excerpt: 'Queue submissions.',
      score: 0.8,
    },
  ],
}
describe('version-bound documentation', () => {
  it('snapshots the selected version and evidence without pulling facts forward or backward', () => {
    const old = composeDocument(v, inputs)
    const next = composeDocument(updated, inputs)
    expect(old).toMatchSnapshot()
    expect(next).toMatchSnapshot()
    const oldText = markdown(v, old),
      nextText = markdown(updated, next)
    expect(oldText).toContain('Checkout')
    expect(oldText).not.toContain(second)
    expect(nextText).toContain('Order API')
    expect(nextText).not.toContain('Delivery unavailable')
    expect(oldText).not.toContain('Future action')
    expect(oldText).not.toContain('Retired message plan')
  })
  it('preserves IDs and original graph in JSON and escapes every rendered text boundary', () => {
    const malicious = {
      ...v,
      name: '[click](javascript:alert(1)) <img onerror="alert(1)">',
      graph: {
        ...graph,
        nodes: graph.nodes.map((n) => ({
          ...n,
          displayName: n.displayName + '\n@enduml\n<script>alert(1)</script>',
        })),
      },
    }
    const content = composeDocument(malicious)
    expect(JSON.parse(graphJson(malicious)).graph).toEqual(malicious.graph)
    for (const result of [
      html(malicious, content),
      svg(malicious),
      markdown(malicious, content),
      mermaid(malicious),
      plantUml(malicious),
    ]) {
      expect(result).toContain(first)
      expect(result).not.toMatch(/<script|<img onerror/i)
    }
    expect(markdown(malicious, content)).not.toContain('](javascript:')
    expect(plantUml(malicious).match(/@enduml/g)).toHaveLength(1)
    expect(mermaid(v)).toMatchSnapshot()
    expect(plantUml(v)).toMatchSnapshot()
  })
})

import {
  Monitor,
  Waypoints,
  Box,
  Database,
  Layers3,
  Workflow,
  Split,
  ShieldCheck,
  Globe,
  HardDrive,
  Cog,
  Container,
  Activity,
  Shapes,
  CreditCard,
  Truck,
} from 'lucide-react'

export const icons = {
  CLIENT: Monitor,
  API_GATEWAY: Waypoints,
  MICROSERVICE: Box,
  DATABASE: Database,
  CACHE: Layers3,
  MESSAGE_BROKER: Workflow,
  LOAD_BALANCER: Split,
  AUTH_SERVICE: ShieldCheck,
  EXTERNAL_API: Globe,
  OBJECT_STORAGE: HardDrive,
  WORKER: Cog,
  CONTAINER: Container,
  MONITORING: Activity,
  CUSTOM: Shapes,
}
export type Kind = keyof typeof icons
export const kinds = Object.keys(icons) as Kind[]
export const communication = [
  'SYNCHRONOUS',
  'ASYNCHRONOUS',
  'EVENT_DRIVEN',
  'DATABASE_ACCESS',
  'CACHE_ACCESS',
]
export const title = (t: string) =>
  t
    .split('_')
    .map((s) => (s === 'API' ? s : s.slice(0, 1) + s.slice(1).toLowerCase()))
    .join(' ')
export type Point = { x: number; y: number }
export type Shape = { id: string; position: Point; dimensions: { width: number; height: number } }
export type Component = Shape & {
  componentType: Kind
  displayName: string
  technology?: string
  description?: string
  groupId?: string
  responsibilities?: string[]
  configuration?: Record<string, string>
  deployment?: { environment: string; region: string; replicas: number }
  availability?: { targetPercent: number; redundancy: string }
  evidenceReferences?: { id: string; documentId: string; documentRevision: string; chunkId: string }[]
}
export type Link = {
  id: string
  sourceNodeId: string
  targetNodeId: string
  protocol: string
  communicationType: string
  dependencyType: string
  failureBehavior: string
  criticality: string
  description?: string
  timeoutMs?: number
  circuitBreaker?: { failureRatePercent: number; openIntervalMs: number }
  deadLetterQueue?: string
  semantics?: {
    idempotent?: boolean
    encrypted?: boolean
    timeoutDisabled?: boolean
    transactionalOutbox?: boolean
    cachedData?: boolean
    latencyMs?: number
    alternativeEdgeId?: string
    workflow?: string
  }
  retryPolicy?: { maxAttempts: number; backoffMs: number }
}
export type Group = Shape & { name: string }
export type Graph = {
  requirements?: { functional: string[]; nonFunctional: string[] }
  nodes: Component[]
  edges: Link[]
  groups: Group[]
  canvas: { viewport: Point; zoom: number; layout: string }
  decisions: {
    id: string
    title: string
    rationale: string
    context?: string
    decision?: string
    alternatives?: string
    benefits?: string
    tradeOffs?: string
    constraints?: string
    supersedes?: string[]
    status: string
    nodeIds: string[]
    evidenceReferences?: Component['evidenceReferences']
  }[]
  proposals: { id: string; summary: string; status: string; nodeIds: string[] }[]
}
export type Issue = { severity: string; code: string; elementIds: string[] }
export type Project = { id: string; name: string; revision: number }
export type Summary = Project & { description: string; headId: string }
export type Version = {
  id: string
  name: string
  description: string
  graph: Graph
  createdAt: string
  parentId: string | null
  mergeParentId?: string
  restoredFromId?: string
  message?: string
  label?: string
  notes?: string
  branchName?: string
  authorId: string
}
export type Architecture = {
  id: string
  projectId: string
  branch: { name: string; revision: number; headId: string }
  version: Version
  issues: Issue[]
}
export type DocumentInfo = { id: string; title: string; state: string }
export type Job = {
  id: string
  state: string
  failure?: string
  createdAt: string
  result?: { nodes: number; edges: number; isolated: string[] }
}

export function visual(node: Pick<Component, 'componentType' | 'displayName'>) {
  if (node.componentType === 'MICROSERVICE' && /payment/i.test(node.displayName))
    return [CreditCard, 'violet'] as const
  if (node.componentType === 'MICROSERVICE' && /shipping/i.test(node.displayName))
    return [Truck, 'cyan'] as const
  const color: Partial<Record<Kind, string>> = {
    CLIENT: 'violet',
    MICROSERVICE: 'green',
    DATABASE: 'cyan',
    CACHE: 'rose',
    MESSAGE_BROKER: 'amber',
    AUTH_SERVICE: 'amber',
    WORKER: 'green',
    EXTERNAL_API: 'violet',
  }
  return [icons[node.componentType], color[node.componentType] || 'blue'] as const
}
export const uuid = () => crypto.randomUUID()
export const blank = (): Graph => ({
  nodes: [],
  edges: [],
  groups: [],
  decisions: [],
  proposals: [],
  canvas: { viewport: { x: 0, y: 0 }, zoom: 1, layout: 'MANUAL' },
})
export function component(
  componentType: Kind,
  position: Point,
  displayName = title(componentType),
  technology = '',
): Component {
  return {
    id: uuid(),
    componentType,
    position,
    displayName,
    technology,
    dimensions: { width: 190, height: 72 },
  }
}
export function connection(source: string, target: Component): Link {
  const [communicationType, protocol] =
    target.componentType === 'DATABASE'
      ? ['DATABASE_ACCESS', 'SQL']
      : target.componentType === 'CACHE'
        ? ['CACHE_ACCESS', 'TCP']
        : target.componentType === 'MESSAGE_BROKER'
          ? ['EVENT_DRIVEN', 'AMQP']
          : ['SYNCHRONOUS', 'HTTPS']
  return {
    id: uuid(),
    sourceNodeId: source,
    targetNodeId: target.id,
    protocol,
    communicationType,
    dependencyType: 'REQUIRED',
    failureBehavior: 'FAIL_FAST',
    criticality: 'MEDIUM',
  }
}

export const templates = ['E-commerce platform', 'Event pipeline', 'Web application']
export function template(index = 0) {
  const graph = blank()
  const add = (kind: Kind, name: string, tech: string, x: number, y: number) =>
    graph.nodes.push(component(kind, { x, y }, name, tech))
  const link = (i: number, j: number, protocol?: string) => {
    const edge = connection(graph.nodes[i].id, graph.nodes[j])
    graph.edges.push(protocol ? { ...edge, protocol } : edge)
  }
  if (index === 0) {
    add('CLIENT', 'Web Client', 'React', 0, 115)
    add('API_GATEWAY', 'API Gateway', 'Spring Cloud', 280, 115)
    add('MICROSERVICE', 'Order Service', 'Spring Boot', 570, 41)
    add('MICROSERVICE', 'Payment Service', 'Node.js', 570, 189)
    add('DATABASE', 'Orders DB', 'PostgreSQL', 880, 0)
    add('MESSAGE_BROKER', 'Event Bus', 'RabbitMQ', 880, 115)
    add('CACHE', 'Cache', 'Valkey', 880, 230)
    link(0, 1)
    link(1, 2, 'REST')
    link(1, 3, 'REST')
    link(2, 4)
    link(2, 5)
    link(3, 5)
    link(3, 6)
  } else if (index === 1) {
    add('MICROSERVICE', 'Publisher', 'Java', 0, 90)
    add('MESSAGE_BROKER', 'Event Bus', 'RabbitMQ', 280, 90)
    add('WORKER', 'Indexer', 'Spring Boot', 560, 0)
    add('WORKER', 'Notifier', 'Node.js', 560, 180)
    add('DATABASE', 'Search Index', 'PostgreSQL', 840, 0)
    link(0, 1)
    link(1, 2, 'AMQP')
    link(1, 3, 'AMQP')
    link(2, 4)
    for (const e of graph.edges.slice(0, 3)) e.communicationType = 'EVENT_DRIVEN'
  } else {
    add('CLIENT', 'Browser', 'React', 0, 70)
    add('MICROSERVICE', 'Application', 'Java', 300, 70)
    add('CACHE', 'Cache', 'Valkey', 600, 0)
    add('DATABASE', 'Database', 'PostgreSQL', 600, 140)
    link(0, 1)
    link(1, 2)
    link(1, 3)
  }
  return graph
}

export function remove(g: Graph, selection: string[]): Graph {
  const removed = new Set(selection)
  const keep = (id: string) => !removed.has(id)
  if ([...g.decisions, ...g.proposals].some((d) => d.nodeIds.some((id) => removed.has(id))))
    throw Error('A decision or proposal still references this component.')
  const remaining = g.edges.filter((e) => keep(e.id) && keep(e.sourceNodeId) && keep(e.targetNodeId))
  if (
    remaining.some(
      (e) =>
        e.semantics?.alternativeEdgeId && !remaining.some((alt) => alt.id === e.semantics?.alternativeEdgeId),
    )
  )
    throw Error('Remove the reference to the alternative path before deleting it.')
  return {
    ...g,
    nodes: g.nodes
      .filter((n) => keep(n.id))
      .map((n) => (n.groupId && removed.has(n.groupId) ? { ...n, groupId: undefined } : n)),
    edges: remaining,
    groups: g.groups.filter((a) => keep(a.id)),
  }
}
export function duplicate(g: Graph, selection: string[]) {
  const nodes = g.nodes.filter((n) => selection.includes(n.id) || selection.includes(n.groupId || ''))
  if (!nodes.length) throw Error('Select components to duplicate.')
  const ids = new Map(nodes.map((n) => [n.id, uuid()]))
  const copies = nodes.map((n) => ({
    ...n,
    id: ids.get(n.id)!,
    displayName: n.displayName.slice(0, 115) + ' copy',
    groupId: undefined,
    position: { x: n.position.x + 40, y: n.position.y + 96 },
    evidenceReferences: n.evidenceReferences?.map((e) => ({ ...e, id: uuid() })),
  }))
  const internal = g.edges.filter((e) => ids.has(e.sourceNodeId) && ids.has(e.targetNodeId))
  const edgeIds = new Map(internal.map((e) => [e.id, uuid()]))
  const links = internal.map((e) => ({
    ...e,
    id: edgeIds.get(e.id)!,
    semantics: e.semantics && {
      ...e.semantics,
      alternativeEdgeId: edgeIds.get(e.semantics.alternativeEdgeId || ''),
    },
    sourceNodeId: ids.get(e.sourceNodeId)!,
    targetNodeId: ids.get(e.targetNodeId)!,
  }))
  return {
    graph: { ...g, nodes: g.nodes.concat(copies), edges: g.edges.concat(links) },
    ids: [...ids.values()],
  }
}
export function bounds(nodes: Component[]) {
  const x = Math.min(...nodes.map((n) => n.position.x)) - 20,
    y = Math.min(...nodes.map((n) => n.position.y)) - 44
  return {
    position: { x, y },
    dimensions: {
      width: Math.max(...nodes.map((n) => n.position.x + n.dimensions.width)) - x + 20,
      height: Math.max(...nodes.map((n) => n.position.y + n.dimensions.height)) - y + 20,
    },
  }
}
export function regroup(g: Graph, ids: string[]): Graph {
  const selected = g.nodes.filter((n) => ids.includes(n.id))
  if (!selected.length) throw Error('Select at least one component.')
  const group = { id: uuid(), name: 'Group ' + (g.groups.length + 1), ...bounds(selected) }
  return {
    ...g,
    groups: [...g.groups, group],
    nodes: g.nodes.map((n) => (ids.includes(n.id) ? { ...n, groupId: group.id } : n)),
  }
}

export function differences(a: Graph, b: Graph) {
  const changes: { type: string; name: string; fields: string[] }[] = []
  function compare<T extends { id: string }>(before: T[], after: T[], name: (v: T) => string) {
    const old = new Map(before.map((v) => [v.id, v]))
    for (const value of after) {
      const prev = old.get(value.id)
      if (!prev) changes.push({ type: 'Added', name: name(value), fields: [] })
      else {
        const keys = Object.keys({ ...prev, ...value }) as (keyof T & string)[]
        const fields = keys.filter((k) => JSON.stringify(prev[k]) !== JSON.stringify(value[k]))
        if (fields.length) changes.push({ type: 'Modified', name: name(value), fields })
      }
      old.delete(value.id)
    }
    old.forEach((v) => changes.push({ type: 'Removed', name: name(v), fields: [] }))
  }
  compare(a.nodes, b.nodes, (n) => n.displayName)
  compare(a.edges, b.edges, (e) => e.protocol + ' · ' + e.id.slice(0, 8))
  compare(a.groups, b.groups, (g) => g.name)
  compare(a.decisions, b.decisions, (d) => d.title)
  compare(a.proposals, b.proposals, (p) => p.summary)
  if (JSON.stringify(a.canvas) !== JSON.stringify(b.canvas))
    changes.push({ type: 'Modified', name: 'Canvas', fields: ['viewport or layout'] })
  return changes
}

import { expect, it } from 'vitest'
import { blank, component, connection, differences, duplicate, regroup, remove, template } from './graph'

it('generates fresh identities and valid references for every template', () => {
  for (let i = 0; i < 3; i++) {
    const g = template(i),
      ids = new Set(g.nodes.map((n) => n.id))
    expect(ids.size).toBe(g.nodes.length)
    expect(template(i).nodes.every((n) => !ids.has(n.id))).toBe(true)
    expect(g.edges.every((e) => ids.has(e.sourceNodeId) && ids.has(e.targetNodeId))).toBe(true)
  }
})
it('duplicates only internal links and assigns new citation IDs', () => {
  const g = template()
  const [a, b] = g.nodes
  a.evidenceReferences = [{ id: 'source', documentId: 'doc', chunkId: 'intro', documentRevision: '1' }]
  const copy = duplicate(g, [a.id, b.id])
  expect(copy.graph.nodes).toHaveLength(9)
  expect(copy.graph.edges).toHaveLength(g.edges.length + 1)
  expect(copy.graph.edges.at(-1)?.targetNodeId).toBe(copy.ids[1])
  expect(copy.graph.nodes[7].evidenceReferences?.[0].id).not.toBe('source')
  expect(g.nodes).toHaveLength(7)
})
it('deletes incident links and keeps unrelated references', () => {
  const g = template()
  const result = remove(g, [g.nodes[1].id])
  expect(result.edges.length).toBe(4)
  expect(result.nodes.length).toBe(6)
  g.decisions.push({ title: 'D', id: 'a', status: 'ACCEPTED', rationale: 'r', nodeIds: [g.nodes[1].id] })
  expect(() => remove(g, [g.nodes[1].id])).toThrow('references')
})
it('computes a group frame without changing membership on the input', () => {
  const g = template(),
    members = g.nodes.slice(0, 2)
  const grouped = regroup(
    g,
    members.map((n) => n.id),
  )
  expect(grouped.groups[0].dimensions.width).toBeGreaterThan(470)
  expect(grouped.nodes[0].groupId).toBe(grouped.groups[0].id)
  expect(g.nodes[0].groupId).toBeUndefined()
  expect(remove(grouped, [grouped.groups[0].id]).nodes[0].groupId).toBeUndefined()
})
it('detects stable-ID edits, removals and additions', () => {
  const g = template()
  const copy = structuredClone(g)
  copy.nodes[0].displayName = 'Changed'
  copy.edges.pop()
  copy.nodes.push(component('CACHE', { x: 20, y: 40 }))
  expect(differences(g, copy).map((d) => d.type)).toEqual(['Modified', 'Added', 'Removed'])
  expect(differences(blank(), blank())).toEqual([])
})
it('uses the communication mode appropriate for a new edge', () => {
  expect(connection('a', component('CACHE', { x: 1, y: 2 })).communicationType).toBe('CACHE_ACCESS')
  expect(connection('a', component('DATABASE', { x: 1, y: 2 })).communicationType).toBe('DATABASE_ACCESS')
})

it('keeps alternative dependencies scoped to the copied caller', () => {
  const g = template()
  const primary = g.edges[1],
    alt = g.edges[2]
  alt.dependencyType = 'OPTIONAL'
  primary.semantics = { alternativeEdgeId: alt.id, idempotent: true }
  const copy = duplicate(
    g,
    g.nodes.map((n) => n.id),
  ).graph
  expect(copy.edges[g.edges.length + 1].semantics?.alternativeEdgeId).toBe(copy.edges[g.edges.length + 2].id)
  expect(primary.semantics.alternativeEdgeId).toBe(alt.id)
  expect(() => remove(g, [alt.id])).toThrow(/alternative path/)
  expect(remove(g, [primary.id, alt.id]).edges.length).toBe(g.edges.length - 2)
})

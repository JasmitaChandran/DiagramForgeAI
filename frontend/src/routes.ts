import type { Graph, Link } from './graph'

// A route is a suggestion only. Keep edge IDs so parallel connections retain their protocols.
export function reachable(graph: Graph, start: string) {
  const paths = new Map<string, Link[]>([[start, []]])
  const outgoing = new Map<string, Link[]>()
  for (const link of graph.edges) {
    const list = outgoing.get(link.sourceNodeId) || []
    list.push(link)
    outgoing.set(link.sourceNodeId, list)
  }
  for (const [id, path] of paths) {
    if (path.length === 40) continue
    for (const edge of outgoing.get(id) || []) {
      if (!paths.has(edge.targetNodeId)) paths.set(edge.targetNodeId, [...path, edge])
    }
  }
  paths.delete(start)
  return paths
}

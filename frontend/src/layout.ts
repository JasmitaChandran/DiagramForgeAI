import ELK from 'elkjs/lib/elk-api'
import workerUrl from 'elkjs/lib/elk-worker.min.js?url'
import { bounds, type Graph } from './graph'

export async function arrange(g: Graph): Promise<Graph> {
  const elk = new ELK({ workerUrl })
  try {
    const result = await elk.layout({
      id: 'canvas',
      layoutOptions: {
        'elk.algorithm': 'layered',
        'elk.direction': 'RIGHT',
        'elk.spacing.nodeNode': '86',
        'elk.layered.spacing.nodeNodeBetweenLayers': '132',
      },
      children: g.nodes.map((n) => ({ id: n.id, ...n.dimensions })),
      edges: g.edges.map((e) => ({ id: e.id, sources: [e.sourceNodeId], targets: [e.targetNodeId] })),
    })
    const nodes = g.nodes.map((n) => {
      const item = result.children!.find((a) => a.id === n.id)!
      return { ...n, position: { x: item.x!, y: item.y! } }
    })
    const groups = g.groups.map((group) => {
      const members = nodes.filter((n) => n.groupId === group.id)
      return members.length ? { ...group, ...bounds(members) } : group
    })
    return { ...g, nodes, groups, canvas: { ...g.canvas, layout: 'LEFT_TO_RIGHT' } }
  } finally {
    elk.terminateWorker()
  }
}

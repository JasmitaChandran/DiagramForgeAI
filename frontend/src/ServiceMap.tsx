import { Glyph, Status } from './badges'
import { useQuery } from '@tanstack/react-query'
import {
  Background, Controls, Handle, MarkerType, Position, ReactFlow, type Node, type NodeProps,
} from '@xyflow/react'
import ELK from 'elkjs/lib/elk-api'
import workerUrl from 'elkjs/lib/elk-worker.min.js?url'
import { services, useSelection, type Service, type Probe, type State, type Id } from './services'

const width = 242
const height = 115
const routes = services.slice(1).map(({ id }) => ({
  id: 'to-' + id, source: 'gateway', target: id,
  type: 'smoothstep', pathOptions: { borderRadius: 20 },
}))

async function layout() {
  const elk = new ELK({ workerUrl })
  try {
    const result = await elk.layout({
      id: 'platform',
      layoutOptions: {
        'elk.algorithm': 'layered',
        'elk.direction': 'RIGHT',
        'elk.layered.nodePlacement.strategy': 'NETWORK_SIMPLEX',
        'elk.spacing.nodeNode': '46',
        'elk.layered.spacing.nodeNodeBetweenLayers': '172',
        'elk.layered.considerModelOrder.strategy': 'NODES_AND_EDGES',
      },
      children: services.map(({ id }) => ({ id, width, height })),
      edges: routes.map(({ id, source, target }) => ({ id, sources: [source], targets: [target] })),
    })
    return result.children!.map(({ x, y, id }) => ({ id, position: { x: x!, y: y! } }))
  } finally {
    elk.terminateWorker()
  }
}

type Card = Node<{ service: Service; state: State }, 'service'>

function ServiceCard({ data }: NodeProps<Card>) {
  const { service, state } = data
  const { id, select } = useSelection()
  const gateway = service.id === 'gateway'
  return (
    <>
      <Handle type={gateway ? 'source' : 'target'} position={gateway ? Position.Right : Position.Left} />
      <button className="service-card" aria-pressed={id === service.id} onClick={() => select(service.id)}>
        <div className="flex items-center gap-3">
          <Glyph service={service} />
          <strong>{service.title}</strong>
        </div>
        <div className="flex items-center justify-between">
          <Status state={state} />
          <code>:{service.port}</code>
        </div>
      </button>
    </>
  )
}

const nodeTypes = { service: ServiceCard }
const fitOptions = { padding: '5%', maxZoom: 1.18 } as const

export default function ServiceMap({ probes }: { probes: Record<Id, Probe> }) {
  const selected = useSelection(state => state.id)
  const { data, isError } = useQuery({
    queryKey: ['layout'], queryFn: layout, staleTime: Infinity, retry: false,
  })
  if (!data) return <div className="m-auto p-6">{isError ? 'Layout unavailable. Open Endpoints for the service list.' : 'Arranging services…'}</div>
  const nodes = services.map(service => ({
    id: service.id, type: 'service' as const, width, height,
    position: data.find(node => node.id === service.id)!.position,
    data: { service, state: probes[service.id].state },
  }))
  const edges = routes.map(route => {
    const active = selected === route.target || selected === 'gateway'
    const color = active ? '#df7548' : '#bfc4cc'
    return { ...route, style: { stroke: color, strokeWidth: 1.8 },
      markerEnd: { type: MarkerType.ArrowClosed, color, width: 15, height: 15 } }
  })
  return (
    <ReactFlow nodes={nodes} edges={edges} nodeTypes={nodeTypes}
      nodesDraggable={false} nodesConnectable={false} elementsSelectable={false}
      nodesFocusable={false} edgesFocusable={false} deleteKeyCode={null}
      minZoom={0.3} maxZoom={1.6} fitView fitViewOptions={fitOptions}>
      <Background gap={20} size={1.1} color="#d5d9e0" />
      <Controls showInteractive={false} orientation="horizontal" fitViewOptions={fitOptions} />
    </ReactFlow>
  )
}

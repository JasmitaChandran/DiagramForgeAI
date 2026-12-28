import { useEffect, useRef, useState, type Dispatch, type SetStateAction } from 'react'
import {
  Background,
  Handle,
  MarkerType,
  MiniMap,
  Panel,
  Position,
  ReactFlow,
  useReactFlow,
  useViewport,
  type Node,
  type NodeProps,
  type Edge,
  type Viewport,
} from '@xyflow/react'
import { Minus, Plus, Scan, RotateCcw } from 'lucide-react'
import {
  connection,
  kinds,
  title,
  visual,
  type Graph,
  type Kind,
  type Point,
  type Component,
  type Group,
} from './graph'
import { IconButton } from './common'
import { componentTips } from './Tooltips'
import { useApp } from './state'

type Tile = Node<{ node: Component; vertical?: boolean }, 'component'>
type Frame = Node<{ group: Group }, 'frame'>
type Item = Tile | Frame

export function Glyph({ node }: { node: Pick<Component, 'componentType' | 'displayName'> }) {
  const [Icon, color] = visual(node)
  return (
    <span className={'glyph-box ' + color} data-tip={componentTips[node.componentType]}>
      <Icon />
    </span>
  )
}
function ComponentTile({ data: { node, vertical }, isConnectable }: NodeProps<Tile>) {
  const [, color] = visual(node)
  return (
    <div className={'tile ' + color}>
      <Handle
        type="target"
        position={vertical ? Position.Top : Position.Left}
        isConnectable={isConnectable}
      />
      <Glyph node={node} />
      <div className="truncate">
        <strong>{node.displayName || 'Untitled'}</strong>
        <span>{node.technology || title(node.componentType)}</span>
      </div>
      <Handle
        type="source"
        position={vertical ? Position.Bottom : Position.Right}
        isConnectable={isConnectable}
      />
    </div>
  )
}
function GroupTile({ data }: NodeProps<Frame>) {
  return <div className="group-node">{data.group.name}</div>
}
const types = { component: ComponentTile, frame: GroupTile }
const fit = { padding: '6%', maxZoom: 1.12 } as const
function Zoom({ reset }: { reset?: () => void }) {
  const flow = useReactFlow(),
    { zoom } = useViewport()
  return (
    <Panel position="bottom-left" className="zoombar row">
      <IconButton label="Zoom out" onClick={() => flow.zoomOut()}>
        <Minus />
      </IconButton>
      <button data-tip="Reset zoom to 100%." onClick={() => flow.zoomTo(1)}>
        {Math.round(zoom * 100)}%
      </button>
      <IconButton label="Zoom in" onClick={() => flow.zoomIn()}>
        <Plus />
      </IconButton>
      <i />
      <IconButton label="Fit view" onClick={() => flow.fitView(fit)}>
        <Scan />
      </IconButton>
      {reset && (
        <IconButton
          label="Reset preview"
          onClick={() => {
            reset()
            requestAnimationFrame(() => flow.fitView(fit))
          }}
        >
          <RotateCcw />
        </IconButton>
      )}
    </Panel>
  )
}

type BoardProps = {
  graph: Graph
  change: (graph: Graph) => void
  selection: string[]
  select: Dispatch<SetStateAction<string[]>>
  reset?: () => void
  add?: (kind: Kind, point: Point) => void
  view?: (v: Viewport) => void
  disabled?: boolean
  vertical?: boolean
  highlights?: Record<string, string>
  animatedEdge?: string
}
export function Board({
  graph: g,
  change,
  selection,
  select,
  reset,
  add,
  view,
  disabled,
  vertical,
  highlights,
  animatedEdge,
}: BoardProps) {
  const preview = !!reset
  const [drag, setDrag] = useState<Record<string, Point>>({})
  const flow = useReactFlow()
  const snap = useApp((s) => s.snap),
    map = useApp((s) => s.minimap),
    dark = useApp((s) => s.dark)
  const box = useRef<HTMLDivElement>(null)
  const restore =
    !highlights && !preview && (g.canvas.zoom !== 1 || g.canvas.viewport.x !== 0 || g.canvas.viewport.y !== 0)
  useEffect(() => {
    if (!box.current || !preview) return
    const observer = new ResizeObserver(() => {
      void flow.fitView(fit)
    })
    observer.observe(box.current)
    return () => observer.disconnect()
  }, [flow, preview])

  const nodes: Item[] = [
    ...g.groups.map(
      (group): Frame => ({
        id: group.id,
        type: 'frame',
        data: { group },
        ariaLabel: group.name,
        position: drag[group.id] || group.position,
        ...group.dimensions,
        selected: selection.includes(group.id),
        zIndex: -1,
      }),
    ),
    ...g.nodes.map(
      (node): Tile => ({
        id: node.id,
        type: 'component',
        className: highlights?.[node.id],
        data: { node, vertical },
        ariaLabel: node.displayName,
        position: drag[node.id] || node.position,
        ...node.dimensions,
        selected: selection.includes(node.id),
      }),
    ),
  ]
  const edges: Edge[] = g.edges.map((e, i) => {
    const active =
      selection.includes(e.id) || selection.includes(e.sourceNodeId) || selection.includes(e.targetNodeId)
    const tone = highlights?.[e.id]
    const color =
      tone === 'UNAVAILABLE'
        ? dark
          ? '#ff9b9b'
          : '#c03647'
        : tone === 'DEGRADED'
          ? dark
            ? '#ffbd55'
            : '#b5690a'
          : tone === 'UNKNOWN'
            ? dark
              ? '#c2b0ff'
              : '#7755c4'
            : tone === 'OPERATIONAL'
              ? dark
                ? '#55d7ad'
                : '#168464'
              : tone === 'added'
                ? '#139669'
                : tone === 'removed'
                  ? '#da454c'
                  : tone === 'modified'
                    ? '#d3850b'
                    : tone === 'flow-active' || active
                      ? dark
                        ? '#96afff'
                        : '#325eff'
                      : dark
                        ? '#8095c2'
                        : '#8396b7'
    return {
      id: e.id,
      className: tone,
      animated: animatedEdge === e.id,
      source: e.sourceNodeId,
      target: e.targetNodeId,
      selected: selection.includes(e.id),
      type: 'smoothstep',
      pathOptions: { borderRadius: 16 },
      style: {
        stroke: color,
        strokeWidth: tone === 'OPERATIONAL' ? 1.8 : tone ? 3.6 : active ? 2.4 : 1.7,
        strokeDasharray: ['EVENT_DRIVEN', 'ASYNCHRONOUS'].includes(e.communicationType) ? '5,4' : undefined,
      },
      markerEnd: { type: MarkerType.ArrowClosed, color, width: 14, height: 14 },
      label: !preview || i === 0 || active ? e.protocol : undefined,
      labelStyle: { fontSize: 11, fontWeight: 500, fill: dark ? '#cddaff' : '#556786' },
      labelBgStyle: { fill: dark ? '#172032' : '#f8faff' },
      labelBgPadding: [5, 3],
      labelBgBorderRadius: 4,
    }
  })
  function syncSelection(items: (Item | Edge)[], other: string[]) {
    select((prev) => {
      const next = prev
        .filter((id) => other.includes(id))
        .concat(items.filter((n) => n.selected).map((n) => n.id))
      return next.length === prev.length && next.every((id) => prev.includes(id)) ? prev : next
    })
  }
  return (
    <div
      className="board"
      ref={box}
      onDragOver={(e) => {
        e.preventDefault()
        e.dataTransfer.dropEffect = 'copy'
      }}
      onDrop={(e) => {
        e.preventDefault()
        const kind = e.dataTransfer.getData('application/diagramforge') as Kind
        if (kinds.includes(kind)) add?.(kind, flow.screenToFlowPosition({ x: e.clientX, y: e.clientY }))
      }}
    >
      <ReactFlow<Item, Edge>
        nodes={nodes}
        edges={edges}
        nodeTypes={types}
        forceColorMode={dark ? 'dark' : 'light'}
        minZoom={0.05}
        maxZoom={4}
        defaultViewport={{ ...g.canvas.viewport, zoom: g.canvas.zoom }}
        fitView={!restore}
        fitViewOptions={fit}
        deleteKeyCode={null}
        multiSelectionKeyCode={['Meta', 'Control']}
        selectionKeyCode="Shift"
        snapToGrid={snap && !preview}
        snapGrid={[16, 16]}
        nodesDraggable={!disabled}
        nodesConnectable={!preview && !disabled}
        onMoveEnd={(ev, v) => {
          if (ev) view?.(v)
        }}
        onConnect={(c) => {
          const target = g.nodes.find((n) => n.id === c.target)
          if (target && c.source) {
            const e = connection(c.source, target)
            change({ ...g, edges: [...g.edges, e] })
            select([e.id])
          }
        }}
        onNodeClick={(event, n) => {
          if (!event.metaKey && !event.ctrlKey && !event.shiftKey) select([n.id])
        }}
        onNodesChange={(changes) => {
          const updated = changes.applyTo(nodes)
          if ([...changes].some((c) => c.type === 'select'))
            syncSelection(
              updated,
              edges.map((e) => e.id),
            )
          if (![...changes].some((c) => c.type === 'position')) return
          const positions: Record<string, Point> = {}
          for (const item of updated) {
            const before = item.type === 'frame' ? item.data.group : item.data.node
            if (item.position.x !== before.position.x || item.position.y !== before.position.y)
              positions[item.id] = item.position
          }
          for (const n of g.nodes) {
            const group = n.groupId && g.groups.find((a) => a.id === n.groupId)
            if (group && positions[group.id] && !selection.includes(n.id)) {
              positions[n.id] = {
                x: n.position.x + positions[group.id].x - group.position.x,
                y: n.position.y + positions[group.id].y - group.position.y,
              }
            }
          }
          if (updated.some((n) => n.dragging)) setDrag(positions)
          else if (Object.keys(positions).length || Object.keys(drag).length) {
            setDrag({})
            if (Object.keys(positions).length) {
              const move = <T extends Component | Group>(n: T) =>
                positions[n.id] ? { ...n, position: positions[n.id] } : n
              change({ ...g, nodes: g.nodes.map(move), groups: g.groups.map(move) })
            }
          }
        }}
        onEdgesChange={(changes) =>
          syncSelection(
            changes.applyTo(edges),
            nodes.map((n) => n.id),
          )
        }
      >
        <Background gap={20} size={1.15} color={dark ? '#35445e' : '#ced8eb'} />
        <Zoom reset={reset} />
        {!preview && !disabled && map && (
          <MiniMap
            width={148}
            height={100}
            className="minimap"
            pannable
            zoomable
            nodeColor="#839afa"
            maskColor="rgba(130,148,185,0.18)"
          />
        )}
      </ReactFlow>
    </div>
  )
}

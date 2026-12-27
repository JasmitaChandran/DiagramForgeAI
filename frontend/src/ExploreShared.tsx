import { useQuery } from '@tanstack/react-query'
import { ReactFlowProvider } from '@xyflow/react'
import { Board } from './Board'
import { api, pages } from './state'
import type { Architecture, Graph, Version } from './graph'
import { Failure } from './common'
import './editor.css'
import './exploration.css'

export function VersionPicker({
  model,
  path,
  value,
  change,
}: {
  model: Architecture
  path: string
  value: string
  change: (id: string) => void
}) {
  const timeline = useQuery({
    queryKey: [path + '/timeline', model.version.id],
    queryFn: () => pages<Pick<Version, 'id' | 'message' | 'branchName' | 'label'>>(path + '/timeline'),
  })
  const versions = timeline.data ?? [model.version]
  return (
    <label>
      Saved architecture version
      <select value={value} onChange={(e) => change(e.target.value)}>
        {versions.map((v) => (
          <option key={v.id} value={v.id}>
            {v.label || v.message || 'Saved version'} · {v.id.slice(0, 8)}
            {v.branchName ? ' · ' + v.branchName : ''}
          </option>
        ))}
      </select>
      {timeline.error && <Failure error={timeline.error} retry={timeline.refetch} />}
    </label>
  )
}
export function useVersion(model: Architecture, path: string, id: string) {
  return useQuery({
    queryKey: [path + '/versions/' + id],
    queryFn: () => api<Version>(path + '/versions/' + id),
    initialData: id === model.version.id ? model.version : undefined,
    staleTime: Infinity,
  })
}
export function Diagram({
  graph,
  label,
  highlights,
  active,
}: {
  graph: Graph
  label: string
  highlights?: Record<string, string>
  active?: string
}) {
  return (
    <section className="card explore-diagram">
      <h2>{label}</h2>
      <div className="explore-canvas" aria-label={label}>
        <ReactFlowProvider>
          <Board
            graph={graph}
            disabled
            selection={[]}
            select={() => {}}
            change={() => {}}
            highlights={highlights ?? {}}
            animatedEdge={active}
            vertical={graph.canvas.layout === 'TOP_TO_BOTTOM'}
          />
        </ReactFlowProvider>
      </div>
    </section>
  )
}

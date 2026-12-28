import { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { ReactFlowProvider, useReactFlow } from '@xyflow/react'
import { ArrowUpRight, BookOpenText, CircleAlert, Download, GitCompare, GitPullRequest,
  Layers3, MousePointer2, PencilLine, RotateCcw, Undo2, Trash2, RadioTower } from 'lucide-react'
import '@xyflow/react/dist/style.css'
import '../src/style.css'
import '../src/app.css'
import './portfolio.css'
import { Board, Glyph } from '../src/Board'
import { IconButton, Theme } from '../src/common'
import { Tooltips } from '../src/Tooltips'
import { downloadPng } from '../src/png'
import { component, differences, remove, title, type Graph, type Kind, type Point } from '../src/graph'
import { useApp } from '../src/state'
import notification from '../../demo-data/notification.json'
import orders from '../../demo-data/orders.json'
import rag from '../../demo-data/rag-pair.json'
import cache from '../../demo-data/change-review.json'
import kafka from '../../demo-data/decision-review.json'
import history from '../../demo-data/portfolio-versions.json'

const examples = [notification, orders]
const tabs = [
  { name: 'Canvas', icon: MousePointer2, title: 'Architecture playground' },
  { name: 'Evidence', icon: BookOpenText, title: 'Generation with and without RAG' },
  { name: 'Proposals', icon: GitPullRequest, title: 'Review a proposed change' },
  { name: 'Failures', icon: RadioTower, title: 'A broker replica goes offline' },
  { name: 'Versions', icon: GitCompare, title: 'Compare saved versions' },
]
const palette: Kind[] = ['MICROSERVICE', 'MESSAGE_BROKER', 'WORKER', 'DATABASE', 'CACHE']
const owner = location.hostname.match(/^([a-z0-9-]+)\.github\.io$/)?.[1]
const slug = location.pathname.split('/')[1] || location.hostname
const github = import.meta.env.VITE_GITHUB_URL || (owner ? 'https://github.com/' + owner + '/' + slug : '')
const repo = /^https:\/\/github\.com\/[A-Za-z0-9-]+\/[A-Za-z0-9_.-]+$/.test(github) ? github : ''
const modelLabel = 'Recorded AI response · Demonstration fixture'
const versions = history.versions.map(v => ({ ...v, graph: v.graph as Graph }))
const brokerId = history.simulation.scenario.targetId

function ReadOnly({ graph, tones }: { graph: Graph; tones?: Record<string, string> }) {
  const [ids, select] = useState<string[]>([])
  return <div className="diagram"><ReactFlowProvider>
    <Board graph={graph} disabled change={() => {}} selection={ids} select={select} highlights={tones || {}} />
  </ReactFlowProvider></div>
}

function download(graph: Graph, index: number) {
  const json = JSON.stringify({ ...examples[index], graph }, null, 2)
  const href = URL.createObjectURL(new Blob([json], { type: 'application/json' }))
  const link = document.createElement('a')
  link.href = href
  link.download = index ? 'orders.json' : 'notification.json'
  link.click()
  setTimeout(() => URL.revokeObjectURL(href), 1000)
}

function FitOnResize() {
  const flow = useReactFlow()
  useEffect(() => {
    const resize = () => requestAnimationFrame(() => flow.fitView({ padding: '6%', maxZoom: 1.12 }))
    window.addEventListener('resize', resize)
    return () => window.removeEventListener('resize', resize)
  }, [flow])
  return null
}

function Canvas() {
  const [index, choose] = useState(0)
  const original = examples[index].graph as Graph
  const [past, stack] = useState<Graph[]>([])
  const [ids, select] = useState<string[]>([])
  const [error, warn] = useState('')
  const graph = past.at(-1) || original
  const node = graph.nodes.find(n => ids.includes(n.id))
  const edit = (next: Graph) => {
    warn('')
    stack(items => [...items.slice(-49), next])
  }
  function add(kind: Kind, position?: Point) {
    if (graph.nodes.length >= 100) return warn('This example supports up to 100 components.')
    const item = component(kind, position || { x: index ? 90 : 340, y: (index ? 228 : 210) + past.length % 5 * 18 })
    edit({ ...graph, nodes: graph.nodes.concat(item) })
    select([item.id])
  }
  function reset() {
    stack([])
    select([])
    warn('')
  }
  function dropSelection() {
    try {
      edit(remove(graph, ids))
      select([])
    } catch (e) { warn((e as Error).message) }
  }
  return <div className="stage">
    <div className="drawing">
      <div className="tools">
        <Layers3 />
        <select aria-label="Example architecture" value={index} onChange={e => { choose(+e.target.value); reset() }}>
          <option value={0}>Notification delivery</option><option value={1}>Order processing</option>
        </select>
        <span className="tag">{graph.nodes.length} nodes · {graph.edges.length} links</span>
        <span className="spacer" />
        <IconButton label="Undo" disabled={!past.length} onClick={() => { stack(past.slice(0, -1)); select([]); warn('') }}><Undo2 /></IconButton>
        <IconButton label="Delete selection" disabled={!ids.length} onClick={dropSelection}><Trash2 /></IconButton>
        <IconButton label="Reset example" onClick={reset}><RotateCcw /></IconButton>
        <button className="btn small" aria-label="Download PNG" disabled={!graph.nodes.length}
          onClick={() => downloadPng(examples[index].name, graph, 'example').catch(() => warn('Could not export PNG.'))}>PNG</button>
        <button className="btn small primary" onClick={() => download(graph, index)}><Download /> JSON</button>
      </div>
      <div className="diagram">
        <ReactFlowProvider key={index}>
          <FitOnResize />
          <Board graph={graph} selection={ids} select={select} add={add} change={edit} highlights={{}} />
        </ReactFlowProvider>
      </div>
    </div>
    <aside className="shelf">
      <h2>Components</h2>
      <p>Drag onto the canvas or click to add. Connect the dots to link components.</p>
      <div className="parts">{palette.map(kind =>
        <button key={kind} draggable onDragStart={e => {
          e.dataTransfer.setData('application/diagramforge', kind)
          e.dataTransfer.effectAllowed = 'copy'
        }} onClick={() => add(kind)}>
          <Glyph node={{ componentType: kind, displayName: '' }} />{title(kind)}<span>+</span>
        </button>)}</div>
      <hr />
      {node ? <>
        <h2><PencilLine /> Inspector</h2>
        <label>Display name<input value={node.displayName} maxLength={110} onChange={e =>
          edit({ ...graph, nodes: graph.nodes.map(n => n === node ? { ...n, displayName: e.target.value } : n) })} /></label>
        <p>{node.responsibilities?.join(' · ') || node.description || title(node.componentType)}</p>
      </> : <><h2>Inspector</h2><p>Select a component to rename it or read its responsibilities.</p></>}
      {error && <p role="alert">{error}</p>}
      <small>Drafts stay in this tab. Download JSON before resetting, switching examples or reloading.</small>
    </aside>
  </div>
}

function Evidence() {
  return <>
    <p className="fixture">{modelLabel} · {rag.withDocs.model}</p>
    <blockquote>{rag.prompt}</blockquote>
    <div className="pair">{[rag.withDocs, rag.baseline].map((sample, i) => {
      const source = sample.context.sources[0]
      return <article key={i}>
        <h2>{i ? 'Without retrieval' : 'With hybrid retrieval'}</h2>
        <small>Model {sample.calls.reduce((t, call) => t + call.latencyMs, 0)} ms · {source ? 'Retrieval ' + sample.context.latencyMs + ' ms' : 'Retrieval disabled'}</small>
        <ReadOnly graph={sample.graph as Graph} />
        <p>{sample.summary}</p>
        {source ? <details open><summary>{source.key} · {source.filename} · revision {source.documentRevision}</summary>
          <blockquote>{source.excerpt}</blockquote>
          <p>The source specifies retry behavior. The choice of broker is a model recommendation.</p></details>
          : <p>This generation received no source excerpts.</p>}
      </article>
    })}</div>
  </>
}

function Proposals() {
  const [index, pick] = useState(0)
  const sample = [cache, kafka][index]
  const [after, toggle] = useState(true)
  const source = (after ? sample.after : sample.before) as Graph
  const changed = sample.proposal.operations.map(o => o.targetId)
  const tones = Object.fromEntries(changed.map(id => [id, index ? 'modified' : 'added']))
  // Use display coordinates only. The recorded proposal and IDs stay intact.
  const positions = [[0,115],[280,115],[560,115],[840,0],[1120,0],[840,228],[1120,228],[560,350]]
  const graph = { ...source, nodes: source.nodes.map((n,i) => ({
    ...n, position: {x:positions[i][0], y:positions[i][1]},
  })) }
  return <>
    <p className="fixture">{modelLabel} · {sample.proposal.plan.model}</p>
    <div className="tools">
      <select aria-label="Recorded proposal" value={index} onChange={e => pick(+e.target.value)}>
        {[cache,kafka].map((item,i) => <option key={i} value={i}>{item.proposal.plan.requestedChange}</option>)}
      </select><span className="spacer" />
      <button className="btn" aria-pressed={!after} onClick={() => toggle(false)}>Original</button>
      <button className="btn" aria-pressed={after} onClick={() => toggle(true)}>Proposed</button>
    </div>
    <div className="stage">
      <ReadOnly key={index + String(after)} graph={graph} tones={after ? tones : {}} />
      <aside className="shelf">
        <h2>{sample.proposal.operations.length} operations</h2>
        {sample.proposal.operations.map(op => <div key={op.id}><small>{title(op.type)}</small><p>{op.explanation}</p></div>)}
        <hr /><h3>Expected benefit</h3><p>{sample.proposal.plan.expectedBenefits.join(' ')}</p>
        <h3>Risk to review</h3><p>{sample.proposal.plan.potentialRisks.join(' ')}</p>
      </aside>
    </div>
  </>
}

function Failure() {
  const [index, pick] = useState(0)
  const [active, show] = useState(true)
  const {graph, id} = versions[index]
  const run = history.simulation.runs[index]
  const tones = Object.fromEntries([...run.nodes, ...run.edges].map(n => [n.id, n.state]))
  return <>
    <p className="fixture"><CircleAlert /> Recorded Java simulation · Hypothetical outage · No live traffic</p>
    <div className="tools">
      {versions.map((v, i) => <button className="btn" key={v.id} aria-pressed={i===index} onClick={() => pick(i)}>
        {i ? 'Two replicas' : 'One replica'}
      </button>)}
      <span className="spacer" />
      <button className="btn" onClick={() => show(!active)}>{active ? 'Hide impact' : 'Show impact'}</button>
    </div>
    <div className="stage">
      <ReadOnly graph={graph} tones={active ? tones : {}} />
      <aside className="shelf">
        <h2>Version {id.slice(0,8)}</h2>
        {active ? run.nodes.map(n => <div key={n.id} className="outcome">
          <b>{graph.nodes.find(item => item.id===n.id)?.displayName}</b>
          <span className={'state '+ n.state}>{title(n.state)}</span>
          <p>{n.explanation}</p>
          {n.id === brokerId && <small>{n.recommendation}</small>}
        </div>) : <p>Use Show impact to inspect the recorded result.</p>}
      </aside>
    </div>
  </>
}

function Versions() {
  return <>
    <p className="fixture">Saved snapshots · Two commits on the same branch</p>
    <div className="pair">{versions.map(({graph,id}, i) => {
      const broker = graph.nodes.find(n => n.id===brokerId)!
      return <article key={id}>
        <h2>Version {i+1} <code>{id.slice(0,8)}</code></h2>
        <ReadOnly graph={graph} tones={{[brokerId]:'modified'}} />
        <b>{broker.technology} · {broker.deployment?.replicas} {i ? 'replicas' : 'replica'}</b>
        <p>Redundancy · {title(broker.availability!.redundancy)}</p>
      </article>
    })}</div>
    <article className="version-notes">
      {differences(versions[0].graph, versions[1].graph).map(change =>
        <h2 key={change.name}>{change.type} · {change.name}</h2>)}
      {history.changes.map(c => <div className="row" key={c.path}><code>{c.path.split('/').slice(3).join('.')}</code>
        <span>{c.before} → {c.after}</span></div>)}
      <small>The broker retains its component ID across both versions.</small>
    </article>
  </>
}

function Portfolio() {
  const [index, pick] = useState(0)
  const dark = useApp(s => s.dark)
  useEffect(() => {
    document.documentElement.dataset.theme = dark ? 'dark' : 'light'
  }, [dark])
  return <div className="portfolio">
    <header>
      <div className="row brand"><img width="32" src="./mark.svg" alt="" />DiagramForge <span>AI</span></div>
      <span className="label">Static demo</span>
      <span className="spacer" />
      <Theme />
      {repo && <a href={repo} className="btn small">GitHub <ArrowUpRight /></a>}
    </header>
    <main>
      <nav aria-label="Portfolio examples">
        {tabs.map(({icon: Icon, name}, i) => <button key={name} onClick={() => pick(i)}
          aria-current={index===i?'page':undefined}><Icon />{name}</button>)}
      </nav>
      <div className="heading">
        <h1>{tabs[index].title}</h1>
        <p>Runs in your browser. AI responses are recorded fixtures. No live Spring Boot, RAG or inference service.</p>
      </div>
      <div hidden={index!==0}><Canvas /></div>
      {index===1 && <Evidence />}
      {index===2 && <Proposals />}
      {index===3 && <Failure />}
      {index===4 && <Versions />}
    </main>
  </div>
}
createRoot(document.getElementById('root')!).render(<><Portfolio /><Tooltips /></>)

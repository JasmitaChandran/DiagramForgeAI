import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ReactFlowProvider, useReactFlow } from '@xyflow/react'
import {
  ChevronRight,
  GitBranch,
  Play,
  Save,
  PanelLeft,
  PanelRight,
  Undo2,
  Redo2,
  Copy,
  Trash2,
  Group as GroupIcon,
  Workflow,
  Grid2x2,
  Map,
  Fullscreen,
  Minimize,
  Keyboard,
  Download,
  ImageDown,
  ChevronUp,
  ChevronDown,
  Search,
  Folder,
  FileText,
  Library,
  ArrowLeft,
  Check,
  LayoutTemplate,
  Menu,
  ShieldCheck,
} from 'lucide-react'
import { CanvasGuide } from './Welcome'
import { ToolFinder } from './Navigation'
import { arrange } from './layout'
import { Board, Glyph } from './Board'
import { Activity } from './Activity'
import { Inspector } from './Inspector'
import { Issues, Versions } from './Reports'
import {
  api,
  ApiError,
  ask,
  base,
  cache,
  collection,
  download,
  message,
  notify,
  preference,
  resource,
  set,
  useApp,
  useArchitectures,
  useDocuments,
} from './state'
import { IconButton, Busy, Failure, Modal, Theme } from './common'
import {
  component,
  connection,
  duplicate,
  kinds,
  regroup,
  remove,
  template,
  templates,
  title,
  type Architecture,
  type Project,
  type Graph,
  type Component,
  type Kind,
  type Point,
  type Job,
  type Issue,
} from './graph'
import './editor.css'

type Props = { model: Architecture; project: Project }
export default function Editor(props: Props) {
  return (
    <ReactFlowProvider>
      <Canvas {...props} />
    </ReactFlowProvider>
  )
}
const shortcuts = [
  ['Find a tool', '⌘ / Ctrl K'],
  ['Save', '⌘ / Ctrl S'],
  ['Undo', '⌘ / Ctrl Z'],
  ['Redo', '⌘ / Ctrl Shift Z'],
  ['Duplicate', '⌘ / Ctrl D'],
  ['Select all', '⌘ / Ctrl A'],
  ['Group', '⌘ / Ctrl G'],
  ['Delete selection', 'Delete'],
  ['Select multiple', 'Shift + drag'],
  ['Pan', 'Drag background'],
  ['Fit view', 'F'],
  ['Shortcuts', '?'],
]
const panels = ['Health issues', 'Analysis', 'Activity', 'Versions']
function Canvas({ model: initial, project }: Props) {
  const [model, commit] = useState(initial)
  const [firstVersion] = useState(initial.version.id)
  const [guide, showGuide] = useState(() => localStorage.getItem('df-canvas-guide') !== 'hidden')
  const [commitText, setCommitText] = useState('')
  const p = project.id,
    a = model.id,
    root = resource(p, a),
    path = root + (model.branch.name === 'main' ? '' : '/branches/' + model.branch.name),
    suffix = p + '/' + a
  const [g, replace] = useState(model.version.graph)
  const [past, back] = useState<Graph[]>([]),
    [future, forward] = useState<Graph[]>([])
  const [selection, select] = useState<string[]>([]),
    [tab, choose] = useState(0)
  const [left, showLeft] = useState(innerWidth > 840),
    [right, showRight] = useState(innerWidth > 1120),
    [full, expand] = useState(false)
  const [library, librarySet] = useState(0),
    [search, filter] = useState(''),
    [panel, open] = useState(-1)
  const [dialog, show] = useState(''),
    [busy, pending] = useState(''),
    [conflict, stale] = useState(false)
  const [issues, report] = useState<Issue[]>(model.issues),
    [checked, check] = useState(true)
  const [jobId, track] = useState(() => sessionStorage.getItem('df-job-' + model.branch.headId) || '')
  const flow = useReactFlow(),
    box = useRef<HTMLDivElement>(null)
  const projects = useArchitectures(p),
    docs = useDocuments(p)
  const snap = useApp((s) => s.snap),
    minimap = useApp((s) => s.minimap)
  const dirty = JSON.stringify(g) !== JSON.stringify(model.version.graph)
  const jobPath = base(p) + '/jobs'
  const job = useQuery({
    queryKey: [jobPath, jobId],
    queryFn: () => api<Job>(jobPath + '/' + jobId),
    enabled: !!jobId,
    refetchInterval: (q) =>
      q.state.data && ['RUNNING', 'QUEUED'].includes(q.state.data.state) ? 1300 : false,
  })
  // Keep navigation guards in sync with the painted revision, including immediately after save.
  useLayoutEffect(() => {
    set({ dirty })
    return () => set({ dirty: false })
  }, [dirty])
  useEffect(() => {
    if (selection.length) choose(0)
  }, [selection[0]])
  useEffect(() => {
    const compact = matchMedia('(max-width:1120px)'),
      phone = matchMedia('(max-width:840px)')
    function update() {
      showLeft(!phone.matches)
      showRight(!compact.matches)
      requestAnimationFrame(() =>
        requestAnimationFrame(() => void flow.fitView({ padding: '6%', maxZoom: 1.12 })),
      )
    }
    compact.addEventListener('change', update)
    phone.addEventListener('change', update)
    return () => {
      compact.removeEventListener('change', update)
      phone.removeEventListener('change', update)
    }
  }, [flow])
  const showIssues = (value: Issue[]) => {
    report(value)
    check(true)
  }
  const fit = () => requestAnimationFrame(() => void flow.fitView({ padding: '10%', maxZoom: 1.1 }))
  function change(next: Graph) {
    if (busy) return
    if (next.nodes.length > 100 || next.edges.length > 300 || next.groups.length > 50) {
      notify('Graph limit reached. Use up to 100 nodes, 300 connections and 50 groups.')
      return
    }
    back((previous) => [...previous.slice(-59), g])
    replace(next)
    forward([])
    check(false)
    report([])
  }
  function undo(redo = false) {
    const list = redo ? future : past
    if (!list.length || busy) return
    replace(list.at(-1)!)
    if (redo) {
      forward(list.slice(0, -1))
      back([...past, g])
    } else {
      back(list.slice(0, -1))
      forward([...future, g])
    }
    select([])
    check(false)
    report([])
  }
  function add(kind: Kind, point?: Point) {
    if (!box.current) return
    const rect = box.current.getBoundingClientRect()
    const center =
      point || flow.screenToFlowPosition({ x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 })
    const round = (v: number) => (snap ? Math.round(v / 16) * 16 : Math.round(v))
    const position = { x: round(center.x - 95), y: round(center.y - 36) }
    if (!point)
      while (
        g.nodes.some(
          (n) => Math.abs(n.position.x - position.x) < 120 && Math.abs(n.position.y - position.y) < 70,
        )
      )
        position.y += 96
    const node = component(kind, position)
    change({ ...g, nodes: [...g.nodes, node] })
    select([node.id])
    if (innerWidth <= 840) showLeft(false)
    if (!point) fit()
  }
  function connect(from: string, to: Component) {
    const edge = connection(from, to)
    change({ ...g, edges: [...g.edges, edge] })
    select([edge.id])
  }
  async function action(which: string) {
    if (busy) return
    try {
      if (which === 'copy') {
        const d = duplicate(g, selection)
        change(d.graph)
        select(d.ids)
      }
      if (
        which === 'delete' &&
        selection.length &&
        (await ask(
          'Remove the selected elements and their incident connections? You can undo this edit.',
          'Delete selection',
        ))
      ) {
        change(remove(g, selection))
        select([])
      }
      if (which === 'group') {
        const next = regroup(g, selection)
        change(next)
        select([next.groups.at(-1)!.id])
      }
      if (which === 'layout') {
        pending('Arranging…')
        const sorted = await arrange(g)
        change(sorted)
        fit()
      }
      if (which === 'save' && dirty) {
        set({ toast: '' })
        pending('Saving…')
        const view = flow.getViewport()
        const graph = { ...g, canvas: { ...g.canvas, viewport: { x: view.x, y: view.y }, zoom: view.zoom } }
        const saved = await api<Architecture>(root + '/commits', 'POST', {
          commit: {
            branch: model.branch.name,
            revision: model.branch.revision,
            message: commitText.trim() || 'Update graph',
          },
          graph,
        })
        setCommitText('')
        void cache.invalidateQueries({ queryKey: [root + '/timeline'] })
        void cache.invalidateQueries({ queryKey: [root + '/branches'] })
        cache.setQueryData([path], saved)
        void cache.invalidateQueries({ queryKey: [collection(p)] })
        commit(saved)
        replace(saved.version.graph)
        showIssues(saved.issues)
        stale(false)
        track('')
        notify('Version ' + (saved.branch.revision + 1) + ' saved')
      }
      if (
        which === 'reload' &&
        (await ask(
          'Reload the latest version and replace local edits? Export your draft first to keep a copy.',
          'Reload',
        ))
      ) {
        pending('Reloading…')
        const saved = await api<Architecture>(path)
        cache.setQueryData([path], saved)
        commit(saved)
        replace(saved.version.graph)
        showIssues(saved.issues)
        stale(false)
        back([])
        forward([])
        select([])
        track('')
        fit()
      }
      if (which === 'check') {
        pending('Checking…')
        const result = await api<{ valid: boolean; issues: Issue[] }>(collection(p) + '/validate', 'POST', g)
        showIssues(result.issues)
        open(0)
      }
      if (which === 'analyze') {
        if (dirty) {
          notify('Save your edits before running analysis.')
          return
        }
        pending('Submitting…')
        const created = await api<Job>(jobPath, 'POST', { kind: 'ANALYSIS', versionId: model.branch.headId })
        cache.setQueryData([jobPath, created.id], created)
        track(created.id)
        sessionStorage.setItem('df-job-' + model.branch.headId, created.id)
        open(1)
      }
      if (which === 'export') {
        const doc =
          dirty || model.branch.name !== 'main'
            ? { schemaVersion: 1, name: model.version.name, description: model.version.description, graph: g }
            : await api(path + '/export')
        download(model.version.name + (dirty ? '-draft' : '') + '.json', JSON.stringify(doc))
      }
      if (which === 'png') {
        pending('Preparing PNG…')
        const { downloadPng } = await import('./png')
        await downloadPng(model.version.name, g, dirty ? 'draft' : 'version', model.version.id)
        notify('PNG ready')
        if (!dirty) {
          const history = root + '/documentation/exports'
          try {
            await api(history, 'POST', { versionId: model.version.id, format: 'PNG', action: 'DOWNLOAD' })
            void cache.invalidateQueries({ queryKey: [history] })
          } catch {
            notify('PNG ready. Export history could not be updated.')
          }
        }
      }
    } catch (e) {
      if (e instanceof ApiError && e.status === 409) stale(true)
      notify(message(e))
    } finally {
      pending('')
    }
  }
  useEffect(() => {
    const key = (e: KeyboardEvent) => {
      if (document.querySelector('dialog[open]')) return
      const cmd = e.metaKey || e.ctrlKey,
        k = e.key.toLowerCase()
      if (cmd && k === 's') {
        e.preventDefault()
        void action('save')
        return
      }
      if ((e.target as HTMLElement).closest('input,textarea,select,[contenteditable]')) return
      if (cmd && ['d', 'g', 'a', 'z', 'y'].includes(k)) {
        e.preventDefault()
        if (k === 'a') select(g.nodes.map((n) => n.id))
        else if (k === 'z' || k === 'y') undo(e.shiftKey || k === 'y')
        else void action(k === 'd' ? 'copy' : 'group')
      } else if (k === 'delete' || k === 'backspace') {
        e.preventDefault()
        void action('delete')
      } else if (k === 'escape') {
        expand(false)
        select([])
        if (innerWidth <= 840) {
          showLeft(false)
          showRight(false)
        }
      } else if (!cmd && k === 'f') fit()
      else if (k === '?') show('keys')
    }
    addEventListener('keydown', key)
    return () => removeEventListener('keydown', key)
  })
  const nav = (name: string, text: string) => (
    <a className="side-link" href={'#/' + name + '/' + suffix} onClick={() => show('')}>
      {text}
    </a>
  )
  return (
    <div className={'editor' + (full ? ' zen' : '')}>
      <header className="edit-head row" inert={busy === 'Saving…'} aria-busy={busy === 'Saving…'}>
        <IconButton label="Workspace menu" onClick={() => show('menu')}>
          <Menu />
        </IconButton>
        <a href={'#/dashboard/' + p} className="row crumb">
          <img src="/mark.svg" width="26" alt="Dashboard" />
          <span>{project.name}</span>
        </a>
        <ChevronRight />
        <strong className="truncate">{model.version.name}</strong>
        <a className="tag branch-tag" href={'#/history/' + suffix + '/' + model.branch.name}>
          <GitBranch />
          {model.branch.name} · v{model.branch.revision + 1}
        </a>
        <span role="status" className={'row saved ' + (dirty ? 'unsaved' : '')}>
          {dirty ? (
            '● Unsaved changes'
          ) : (
            <>
              <Check />
              Saved
            </>
          )}
        </span>
        <div className="ml-auto" />
        {dirty && (
          <input
            className="commit-text"
            aria-label="Commit message"
            placeholder="Commit message"
            maxLength={500}
            value={commitText}
            onChange={(e) => setCommitText(e.target.value)}
          />
        )}
        <ToolFinder project={p} architecture={a} branch={model.branch.name} />
        <Theme />
        <button
          className="btn"
          aria-label="Run analysis"
          data-tip="Analyze the saved graph for isolated components."
          disabled={!!busy || !g.nodes.length}
          onClick={() => action('analyze')}
        >
          <Play />
          <span>Run analysis</span>
        </button>
        <button
          className="btn primary"
          aria-label="Save version"
          data-tip="Save your edits as a new architecture version."
          disabled={!dirty || !!busy}
          onClick={() => action('save')}
        >
          <Save />
          <span>Save version</span>
        </button>
      </header>
      {conflict && (
        <div className="conflict row">
          A newer revision exists. <button onClick={() => action('export')}>Export draft</button>
          <button onClick={() => action('reload')}>Reload</button>
        </div>
      )}
      <div className="editing">
        {left && !full && (
          <aside className="library">
            <div className="row library-switch">
              {[Library, LayoutTemplate, FileText, Folder].map((Icon, i) => (
                <IconButton
                  key={i}
                  label={['Components', 'Templates', 'Uploaded documents', 'Project files'][i]}
                  aria-pressed={library === i}
                  onClick={() => librarySet(i)}
                >
                  <Icon />
                </IconButton>
              ))}
            </div>
            <div className="pane-content column">
              {library === 0 ? (
                <>
                  <h3>Components</h3>
                  <div className="search">
                    <Search />
                    <input
                      placeholder="Find components"
                      aria-label="Find components"
                      value={search}
                      onChange={(e) => filter(e.target.value)}
                    />
                  </div>
                  <div className="component-list">
                    {kinds
                      .filter((k) => title(k).toLowerCase().includes(search.toLowerCase()))
                      .map((k) => (
                        <button
                          key={k}
                          className="side-link"
                          draggable
                          onDragStart={(e) => e.dataTransfer.setData('application/diagramforge', k)}
                          onClick={() => add(k)}
                        >
                          <Glyph node={{ componentType: k, displayName: '' }} />
                          {title(k)}
                        </button>
                      ))}
                  </div>
                  <small>Click or drag onto the canvas.</small>
                </>
              ) : library === 1 ? (
                <>
                  <h3>Templates</h3>
                  {templates.map((name, i) => (
                    <button
                      className="side-link"
                      key={name}
                      onClick={async () => {
                        if (
                          (!g.nodes.length && !g.groups.length) ||
                          (await ask(
                            'Replace this graph with the selected template? You can undo before saving.',
                            'Apply template',
                          ))
                        ) {
                          change(template(i))
                          select([])
                          fit()
                          if (innerWidth <= 840) showLeft(false)
                        }
                      }}
                    >
                      <LayoutTemplate />
                      {name}
                    </button>
                  ))}
                </>
              ) : library === 2 ? (
                <>
                  <h3>Uploaded documents</h3>
                  {docs.isError ? (
                    <Failure error={docs.error} retry={docs.refetch} />
                  ) : docs.isPending ? (
                    <Busy />
                  ) : !docs.data.length ? (
                    <p>No documents uploaded.</p>
                  ) : (
                    docs.data.map((d) => (
                      <div key={d.id}>
                        {d.title}
                        <p>{title(d.state)}</p>
                      </div>
                    ))
                  )}
                  <a className="btn" href={'#/knowledge/' + p}>
                    Knowledge base
                  </a>
                </>
              ) : (
                <>
                  <h3>{project.name}</h3>
                  {projects.data?.map((m) => (
                    <a key={m.id} className="side-link" href={'#/editor/' + p + '/' + m.id}>
                      {m.name}
                    </a>
                  ))}
                  <a className="btn" href={'#/dashboard/' + p}>
                    All projects
                  </a>
                </>
              )}
            </div>
          </aside>
        )}
        <div className="center">
          <div className="edit-tools row">
            {!full && (
              <IconButton
                label="Component library"
                aria-pressed={left}
                onClick={() => {
                  showLeft(!left)
                  if (innerWidth <= 1120) showRight(false)
                }}
              >
                <PanelLeft />
              </IconButton>
            )}
            <IconButton label="Undo" disabled={!past.length} onClick={() => undo()}>
              <Undo2 />
            </IconButton>
            <IconButton label="Redo" disabled={!future.length} onClick={() => undo(true)}>
              <Redo2 />
            </IconButton>
            <i className="rule" />
            <IconButton label="Duplicate" disabled={!selection.length} onClick={() => action('copy')}>
              <Copy />
            </IconButton>
            <IconButton label="Delete" disabled={!selection.length} onClick={() => action('delete')}>
              <Trash2 />
            </IconButton>
            <IconButton label="Group selection" disabled={!selection.length} onClick={() => action('group')}>
              <GroupIcon />
            </IconButton>
            <i className="rule" />
            <IconButton label="Auto layout" disabled={!g.nodes.length} onClick={() => action('layout')}>
              <Workflow />
            </IconButton>
            <IconButton label="Snap to grid" aria-pressed={snap} onClick={() => preference('snap', !snap)}>
              <Grid2x2 />
            </IconButton>
            <IconButton
              label="Minimap"
              aria-pressed={minimap}
              onClick={() => preference('minimap', !minimap)}
            >
              <Map />
            </IconButton>
            <div className="ml-auto" />
            <IconButton
              label="Download PNG"
              disabled={!!busy || !g.nodes.length}
              onClick={() => action('png')}
            >
              <ImageDown />
            </IconButton>
            <IconButton label="Export graph" onClick={() => action('export')}>
              <Download />
            </IconButton>
            <IconButton label="Keyboard shortcuts" onClick={() => show('keys')}>
              <Keyboard />
            </IconButton>
            <IconButton
              label={full ? 'Exit fullscreen' : 'Fullscreen canvas'}
              onClick={() => {
                expand(!full)
                fit()
              }}
            >
              {full ? <Minimize /> : <Fullscreen />}
            </IconButton>
            {!full && (
              <IconButton
                label="Inspector"
                aria-pressed={right}
                onClick={() => {
                  showRight(!right)
                  if (innerWidth <= 1120) showLeft(false)
                }}
              >
                <PanelRight />
              </IconButton>
            )}
          </div>
          {guide && !full && (
            <CanvasGuide
              nodes={g.nodes.length}
              edges={g.edges.length}
              selected={!!selection.length}
              dirty={dirty}
              saved={model.version.id !== firstVersion}
              explore={'#/workflows/' + suffix + '/' + model.branch.name}
              close={() => {
                showGuide(false)
                localStorage.setItem('df-canvas-guide', 'hidden')
                fit()
              }}
              showParts={() => {
                showLeft(true)
                librarySet(0)
                if (innerWidth <= 1120) showRight(false)
              }}
              showTemplates={() => {
                showLeft(true)
                librarySet(1)
                if (innerWidth <= 1120) showRight(false)
              }}
              showProperties={() => {
                if (!selection.length) select([g.nodes[0].id])
                choose(0)
                showRight(true)
                if (innerWidth <= 1120) showLeft(false)
              }}
            />
          )}
          <div ref={box} className="canvas-box">
            <Board
              graph={g}
              {...{ selection, select, add, change }}
              disabled={!!busy}
              view={(v) => {
                if (!busy)
                  change({ ...g, canvas: { ...g.canvas, viewport: { x: v.x, y: v.y }, zoom: v.zoom } })
              }}
            />
            {!g.nodes.length && (
              <div className="canvas-empty">
                <Workflow />
                <h3>Start your architecture</h3>
                <p>Choose a component or a template from the library.</p>
                <button
                  className="btn"
                  onClick={() => {
                    expand(false)
                    showLeft(true)
                    librarySet(1)
                    showRight(false)
                  }}
                >
                  Browse templates
                </button>
              </div>
            )}
            {busy && (
              <div className="working">
                <Busy text={busy} />
              </div>
            )}
          </div>
          {!full && (
            <div className="lower">
              <div className="row bottom-tabs">
                {panels.map((t, i) => (
                  <button key={i} aria-pressed={panel === i} onClick={() => open(panel === i ? -1 : i)}>
                    {t}
                    {i === 0 && checked && <b>{issues.length}</b>}
                  </button>
                ))}
                <IconButton
                  label="Toggle panel"
                  className="ml-auto"
                  onClick={() => open(panel === -1 ? 0 : -1)}
                >
                  {panel === -1 ? <ChevronUp /> : <ChevronDown />}
                </IconButton>
              </div>
              {panel !== -1 && (
                <div className="panel-body">
                  {panel === 0 ? (
                    <>
                      <button className="btn small float-right" onClick={() => action('check')}>
                        <ShieldCheck />
                        Validate graph
                      </button>
                      {checked ? (
                        <Issues issues={issues} g={g} />
                      ) : (
                        <p>Validate your edits to refresh issues.</p>
                      )}
                    </>
                  ) : panel === 3 ? (
                    <Versions model={model} />
                  ) : !jobId ? (
                    <p>No analysis submitted for this version in this tab.</p>
                  ) : job.isError ? (
                    <Failure error={job.error} retry={job.refetch} />
                  ) : !job.data ? (
                    <Busy />
                  ) : panel === 2 ? (
                    <Activity path={jobPath} id={jobId} />
                  ) : job.data.result ? (
                    <>
                      <strong>
                        Saved version {model.branch.revision + 1} · {job.data.result.nodes} components ·{' '}
                        {job.data.result.edges} connections
                      </strong>
                      <p>
                        Isolated components ·{' '}
                        {job.data.result.isolated
                          .map((id) => model.version.graph.nodes.find((n) => n.id === id)?.displayName || id)
                          .join(', ') || 'None'}
                      </p>
                    </>
                  ) : (
                    <p>
                      {title(job.data.state)} {job.data.failure && title(job.data.failure)}
                    </p>
                  )}
                </div>
              )}
            </div>
          )}
        </div>
        {right && !full && (
          <aside className="inspector">
            <Inspector
              model={model}
              {...{ g, selection, select, tab, choose, change, connect, issues }}
              validate={() => action('check')}
            />
          </aside>
        )}
      </div>
      {dialog === 'keys' && (
        <Modal heading="Keyboard shortcuts" close={() => show('')}>
          {shortcuts.map(([label, value]) => (
            <div className="row spread" key={label}>
              {label}
              <kbd>{value}</kbd>
            </div>
          ))}
        </Modal>
      )}
      {dialog === 'menu' && (
        <Modal heading={model.version.name} close={() => show('')}>
          <div>
            <a className="side-link" onClick={() => show('')} href={'#/dashboard/' + p}>
              <ArrowLeft />
              Project dashboard
            </a>
            <button
              className="side-link"
              onClick={() => {
                show('')
                showGuide(true)
                localStorage.removeItem('df-canvas-guide')
                fit()
              }}
            >
              Show canvas guide
            </button>
            {nav('generate', 'Generate with AI')}
            {nav('knowledge', 'Knowledge base')}
            <a className="side-link" href={'#/compliance/' + suffix + '/' + model.branch.name}>
              Requirements compliance
            </a>
            <a className="side-link" href={'#/history/' + suffix + '/' + model.branch.name}>
              Version history
            </a>
            <a className="side-link" href={'#/decisions/' + suffix + '/' + model.branch.name}>
              Decision records
            </a>
            {nav('compare', 'Architecture comparison')}
            {nav('health', 'Health report')}
            {nav('simulation', 'Failure simulation')}
            <a className="side-link" href={'#/drift/' + suffix + '/' + model.branch.name}>
              Architecture drift
            </a>
            <a className="side-link" href={'#/workflows/' + suffix + '/' + model.branch.name}>
              Request flows
            </a>
            <a className="side-link" href={'#/documentation/' + suffix + '/' + model.branch.name}>
              Documentation
            </a>
            {nav('settings', 'Settings')}
            <button
              className="side-link"
              onClick={() => {
                show('')
                showRight(true)
                showLeft(false)
                choose(1)
              }}
            >
              AI assistant
            </button>
            <button className="side-link" onClick={() => show('keys')}>
              Keyboard shortcuts
            </button>
          </div>
        </Modal>
      )}
    </div>
  )
}

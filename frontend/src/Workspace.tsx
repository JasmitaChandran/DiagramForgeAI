import { useState, useEffect, lazy, Suspense, type ReactNode } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  LayoutGrid,
  BookOpen,
  Activity,
  Settings,
  LogOut,
  Plus,
  Folder,
  PanelLeft,
  FolderOpen,
  FilePlus2,
  Search,
  Network,
  GitBranch,
  Upload,
  Trash2,
  Pencil,
  File,
  ArrowUpRight,
  ChevronRight,
  Clock,
  Grid2x2,
  List,
  Check,
  ArrowRight,
} from 'lucide-react'
import {
  api,
  base,
  cache,
  collection,
  resource,
  go,
  notify,
  ask,
  logout,
  preference,
  useApp,
  useProjects,
  useArchitectures,
  useDocuments,
  pages,
  message,
} from './state'
import { Logo, Theme, Busy, Failure, IconButton, Modal } from './common'
import { tips } from './Tooltips'
import {
  template,
  templates,
  title,
  type Architecture,
  type Project,
  type Summary,
  type DocumentInfo,
} from './graph'
import { EvidenceSearch, GroundChanges } from './Evidence'
import { Journey, NavigationMode, Guide, StepLabel, hasGeneration } from './Journey'
import { QuickStart, Welcome } from './Welcome'
import { groups, reports, ToolFinder, ToolHelp, toolPath } from './Navigation'
import { Reports } from './Reports'

const Modify = lazy(() => import('./Modify'))
const Compliance = lazy(() => import('./Compliance'))
const Generate = lazy(() => import('./Generate'))
const Editor = lazy(() => import('./Editor'))
const HistoryPage = lazy(() => import('./History'))
const Drift = lazy(() => import('./Drift'))
const Workflows = lazy(() => import('./Workflows'))
const Decisions = lazy(() => import('./Decisions'))
const DecisionIndex = lazy(() => import('./DecisionIndex'))
type Route = { page: string; project: string; architecture: string; branch: string }
export function Profile() {
  const session = useApp((s) => s.session)!
  return (
    <div className="profile row">
      <b>{session.demo ? 'D' : session.email.slice(0, 1).toUpperCase()}</b>
      <div className="truncate">
        {session.demo ? 'Demo workspace' : session.email}
        <small>{session.demo ? 'Temporary access' : 'Personal account'}</small>
      </div>
      <IconButton
        label="Log out"
        onClick={async () => {
          if (
            await ask(
              session.demo ? 'You cannot return to this temporary demo account.' : 'End this session?',
              'Log out',
            )
          )
            logout()
        }}
      >
        <LogOut />
      </IconButton>
    </div>
  )
}
export default function Workspace({ page, project, architecture, branch }: Route) {
  const guided = useApp((s) => s.guided)
  const [menu, toggle] = useState(false)
  const [creating, create] = useState(false)
  const projects = useProjects()
  const p = project || projects.data?.[0]?.id || ''
  const current = projects.data?.find((item) => item.id === p)
  const models = useArchitectures(p)
  const a = architecture || models.data?.[0]?.id || ''
  const report = reports.find(([id]) => page === id)
  const branchPath =
    resource(p, a) +
    (['editor', 'compliance', 'history', 'decisions', 'drift', 'workflows', 'documentation'].includes(page) &&
    branch !== 'main' &&
    /^[a-zA-Z0-9][\w.-]{0,79}$/.test(branch)
      ? '/branches/' + branch
      : '')
  const model = useQuery({
    queryKey: [branchPath],
    queryFn: () => api<Architecture>(branchPath),
    enabled: !!a && !!p && (page === 'editor' || !!report),
  })
  const link = (id: string, name: string, icon: ReactNode, href: string) => (
    <a
      key={id}
      className={'side-link ' + (id === page ? 'active' : '')}
      data-tip={tips[name]}
      href={'#/' + href}
      onClick={() => toggle(false)}
    >
      {icon}
      {name}
    </a>
  )
  const heading =
    report?.[1] ||
    (page === 'generate'
      ? 'Generate architecture'
      : page === 'settings'
        ? 'Settings'
        : page === 'knowledge'
          ? 'Knowledge base'
          : 'Dashboard')
  if (page === 'editor' && model.data && current)
    return (
      <Suspense fallback={<Busy text="Opening canvas…" />}>
        <Editor model={model.data} project={current} />
      </Suspense>
    )
  const pick = (
    <select value={p} onChange={(e) => go(page + '/' + e.target.value)} aria-label="Switch project">
      {projects.data?.map((item) => (
        <option key={item.id} value={item.id}>
          {item.name}
        </option>
      ))}
    </select>
  )
  return (
    <div className={'shell ' + (guided ? 'guided ' : '') + (menu ? 'show-menu' : '')}>
      {menu && <button aria-label="Close navigation" className="shade" onClick={() => toggle(false)} />}
      <aside className="sidebar">
        <Logo />
        <NavigationMode />
        {guided ? (
          <Journey
            page={page}
            project={current?.id || ''}
            architecture={current ? a : ''}
            branch={branch}
            close={() => toggle(false)}
          />
        ) : (
          link('dashboard', 'Dashboard', <LayoutGrid />, 'dashboard/' + p)
        )}
        {current && link('knowledge', 'Knowledge base', <BookOpen />, 'knowledge/' + p)}
        {!guided &&
          current &&
          groups.map(([group, items]) => {
            const available = items.filter(([id]) => a || id === 'generate')
            return available.length ? (
              <nav key={group} aria-label={group}>
                <div className="section-title">{group}</div>
                {available.map(([id, name, Icon]) => link(id, name, <Icon />, toolPath(id, p, a, branch)))}
              </nav>
            ) : null
          })}
        <div className="section-title row spread">
          Projects
          <IconButton label="Add project" onClick={() => create(true)}>
            <Plus />
          </IconButton>
        </div>
        <div className="projects">
          {projects.data?.map((item) => (
            <a
              key={item.id}
              className={'side-link ' + (item.id === p ? 'here' : '')}
              href={'#/dashboard/' + item.id}
              onClick={() => toggle(false)}
            >
              {item.id === p ? <FolderOpen /> : <Folder />}
              <span className="truncate">{item.name}</span>
            </a>
          ))}
          {!projects.data?.length && <small>No projects yet</small>}
        </div>
        {link('settings', 'Settings', <Settings />, 'settings/' + p)}
        <Profile />
      </aside>
      <div className="main-area">
        <header className="app-top row">
          <IconButton className="drawer" label="Open navigation" onClick={() => toggle(true)}>
            <PanelLeft />
          </IconButton>
          <span>{heading}</span>
          {current && page !== 'settings' && (
            <>
              <ChevronRight />
              {pick}
            </>
          )}
          <div className="ml-auto" />
          <ToolFinder project={p} architecture={a} branch={branch} />
          <Theme />
          <button className={guided ? 'btn' : 'btn primary'} onClick={() => create(true)}>
            <Plus />
            New project
          </button>
        </header>
        <main className="page">
          {page === 'settings' ? (
            <SettingsPage />
          ) : projects.isError ? (
            <Failure error={projects.error} retry={projects.refetch} />
          ) : projects.isPending ? (
            <Busy />
          ) : !current && !p ? (
            <Welcome create={() => create(true)} />
          ) : !current ? (
            <div className="empty card">
              <Folder />
              <h2>Project unavailable</h2>
              <p>Organize architectures, versions and reference documents in a private project.</p>
              <button className="btn primary" onClick={() => create(true)}>
                <Plus />
                Create project
              </button>
            </div>
          ) : page === 'generate' ? (
            <Suspense fallback={<Busy />}>
              <Generate project={current} />
            </Suspense>
          ) : page === 'knowledge' ? (
            <Knowledge project={p} />
          ) : models.isError ? (
            <Failure error={models.error} retry={models.refetch} />
          ) : models.isPending ? (
            <Busy />
          ) : report || page === 'editor' ? (
            <>
              <div className="row spread page-title">
                <h1>{heading}</h1>
                {a && (
                  <select
                    value={a}
                    aria-label="Choose architecture"
                    onChange={(e) => go(page + '/' + p + '/' + e.target.value)}
                  >
                    {models.data.map((m) => (
                      <option key={m.id} value={m.id}>
                        {m.name}
                      </option>
                    ))}
                  </select>
                )}
              </div>
              {a && report && <ToolHelp page={page} />}
              {!a ? (
                <div className="empty card">
                  Choose a project with an architecture.
                  {page === 'compliance' && (
                    <a className="btn primary" href={'#/generate/' + p}>
                      Generate a proposal to check
                    </a>
                  )}
                  <a className="btn" href={'#/dashboard/' + p}>
                    Go to dashboard
                  </a>
                </div>
              ) : model.isError ? (
                <Failure error={model.error} retry={model.refetch} />
              ) : !model.data ? (
                <Busy />
              ) : page === 'drift' || page === 'workflows' ? (
                <Suspense fallback={<Busy />}>
                  {page === 'drift' ? <Drift model={model.data} /> : <Workflows model={model.data} />}
                </Suspense>
              ) : page === 'history' || page === 'compare' || page === 'decisions' ? (
                <Suspense fallback={<Busy />}>
                  {page === 'decisions' ? (
                    <Decisions model={model.data} />
                  ) : (
                    <HistoryPage model={model.data} compare={page === 'compare'} />
                  )}
                </Suspense>
              ) : page === 'compliance' ? (
                <Suspense fallback={<Busy />}>
                  <Compliance model={model.data} />
                </Suspense>
              ) : page === 'modify' ? (
                <Suspense fallback={<Busy />}>
                  <Modify key={a} model={model.data} />
                </Suspense>
              ) : page === 'ground' ? (
                <GroundChanges model={model.data} />
              ) : (
                <Reports model={model.data} page={page} />
              )}
            </>
          ) : (
            <Dashboard project={current} models={models.data} />
          )}
        </main>
      </div>
      {creating && <ProjectDialog close={() => create(false)} />}
    </div>
  )
}

function ProjectDialog({ project, close }: { project?: Project; close: () => void }) {
  const [error, fail] = useState<unknown>(),
    [busy, pending] = useState(false)
  return (
    <Modal heading={project ? 'Rename project' : 'New project'} close={close}>
      <form
        className="column"
        onSubmit={async (e) => {
          e.preventDefault()
          pending(true)
          try {
            const name = String(new FormData(e.currentTarget).get('name')).trim()
            const created = await api<Project>(
              project ? base(project.id) + '?revision=' + project.revision : '/projects',
              project ? 'PUT' : 'POST',
              { name },
            )
            await cache.invalidateQueries({ queryKey: ['/projects'] })
            close()
            go('dashboard/' + created.id)
            notify(project ? 'Project renamed' : 'Project created')
          } catch (e) {
            fail(e)
          } finally {
            pending(false)
          }
        }}
      >
        {!project && <StepLabel step={1} />}
        <label>
          Project name
          <input
            name="name"
            required
            maxLength={120}
            placeholder="Enter a project name"
            defaultValue={project?.name}
          />
        </label>
        {!!error && <Failure error={error} />}
        <div className="row end">
          <button type="button" className="btn" onClick={close}>
            Cancel
          </button>
          <button disabled={busy} className="btn primary">
            {project ? 'Save name' : 'Create project'}
          </button>
        </div>
      </form>
    </Modal>
  )
}

function Dashboard({ project, models }: { project: Project; models: Summary[] }) {
  const guided = useApp((s) => s.guided)
  const p = project.id
  const resumeRequest = guided && hasGeneration(p)
  const resumeDiagram = guided && !resumeRequest
  const [startingPoint, setStartingPoint] = useState(-1)
  const [dialog, open] = useState<'create' | 'import' | 'project' | Summary | null>(null)
  const [search, filter] = useState(''),
    [mode, modeSet] = useState('all'),
    [grid, setGrid] = useState(true)
  const docs = useDocuments(p)
  const [term, query] = useState('')
  useEffect(() => {
    const id = setTimeout(() => query(search.trim()), 300)
    return () => clearTimeout(id)
  }, [search])
  const results = useQuery({
    queryKey: [collection(p), term],
    enabled: !!term,
    queryFn: () => pages<Summary>(collection(p) + '?q=' + encodeURIComponent(term)),
  })
  const visible = (term ? results.data || [] : models).filter(
    (m) => mode === 'all' || (mode === 'edited' ? m.revision > 0 : !m.revision),
  )
  async function destroy(m?: Summary) {
    if (
      !(await ask(
        m
          ? 'This architecture and its versions will be hidden.'
          : 'All project architectures, documents and jobs will become inaccessible.',
        m ? 'Delete architecture' : 'Delete project',
      ))
    )
      return
    try {
      await api((m ? resource(p, m.id) : base(p)) + '?revision=' + (m || project).revision, 'DELETE')
      cache.removeQueries({ queryKey: [resource(p, m?.id || '')] })
      await cache.invalidateQueries({ queryKey: [m ? collection(p) : '/projects'] })
      if (!m) go('dashboard')
      notify(m ? 'Architecture deleted' : 'Project deleted')
    } catch (e) {
      notify(message(e))
    }
  }
  return (
    <>
      <div className="row page-title spread">
        <div className="project-heading">
          <div className="row">
            <h1>{project.name}</h1>
            <IconButton label="Rename project" onClick={() => open('project')}>
              <Pencil />
            </IconButton>
            <IconButton label="Delete project" onClick={() => destroy()}>
              <Trash2 />
            </IconButton>
          </div>
          <p>
            {models.length} {models.length === 1 ? 'architecture' : 'architectures'} · Private project
          </p>
        </div>
        <div className="row">
          <button className="btn" onClick={() => open('import')}>
            <Upload />
            Import
          </button>
          <button
            className={guided ? 'btn' : 'btn primary'}
            onClick={() => {
              setStartingPoint(-1)
              open('create')
            }}
          >
            <Plus />
            New architecture
          </button>
        </div>
      </div>
      {resumeRequest && (
        <Guide step={2} action="Return to request" href={'generate/' + p}>
          You have a generation request in this tab. Check its status or review the proposal.
        </Guide>
      )}
      {models[0] && (
        <div className={resumeDiagram ? 'journey-tip' : ''}>
          {resumeDiagram && (
            <div>
              <StepLabel step={3} />
              <p>Resume your diagram to edit it, or start another one below.</p>
            </div>
          )}
          <a
            className={resumeDiagram ? 'btn primary row resume-current' : 'text-link row resume-project'}
            href={'#/editor/' + p + '/' + models[0].id}
          >
            <span className="truncate">Resume {models[0].name}</span>
            <ArrowRight />
          </a>
        </div>
      )}
      <QuickStart
        key={p}
        project={p}
        resumeRequest={resumeRequest}
        hasModels={!!models.length}
        start={(i) => {
          setStartingPoint(i)
          open('create')
        }}
      />
      <div className="row card knowledge-banner">
        <BookOpen />
        <div>
          <h3>Knowledge base</h3>
          <p>
            {docs.isError
              ? 'Index status unavailable'
              : !docs.data
                ? 'Checking documents…'
                : docs.data.length
                  ? docs.data.filter((d) => d.state === 'INDEXED').length +
                    ' of ' +
                    docs.data.length +
                    ' documents indexed'
                  : 'Optional · Add requirements to guide AI and check your design.'}
          </p>
        </div>
        <a href={'#/knowledge/' + p} className="btn small ml-auto">
          Manage <ArrowRight />
        </a>
      </div>
      {!!models.length && (
        <>
          <div className="row list-head">
            <h2>Recent architectures</h2>
            <div className="ml-auto" />
            <div className="search">
              <Search />
              <input
                aria-label="Search architectures"
                placeholder="Search architectures"
                value={search}
                onChange={(e) => filter(e.target.value)}
              />
            </div>
            <select value={mode} onChange={(e) => modeSet(e.target.value)} aria-label="Filter architectures">
              <option value="all">All versions</option>
              <option value="edited">Revised</option>
              <option value="new">Initial version</option>
            </select>
            <IconButton label={grid ? 'List view' : 'Grid view'} onClick={() => setGrid(!grid)}>
              {grid ? <List /> : <Grid2x2 />}
            </IconButton>
          </div>
          <div className={grid ? 'model-grid' : 'column'}>
            {visible.map((m) => (
              <article key={m.id} className="card model">
                <a className="model-link" href={'#/editor/' + p + '/' + m.id}>
                  <span className="model-icon">
                    <Network />
                  </span>
                  <div>
                    <h3>{m.name}</h3>
                    <p>{m.description || 'Open architecture'}</p>
                  </div>
                  <ArrowUpRight />
                </a>
                <div className="row">
                  <a className="row muted" href={'#/compare/' + p + '/' + m.id}>
                    <GitBranch />
                    main · v{m.revision + 1}
                  </a>
                  <div className="ml-auto" />
                  <IconButton label={'Edit ' + m.name} onClick={() => open(m)}>
                    <Pencil />
                  </IconButton>
                  <IconButton label={'Delete ' + m.name} onClick={() => destroy(m)}>
                    <Trash2 />
                  </IconButton>
                </div>
              </article>
            ))}
          </div>
          {term && results.isFetching ? (
            <Busy text="Searching…" />
          ) : term && results.isError ? (
            <Failure error={results.error} retry={results.refetch} />
          ) : (
            !visible.length && (
              <div className="empty card">
                <FilePlus2 />
                <h3>No matches</h3>
                <p>Try a different filter or name.</p>
                <button
                  className="btn"
                  onClick={() => {
                    filter('')
                    modeSet('all')
                  }}
                >
                  Clear filters
                </button>
              </div>
            )
          )}
        </>
      )}
      {dialog === 'project' ? (
        <ProjectDialog project={project} close={() => open(null)} />
      ) : (
        dialog && (
          <ArchitectureDialog initial={startingPoint} project={p} mode={dialog} close={() => open(null)} />
        )
      )}
    </>
  )
}

function ArchitectureDialog({
  initial,
  project: p,
  mode,
  close,
}: {
  project: string
  initial: number
  mode: 'import' | 'create' | Summary
  close: () => void
}) {
  const [error, fail] = useState<unknown>(),
    [busy, pending] = useState(false)
  const editing = typeof mode === 'object'
  const [index, chooseTemplate] = useState(initial)
  const [name, rename] = useState(editing ? mode.name : templates[initial] || '')
  return (
    <Modal
      heading={editing ? 'Edit architecture' : mode === 'import' ? 'Import architecture' : 'New architecture'}
      close={close}
    >
      <form
        className="column"
        onSubmit={async (e) => {
          e.preventDefault()
          pending(true)
          const data = new FormData(e.currentTarget)
          const input = {
            name: String(data.get('name') || '').trim(),
            description: String(data.get('description') || ''),
          }
          const index = Number(data.get('template'))
          try {
            const start = mode === 'import' || (mode === 'create' && index >= 0)
            const payload =
              mode === 'import'
                ? JSON.parse(await (data.get('file') as File).text())
                : start
                  ? { ...input, graph: template(index), schemaVersion: 1 }
                  : input
            const model = await api<Architecture>(
              editing
                ? resource(p, mode.id) + '?revision=' + mode.revision
                : collection(p) + (start ? '/import' : ''),
              editing ? 'PUT' : 'POST',
              payload,
            )
            cache.setQueryData([resource(p, model.id)], model)
            await cache.invalidateQueries({ queryKey: [collection(p)] })
            close()
            if (!editing) go('editor/' + p + '/' + model.id)
            notify(editing ? 'Architecture updated' : 'Architecture created')
          } catch (e) {
            fail(e instanceof SyntaxError ? Error('Select a valid graph JSON file.') : e)
          } finally {
            pending(false)
          }
        }}
      >
        {!editing && <StepLabel step={2} />}
        {mode === 'import' ? (
          <label>
            Graph JSON · schema version 1<input type="file" name="file" accept=".json" required />
          </label>
        ) : (
          <>
            <label>
              Architecture name
              <input
                name="name"
                placeholder="Enter an architecture name"
                required
                maxLength={120}
                value={name}
                onChange={(event) => rename(event.target.value)}
              />
            </label>
            <label>
              Description
              <textarea name="description" maxLength={2000} defaultValue={editing ? mode.description : ''} />
            </label>
            {!editing && (
              <label>
                Starting point
                <select
                  name="template"
                  value={index}
                  onChange={(event) => {
                    const next = Number(event.target.value)
                    if (!name || name === templates[index]) rename(templates[next] || '')
                    chooseTemplate(next)
                  }}
                >
                  <option value="-1">Blank canvas</option>
                  {templates.map((t, i) => (
                    <option key={t} value={i}>
                      {t}
                    </option>
                  ))}
                </select>
                <small>
                  {[
                    'A client, gateway, two services, an event bus and data stores.',
                    'Follow events from a publisher through a broker to workers.',
                    'A browser, application, cache and database. A good first diagram.',
                  ][index] || 'Add components one at a time in the editor.'}
                </small>
              </label>
            )}
          </>
        )}
        {!!error && <Failure error={error} />}
        <div className="row end">
          <button className="btn" type="button" onClick={close}>
            Cancel
          </button>
          <button className="btn primary" disabled={busy}>
            {editing ? 'Save changes' : mode === 'import' ? 'Import' : 'Create architecture'}
          </button>
        </div>
      </form>
    </Modal>
  )
}

function Knowledge({ project: p }: { project: string }) {
  const docs = useDocuments(p)
  const [file, setFile] = useState<File>()
  const [upload, toggle] = useState(false),
    [selected, choose] = useState('')
  const [content, write] = useState(''),
    [name, rename] = useState(''),
    [busy, pending] = useState(false),
    [error, fail] = useState<unknown>()
  const path = base(p) + '/documents'
  const detail = useQuery({
    queryKey: [path, selected, docs.dataUpdatedAt],
    enabled: !!selected,
    queryFn: () =>
      api<
        DocumentInfo & {
          content: string
          filename: string
          revision: number
          chunks: number
          modelVersion: string
          failure?: string
          stage?: string
          indexedAt?: string
          contentHash: string
        }
      >(path + '/' + selected),
  })
  return (
    <>
      <div className="row page-title spread">
        <div>
          <h1>Knowledge base</h1>
          <p>
            Upload specifications, decisions and design documents. Matching filenames create new versions.
          </p>
        </div>
        <button
          className="btn primary"
          onClick={() => {
            fail(undefined)
            setFile(undefined)
            toggle(true)
          }}
        >
          <Upload />
          Upload document
        </button>
      </div>
      <Guide step={2} action="Continue to diagram" href={'generate/' + p}>
        Documents are optional. Choose Upload document, then wait for Indexed to use it in your design.
      </Guide>
      <Suspense fallback={<Busy />}>
        <DecisionIndex project={p} />
      </Suspense>
      <EvidenceSearch project={p} key={docs.dataUpdatedAt} />
      {docs.isPending ? (
        <Busy />
      ) : docs.isError ? (
        <Failure error={docs.error} retry={docs.refetch} />
      ) : !docs.data.length ? (
        <div className="empty card">
          <BookOpen />
          <h3>No documents yet</h3>
          <p>Upload PDF, DOCX, Markdown, text, OpenAPI or Compose YAML.</p>
        </div>
      ) : (
        <div className="card">
          {docs.data.map((d) => (
            <button className="line-item row" key={d.id} onClick={() => choose(d.id)}>
              <File />
              <strong>{d.title}</strong>
              <span className="row ml-auto tag">
                {d.state === 'INDEXED' ? <Check /> : <Clock />}
                {titleCase(d.state)}
              </span>
              <ChevronRight />
            </button>
          ))}
        </div>
      )}
      {upload && (
        <Modal heading="Upload document" close={() => toggle(false)}>
          <form
            className="column"
            onSubmit={async (e) => {
              e.preventDefault()
              pending(true)
              try {
                let submitted: DocumentInfo
                if (file) {
                  const data = new FormData()
                  data.set('file', file)
                  submitted = await api<DocumentInfo>(path + '/upload', 'POST', data)
                  setFile(undefined)
                } else submitted = await api<DocumentInfo>(path, 'POST', { title: name.trim(), content })
                await docs.refetch()
                toggle(false)
                write('')
                rename('')
                notify(
                  submitted.state === 'QUEUED'
                    ? 'Document submitted for indexing'
                    : 'Identical content already exists · ' + submitted.title,
                )
              } catch (e) {
                fail(e)
              } finally {
                pending(false)
              }
            }}
          >
            <label>
              Upload a file · up to 2 MiB
              <input
                type="file"
                accept=".pdf,.docx,.txt,.md,.markdown,.json,.yaml,.yml"
                onChange={(e) => {
                  const f = e.target.files?.[0]
                  if (f && f.size > 2097152) {
                    e.target.value = ''
                    setFile(undefined)
                    fail(Error('File exceeds 2 MiB.'))
                    return
                  }
                  setFile(f)
                  fail(null)
                }}
              />
            </label>
            {!file && (
              <>
                <label>
                  Document title
                  <input required maxLength={185} value={name} onChange={(e) => rename(e.target.value)} />
                </label>
                <label>
                  Content
                  <textarea
                    rows={6}
                    value={content}
                    required
                    maxLength={32000}
                    onChange={(e) => write(e.target.value)}
                  />
                </label>
              </>
            )}
            {!!error && <Failure error={error} />}
            <button className="btn primary" disabled={busy || (!file && (!name.trim() || !content.trim()))}>
              Upload and index
            </button>
          </form>
        </Modal>
      )}
      {selected && (
        <Modal heading={detail.data?.title || 'Document'} close={() => choose('')}>
          {detail.isError ? (
            <Failure error={detail.error} retry={detail.refetch} />
          ) : detail.data ? (
            <div className="column">
              <small>
                {detail.data.filename} · v{detail.data.revision} · {detail.data.chunks} chunks ·{' '}
                {detail.data.state} {detail.data.stage && ' · ' + title(detail.data.stage)}
              </small>
              <small className="break-all">
                {detail.data.modelVersion || detail.data.failure} {detail.data.indexedAt}
              </small>
              <pre className="document">{detail.data.content}</pre>
              <div className="row">
                <button
                  className="btn"
                  disabled={busy || detail.data.state === 'QUEUED'}
                  onClick={async () => {
                    pending(true)
                    try {
                      await api(path + '/' + selected + '/reindex', 'POST')
                      choose('')
                      await docs.refetch()
                      notify('Reindex queued')
                    } catch (e) {
                      notify(message(e))
                    } finally {
                      pending(false)
                    }
                  }}
                >
                  Reindex
                </button>
                <button
                  className="btn danger"
                  disabled={busy}
                  onClick={async () => {
                    if (
                      !(await ask(
                        'Delete this version and its indexed chunks? Earlier versions may become current.',
                        'Delete version',
                      ))
                    )
                      return
                    pending(true)
                    try {
                      await api(path + '/' + selected, 'DELETE')
                      choose('')
                      await docs.refetch()
                      notify('Version deleted')
                    } catch (e) {
                      notify(message(e))
                    } finally {
                      pending(false)
                    }
                  }}
                >
                  Delete version
                </button>
              </div>
            </div>
          ) : (
            <Busy />
          )}
        </Modal>
      )}
    </>
  )
}
function titleCase(s: string) {
  return s[0] + s.slice(1).toLowerCase()
}
function SettingsPage() {
  const state = useApp()
  return (
    <>
      <div className="page-title">
        <h1>Settings</h1>
        <p>Preferences are saved in this browser.</p>
      </div>
      <div className="card">
        {(['dark', 'snap', 'minimap'] as const).map((key, i) => (
          <label className="row spread line-item" key={key}>
            {['Dark theme', 'Snap to 16 px grid', 'Show canvas minimap'][i]}
            <input type="checkbox" checked={state[key]} onChange={(e) => preference(key, e.target.checked)} />
          </label>
        ))}
        <a className="row line-item" href="#/platform">
          <Activity />
          Service map and diagnostics <ArrowUpRight className="ml-auto" />
        </a>
      </div>
      <div className="section-title">Account</div>
      <div className="card">
        <Profile />
      </div>
    </>
  )
}

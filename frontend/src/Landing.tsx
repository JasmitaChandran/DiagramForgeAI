import { useState, useEffect } from 'react'
import { ReactFlowProvider } from '@xyflow/react'
import {
  ArrowRight,
  ArrowUpRight,
  ChevronDown,
  GitBranch,
  GitCompare,
  Network,
  BookOpen,
  ScanLine,
  Maximize2,
  Minimize2,
  MousePointer2,
  Play,
  Layers3,
  Blocks,
  FileText,
  Menu,
  Box,
  Waypoints,
} from 'lucide-react'
import { Board } from './Board'
import { template, templates } from './graph'
import { Logo, Theme, IconButton, Failure } from './common'
import { authenticate, go, useApp } from './state'

const features = [
  [
    Waypoints,
    'Visual graph editor',
    'Drag components, connect services and arrange complex dependencies with automatic layout.',
  ],
  [
    GitBranch,
    'Version history',
    'Save immutable revisions, trace their parents and compare changes by component.',
  ],
  [
    ScanLine,
    'Architecture health',
    'Audit design risks, inspect coverage and compare simulated outages across revisions.',
  ],
  [
    BookOpen,
    'Project knowledge',
    'Upload project documents, follow their indexing status and inspect references attached to components.',
  ],
  [GitCompare, 'Change review', 'Review proposals and decisions alongside the system they describe.'],
  [
    FileText,
    'Living documentation',
    'Export a Markdown reference or portable JSON graph from the saved architecture.',
  ],
] as const
const stack = [
  'Java 21',
  'Spring Boot',
  'PostgreSQL',
  'RabbitMQ',
  'Valkey',
  'React',
  'TypeScript',
  'React Flow',
  'ELK.js',
  'Docker',
]
export function Demo({ label = 'Try demo' }: { label?: string }) {
  const [busy, setBusy] = useState(false),
    [error, setError] = useState<unknown>()
  const session = useApp((s) => s.session)
  async function launch() {
    setBusy(true)
    setError(undefined)
    try {
      if (session) go('dashboard')
      else await authenticate('demo')
    } catch (e) {
      setError(e)
    } finally {
      setBusy(false)
    }
  }
  return (
    <>
      <button className="btn demo" disabled={busy} onClick={launch}>
        <Play />
        {busy ? 'Opening…' : session ? 'My projects' : label}
      </button>
      {error != null && <Failure error={error} />}
    </>
  )
}
function mobilePreview(index: number) {
  const graph = template(index)
  // Four compact rows keep the entire topology legible on a phone.
  const positions = [
    [
      [150, 0],
      [150, 132],
      [73, 267],
      [227, 267],
      [0, 410],
      [150, 410],
      [300, 410],
    ],
    [
      [75, 0],
      [75, 132],
      [0, 267],
      [150, 267],
      [0, 410],
    ],
    [
      [75, 0],
      [75, 132],
      [0, 267],
      [150, 267],
    ],
  ][index]
  graph.nodes.forEach((node, i) => {
    node.position = { x: positions[i][0], y: positions[i][1] }
    node.dimensions = { width: 136, height: 89 }
  })
  return graph
}
function Preview() {
  const [narrow, setNarrow] = useState(innerWidth <= 680)
  const [index, setIndex] = useState(0),
    [graph, change] = useState(() => (narrow ? mobilePreview(0) : template()))
  const [selection, select] = useState<string[]>([]),
    [expanded, expand] = useState(false)
  function choose(i: number) {
    const phone = matchMedia('(max-width:680px)').matches
    setNarrow(phone)
    setIndex(i)
    change(phone ? mobilePreview(i) : template(i))
    select([])
  }
  useEffect(() => {
    const query = matchMedia('(max-width:680px)')
    const update = () => {
      setNarrow(query.matches)
      change(query.matches ? mobilePreview(index) : template(index))
      select([])
    }
    query.addEventListener('change', update)
    return () => query.removeEventListener('change', update)
  }, [index])
  return (
    <div
      className={'preview' + (expanded ? ' expanded' : '')}
      onKeyDown={(e) => {
        if (e.key === 'Escape') expand(false)
      }}
    >
      <div className="preview-head row">
        <div className="row file-name">
          <Network />
          <select
            aria-label="Preview template"
            value={index}
            onChange={(e) => choose(Number(e.target.value))}
          >
            {templates.map((name, i) => (
              <option key={i} value={i}>
                {name}
              </option>
            ))}
          </select>
          <ChevronDown />
        </div>
        <i className="rule" />
        <span className="row branch">
          <GitBranch />
          main
        </span>
        <span className="row preview-status">
          <b />
          Interactive preview
        </span>
        <i className="rule" />
        <IconButton label={expanded ? 'Exit fullscreen' : 'Expand preview'} onClick={() => expand(!expanded)}>
          {expanded ? <Minimize2 /> : <Maximize2 />}
        </IconButton>
      </div>
      <div className="preview-area">
        <ReactFlowProvider key={index + String(narrow)}>
          <Board vertical={narrow} {...{ graph, change, selection, select }} reset={() => choose(index)} />
        </ReactFlowProvider>
        <span className="drag-hint row">
          <MousePointer2 />
          Drag nodes to explore
        </span>
      </div>
    </div>
  )
}
const github = import.meta.env.VITE_GITHUB_URL as string | undefined
export default function Landing() {
  const [menu, open] = useState(false)
  const session = useApp((s) => s.session)
  return (
    <div className="landing">
      <header className="marketing">
        <div className="row wrap">
          <Logo />
          <nav className={menu ? 'show' : ''} onClick={() => open(false)}>
            <a href="#/">Overview</a>
            <a href="#/features">Features</a>
            <a href="#/stack">Tech stack</a>
            <a
              href={github?.startsWith('https://github.com/') ? github : 'https://github.com/'}
              title={github ? 'Repository' : 'GitHub · No project remote configured'}
              target="_blank"
              rel="noreferrer"
            >
              GitHub <ArrowUpRight />
            </a>
          </nav>
          <div className="row account">
            <Theme />
            <i className="rule" />
            {!session && <a href="#/login">Log in</a>}
            <a className="btn ink" href={session ? '#/dashboard' : '#/register'}>
              {session ? 'Dashboard' : 'Get started'}
              <ArrowRight />
            </a>
            <IconButton label="Navigation menu" className="mob" onClick={() => open(!menu)}>
              <Menu />
            </IconButton>
          </div>
        </div>
      </header>
      <main>
        <section className="hero">
          <div className="intro">
            <div className="eyeline row">
              <Layers3 />
              Architecture intelligence
            </div>
            <h1>
              Your architecture, <em>visualized.</em>
            </h1>
            <p>
              Design, analyze, and version software systems on one interactive canvas. See how every component
              connects.
            </p>
            <div className="hero-actions row">
              <a className="btn primary" href={session ? '#/dashboard' : '#/login'}>
                Launch workspace <ArrowRight />
              </a>
              <Demo />
            </div>
          </div>
          <Preview />
        </section>
        <section className="features wrap" id="features">
          <div className="eyeline row">
            <Blocks />
            Features
          </div>
          <h2>From the first node to the next revision.</h2>
          <div className="feature-grid">
            {features.map(([Icon, name, description]) => (
              <article key={name}>
                <Icon />
                <h3>{name}</h3>
                <p>{description}</p>
              </article>
            ))}
          </div>
        </section>
        <section className="stack" id="stack">
          <div className="wrap">
            <div className="eyeline row">
              <Box />
              Technology stack
            </div>
            <h2>Built to run on your hardware.</h2>
            <div>
              {stack.map((name) => (
                <span key={name}>{name}</span>
              ))}
            </div>
            <a href="#/platform" className="btn">
              Explore service map <ArrowUpRight />
            </a>
          </div>
        </section>
      </main>
      <footer className="wrap row spread">
        <Logo />
        <a href="#/">Back to top ↑</a>
      </footer>
    </div>
  )
}
export function Auth({ register }: { register: boolean }) {
  const [busy, setBusy] = useState(false),
    [error, setError] = useState<unknown>()
  return (
    <div className="login-page">
      <header className="row spread">
        <Logo />
        <Theme />
      </header>
      <main className="login card">
        <img src="/mark.svg" alt="" width="40" />
        <h1>{register ? 'Create an account' : 'Welcome back'}</h1>
        <p>
          {register ? 'Start a private architecture workspace.' : 'Log in to your DiagramForge workspace.'}
        </p>
        <form
          className="column"
          onSubmit={async (e) => {
            e.preventDefault()
            const data = new FormData(e.currentTarget)
            setBusy(true)
            setError(undefined)
            try {
              await authenticate(
                register ? 'register' : 'login',
                String(data.get('email')),
                String(data.get('password')),
              )
            } catch (e) {
              setError(e)
            } finally {
              setBusy(false)
            }
          }}
        >
          <label>
            Email
            <input
              name="email"
              type="email"
              maxLength={254}
              placeholder="you@example.com"
              autoComplete="email"
              required
            />
          </label>
          <label>
            Password
            <input
              name="password"
              type="password"
              minLength={12}
              maxLength={128}
              placeholder="At least 12 characters"
              autoComplete={register ? 'new-password' : 'current-password'}
              required
            />
          </label>
          {error != null && <Failure error={error} />}
          <button className="btn primary" disabled={busy}>
            {busy ? 'Please wait…' : register ? 'Create account' : 'Log in'}
            <ArrowRight />
          </button>
        </form>
        <p>
          {register ? 'Have an account?' : 'New to DiagramForge?'}{' '}
          <a className="text-link" href={register ? '#/login' : '#/register'}>
            {register ? 'Log in' : 'Create an account'}
          </a>
        </p>
        <div className="or">or</div>
        <Demo label="Try demo workspace" />
        <small>Demo creates a separate project with a temporary login.</small>
      </main>
    </div>
  )
}

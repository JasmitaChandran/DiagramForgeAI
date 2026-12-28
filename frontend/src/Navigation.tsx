import { useEffect, useState } from 'react'
import {
  Activity,
  ArrowUpRight,
  BookOpen,
  ClipboardCheck,
  FileText,
  GitBranch,
  GitCompare,
  LayoutGrid,
  Network,
  Route,
  ScanLine,
  Search,
  Settings,
  Sparkles,
  Zap,
  type LucideIcon,
} from 'lucide-react'
import { Modal } from './common'
import { tips } from './Tooltips'

type Destination = readonly [string, string, LucideIcon, string]
export const groups = [
  [
    'Design',
    [
      ['editor', 'Workspace', Network, 'canvas draw drag export png'],
      ['generate', 'Generate with AI', Sparkles, 'create prompt new idea'],
      ['modify', 'Modify with AI', Sparkles, 'edit request changes patch impact'],
      ['workflows', 'Request flows', Route, 'trace playback path sequence'],
    ],
  ],
  [
    'Check & improve',
    [
      ['health', 'Health report', Activity, 'audit reliability security'],
      ['simulation', 'Failure simulation', Zap, 'outage what if'],
      ['compliance', 'Requirements compliance', ClipboardCheck, 'rag fix missing'],
      ['drift', 'Architecture drift', ScanLine, 'configuration docker kubernetes'],
      ['ground', 'Evidence changes', BookOpen, 'delivery messaging retry'],
    ],
  ],
  [
    'History & docs',
    [
      ['history', 'Version history', GitBranch, 'branch merge restore rollback'],
      ['compare', 'Comparison', GitCompare, 'diff compare versions'],
      ['decisions', 'Decision records', FileText, 'adr why'],
      ['documentation', 'Documentation', FileText, 'download markdown pdf svg png export'],
    ],
  ],
] as const satisfies readonly (readonly [string, readonly Destination[]])[]
export const reports: readonly Destination[] = groups
  .flatMap(([, tools]) => [...tools])
  .filter(([id]) => !['editor', 'generate'].includes(id))
const catalog: readonly Destination[] = [
  ['dashboard', 'Dashboard', LayoutGrid, 'projects import templates rename'],
  ['knowledge', 'Knowledge base', BookOpen, 'documents upload evidence rag'],
  ...groups.flatMap(([, tools]) => [...tools]),
  ['settings', 'Settings', Settings, 'preferences theme dark'],
]
export function toolPath(id: string, project: string, architecture: string, branch: string) {
  if (!project) return id === 'settings' ? 'settings' : 'dashboard'
  if (['generate', 'dashboard', 'knowledge', 'settings'].includes(id)) return id + '/' + project
  const scoped = [
    'editor',
    'history',
    'decisions',
    'documentation',
    'workflows',
    'drift',
    'compliance',
  ].includes(id)
  return id + '/' + project + '/' + architecture + (scoped && branch !== 'main' ? '/' + branch : '')
}

export function ToolFinder({
  project,
  architecture,
  branch,
}: {
  project: string
  architecture: string
  branch: string
}) {
  const [open, show] = useState(false)
  const [term, search] = useState('')
  function launch() {
    search('')
    show(true)
  }
  useEffect(() => {
    function key(e: KeyboardEvent) {
      if (
        (e.metaKey || e.ctrlKey) &&
        e.key.toLowerCase() === 'k' &&
        !document.querySelector('dialog[open]')
      ) {
        e.preventDefault()
        launch()
      }
    }
    window.addEventListener('keydown', key)
    return () => window.removeEventListener('keydown', key)
  }, [])
  const matches = catalog.filter(([id, label, , words]) => {
    if (!project && !['settings', 'dashboard'].includes(id)) return false
    if (!architecture && !['dashboard', 'knowledge', 'generate', 'settings'].includes(id)) return false
    return (label + ' ' + tips[label] + ' ' + words).toLowerCase().includes(term.trim().toLowerCase())
  })
  return (
    <>
      <button
        className="btn small finder"
        aria-label="Find a tool"
        data-tip="Search tools by task. Press Ctrl or ⌘ + K."
        onClick={launch}
      >
        <Search />
        <span>Find a tool</span>
        <kbd>{navigator.platform.includes('Mac') ? '⌘' : 'Ctrl'} K</kbd>
      </button>
      {open && (
        <Modal heading="Find a tool" close={() => show(false)}>
          <input
            className="tool-input"
            aria-label="Search tools"
            placeholder="Try “outage”, “PDF” or “compare”…"
            value={term}
            onChange={(e) => search(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !e.nativeEvent.isComposing)
                e.currentTarget.parentElement?.querySelector<HTMLAnchorElement>('.tool-results a')?.click()
            }}
          />
          {!architecture && (
            <p>
              {project
                ? 'Create an architecture to unlock editing, analysis and export.'
                : 'Create your first project from the dashboard to unlock the design tools.'}
            </p>
          )}
          <div className="tool-results">
            {matches.map(([id, label, Icon]) => {
              const path = toolPath(id, project, architecture, branch)
              return (
                <a className="side-link" key={id} href={'#/' + path} onClick={() => show(false)}>
                  <Icon />
                  <span>
                    {label}
                    <small>
                      {tips[label]}{' '}
                      {branch !== 'main' && architecture && path.endsWith('/' + architecture)
                        ? 'Opens main.'
                        : ''}
                    </small>
                  </span>
                  <ArrowUpRight />
                </a>
              )
            })}
            {!matches.length && <p>No tools found. Try a shorter search.</p>}
          </div>
        </Modal>
      )}
    </>
  )
}

const instructions: Record<string, string[]> = {
  workflows: [
    'Choose a saved version with connected components.',
    'Pick a start and end point or add connections one at a time.',
    'Edit the labels, preview the steps and save the workflow.',
  ],
  modify: [
    'Describe one change, such as adding a cache to a service.',
    'Review the proposed edits and the dependencies they affect.',
    'Select the changes you want to keep, then approve them.',
  ],
  compliance: [
    'Check which requirements and sources are available.',
    'Review missing items and conflicts against the diagram.',
    'Where a fix is available, inspect it before applying. Edit other gaps in the workspace.',
  ],
  health: [
    'Check the score and how much of the design could be assessed.',
    'Read the explanation for a flagged component.',
    'Edit the design or adjust rule settings to reflect your priorities.',
  ],
  simulation: [
    'Choose a failure, such as a database outage.',
    'Pick the affected component and run the simulation.',
    'Follow the affected connections. Compare another version to check a proposed fix.',
  ],
  drift: [
    'Choose the format and upload a configuration file without secrets.',
    'Map configuration names to the corresponding components.',
    'Review differences and select supported changes to propose.',
  ],
  ground: [
    'Add delivery requirements in the knowledge base and wait for indexing.',
    'Enter the requirement to check and find supported changes.',
    'Read the source excerpts before approving a change.',
  ],
  history: [
    'Find a saved version in the timeline.',
    'Create a branch to explore a different design.',
    'Review changes before merging. Restoring an older design creates a new version.',
  ],
  compare: [
    'Save at least two versions of this architecture.',
    'Choose the earlier design as the base and the other as the comparison.',
    'Check what changed in the diagrams and the list of differences.',
  ],
  decisions: [
    'Start a decision and explain the problem you faced.',
    'Record your choice, alternatives and trade-offs.',
    'Link the components it affects and save the decision with its current status.',
  ],
  documentation: [
    'Choose the saved version you want to share.',
    'Select sections and check the preview.',
    'Choose an export format and download the result, or print to PDF.',
  ],
}

export function ToolHelp({ page }: { page: string }) {
  if (!instructions[page]) return null
  return (
    <details key={page} className="tool-help">
      <summary>How to use this tool</summary>
      <ol>
        {instructions[page].map((line) => (
          <li key={line}>{line}</li>
        ))}
      </ol>
    </details>
  )
}

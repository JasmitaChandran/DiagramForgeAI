import type { ReactNode } from 'react'
import { ArrowRight, LayoutGrid, ListOrdered } from 'lucide-react'
import { preference, useApp } from './state'
import { toolPath } from './Navigation'
import { tips } from './Tooltips'

const steps = [
  ['dashboard', 'Choose a project', 'Dashboard'],
  ['generate', 'Create a diagram', 'Generate with AI'],
  ['editor', 'Edit and save', 'Workspace'],
  ['workflows', 'Follow a request', 'Request flows'],
  ['health', 'Check the design', 'Health report'],
  ['documentation', 'Export your work', 'Documentation'],
] as const

export function hasGeneration(project: string) {
  return !!sessionStorage.getItem('df-job-generation-' + project)
}

function currentStep(page: string, project: string, architecture: string) {
  if (page === 'dashboard') {
    if (!project) return 1
    if (!architecture || hasGeneration(project)) return 2
    return 3
  }
  if (page === 'knowledge') return 2
  if (['modify', 'compare', 'history', 'decisions'].includes(page)) return 3
  if (['drift', 'compliance', 'ground', 'simulation'].includes(page)) return 5
  return steps.findIndex(([id]) => page === id) + 1
}

export function NavigationMode() {
  const guided = useApp((s) => s.guided)
  return (
    <div className="view-mode" role="group" aria-label="Navigation mode">
      <button aria-pressed={guided} onClick={() => preference('guided', true)}>
        <ListOrdered /> Guided
      </button>
      <button aria-pressed={!guided} onClick={() => preference('guided', false)}>
        <LayoutGrid /> All tools
      </button>
    </div>
  )
}

export function Journey({
  page,
  project,
  architecture,
  branch,
  close,
}: {
  page: string
  project: string
  architecture: string
  branch: string
  close: () => void
}) {
  const current = currentStep(page, project, architecture)
  return (
    <nav aria-label="Project steps" className="journey">
      <div className="section-title">Your plan</div>
      <ol>
        {steps.map(([id, label, tool], i) => {
          const available = i === 0 || (i === 1 ? project : architecture)
          const mainOnly = id === 'health' && branch !== 'main'
          const contents = (
            <>
              <b>{i + 1}</b>
              <span>
                {label}
                <small>
                  {tool}
                  {mainOnly ? ' · main' : ''}
                </small>
              </span>
            </>
          )
          return (
            <li key={id} aria-current={i + 1 === current ? 'step' : undefined}>
              {available ? (
                <a
                  aria-label={tool}
                  aria-description={label + (mainOnly ? ' on main' : '')}
                  data-tip={tips[tool]}
                  href={'#/' + toolPath(id, project, architecture, branch)}
                  onClick={close}
                >
                  {contents}
                </a>
              ) : (
                <div>{contents}</div>
              )}
            </li>
          )
        })}
      </ol>
      {!architecture && (
        <p>{project ? 'Save a diagram to unlock steps 3–6.' : 'Create a project to start.'}</p>
      )}
    </nav>
  )
}

export function StepLabel({ step }: { step: number }) {
  const guided = useApp((s) => s.guided)
  if (!guided) return null
  return (
    <span className="step-label">
      Step {step} of {steps.length} · {steps[step - 1][1]}
    </span>
  )
}

export function Guide({
  step,
  children,
  action,
  href,
}: {
  step: number
  children: ReactNode
  action?: string
  href?: string
}) {
  const guided = useApp((s) => s.guided)
  if (!guided) return null
  return (
    <div className="journey-tip">
      <div>
        <StepLabel step={step} />
        <p>{children}</p>
      </div>
      {action && href && (
        <a className="btn small" href={'#/' + href}>
          {action} <ArrowRight />
        </a>
      )}
    </div>
  )
}

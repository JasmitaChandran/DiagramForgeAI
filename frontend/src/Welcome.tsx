import { ArrowRight, BookOpen, Check, LayoutTemplate, MousePointer2, Sparkles, X } from 'lucide-react'
import { useState } from 'react'
import { IconButton } from './common'
import { templates } from './graph'

export function Welcome({ create }: { create: () => void }) {
  return (
    <section className="card welcome">
      <div className="tag">Getting started</div>
      <h1>Create your first project</h1>
      <p>
        A project keeps your diagrams, documents and design decisions together. Start with a name like “Ride
        booking”.
      </p>
      <ol>
        <li>
          <span>1</span>
          <div>
            <strong>Name your project</strong>
            <p>You can rename it later.</p>
          </div>
        </li>
        <li>
          <span>2</span>
          <div>
            <strong>Choose a starting point</strong>
            <p>Describe an idea, pick a template or draw your own system.</p>
          </div>
        </li>
        <li>
          <span>3</span>
          <div>
            <strong>Explore your design</strong>
            <p>Follow a request, test an outage and share a diagram.</p>
          </div>
        </li>
      </ol>
      <button className="btn primary" onClick={create}>
        Create project <ArrowRight />
      </button>
    </section>
  )
}

export function QuickStart({
  project,
  start,
  hasModels,
}: {
  project: string
  start: (index: number) => void
  hasModels: boolean
}) {
  const [hidden, hide] = useState(hasModels && localStorage.getItem('df-hide-start') === 'yes')
  function toggle() {
    localStorage.setItem('df-hide-start', hidden ? 'no' : 'yes')
    hide(!hidden)
  }
  return (
    <section className="start-options">
      <div className="row spread">
        {hidden ? (
          <button className="text-link row" onClick={toggle}>
            <BookOpen />
            Show quick start
          </button>
        ) : (
          <>
            <h2>{hasModels ? 'Quick start' : 'How would you like to start?'}</h2>
            {hasModels && (
              <IconButton label="Hide quick start" onClick={toggle}>
                <X />
              </IconButton>
            )}
          </>
        )}
      </div>
      {!hidden && (
        <div className="start-grid">
          <a className="card start-action" href={'#/generate/' + project}>
            <span>
              <Sparkles />
            </span>
            <strong>Describe an idea</strong>
            <p>Use a sample prompt or your own words. Review the AI draft before saving.</p>
            <b>
              Generate a diagram <ArrowRight />
            </b>
          </a>
          <button className="card start-action" onClick={() => start(2)}>
            <span>
              <LayoutTemplate />
            </span>
            <strong>Learn with a template</strong>
            <p>Explore a working diagram and make it yours. Choose from {templates.length} examples.</p>
            <b>
              Choose a template <ArrowRight />
            </b>
          </button>
          <button className="card start-action" onClick={() => start(-1)}>
            <span>
              <MousePointer2 />
            </span>
            <strong>Draw from scratch</strong>
            <p>Start on a blank canvas. Drag in components and connect them yourself.</p>
            <b>
              Open a blank canvas <ArrowRight />
            </b>
          </button>
        </div>
      )}
    </section>
  )
}

export function CanvasGuide({
  nodes,
  edges,
  dirty,
  saved,
  close,
  showParts,
  showProperties,
  showTemplates,
  selected,
  explore,
}: {
  nodes: number
  edges: number
  dirty: boolean
  saved: boolean
  close: () => void
  showParts: () => void
  showProperties: () => void
  showTemplates: () => void
  selected: boolean
  explore: string
}) {
  const step = nodes < 2 ? 0 : !edges ? 1 : dirty ? 2 : saved ? 3 : selected ? 1 : 0
  const lessons = [
    nodes === 1
      ? ['Add a second component', 'Choose another component from the library so you can connect the two.']
      : nodes
        ? ['Explore a component', 'Select a box to see its name and technology. Drag it to move it.']
        : [
            'Add your first component',
            'Choose a client or service from the library, or start with a template.',
          ],
    edges
      ? ['Make a change', 'Rename the selected item in Properties or move a component on the canvas.']
      : [
          'Connect two components',
          'Inspect the source, choose a destination under Connect to and click Create connection.',
        ],
    [
      'Save your changes',
      'Choose Save version to keep a snapshot. Undo lets you revise an edit before saving.',
    ],
    ['Explore your saved design', 'Follow a request across your connections, one step at a time.'],
  ]
  return (
    <div className="canvas-guide row">
      <span className="guide-count">{step === 3 ? <Check /> : step + 1 + '/3'}</span>
      <div aria-live="polite">
        <strong>{lessons[step][0]}</strong>
        <p>{lessons[step][1]}</p>
      </div>
      <div className="row guide-actions">
        {!nodes && (
          <button className="btn small" onClick={showTemplates}>
            Templates
          </button>
        )}
        {step < 2 && (
          <button className="btn small" onClick={nodes >= 2 ? showProperties : showParts}>
            {nodes >= 2 ? 'Inspect' : 'Library'}
          </button>
        )}
        {step === 3 && !!edges && (
          <a className="btn small" href={explore}>
            Trace a request
          </a>
        )}
      </div>
      <IconButton label="Dismiss canvas guide" onClick={close}>
        <X />
      </IconButton>
    </div>
  )
}

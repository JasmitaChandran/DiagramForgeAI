import { useEffect, useRef } from 'react'
import type { Kind } from './graph'

export const componentTips: Record<Kind, string> = {
  CLIENT: 'Sends requests on behalf of a user or application.',
  API_GATEWAY: 'Routes incoming requests to backend services.',
  MICROSERVICE: 'Handles a specific business capability independently.',
  DATABASE: 'Stores and queries persistent application data.',
  CACHE: 'Keeps frequently used data close for faster access.',
  MESSAGE_BROKER: 'Delivers messages between producers and consumers.',
  LOAD_BALANCER: 'Distributes traffic across multiple instances.',
  AUTH_SERVICE: 'Verifies identities and manages access.',
  EXTERNAL_API: 'Connects your system to an outside service.',
  OBJECT_STORAGE: 'Stores files such as images and backups.',
  WORKER: 'Processes background tasks or queued messages.',
  CONTAINER: 'Packages an application with its runtime dependencies.',
  MONITORING: 'Tracks system health and performance.',
  CUSTOM: 'Represents a component you define.',
}

export const tips: Record<string, string> = {
  Undo: 'Reverse the last canvas edit.',
  Redo: 'Reapply the last edit you undid.',
  Duplicate: 'Copy the selected items on the canvas.',
  Delete: 'Remove the selected items from the diagram.',
  'Delete selection': 'Remove the selected items from this example.',
  'Group selection': 'Place selected components in a frame so they move together.',
  'Auto layout': 'Arrange components automatically using their connections.',
  'Snap to grid': 'Align components to the grid as you move them.',
  Minimap: 'Show or hide a small overview of the diagram.',
  'Export graph': 'Download the current diagram as JSON.',
  'Download PNG': 'Download the full diagram as a PNG image, including unsaved edits.',
  'Keyboard shortcuts': 'View shortcuts for editing the diagram.',
  'Fullscreen canvas': 'Hide the side panels to give the diagram more room.',
  'Exit fullscreen': 'Return to the standard view.',
  'Expand preview': 'View the example diagram in fullscreen.',
  'Component library': 'Show or hide the library on the left.',
  'Workspace menu': 'Open project navigation and architecture tools.',
  Inspector: 'Show or hide the panel on the right.',
  'Toggle panel': 'Expand or collapse the results and activity panel.',
  Components: 'Click or drag a component to add it to the diagram.',
  Templates: 'Browse ready-made architecture diagrams.',
  'Uploaded documents': 'Browse reference documents for this project.',
  'Project files': 'Switch between architectures in this project.',
  Properties: 'Inspect or edit the selected component or connection.',
  'AI assistant': 'Generate an architecture or propose changes with AI.',
  Recommendations: 'Review suggestions for improving this diagram.',
  'Change proposals': 'Inspect suggested changes before applying them.',
  'Source citations': 'See the evidence behind design choices.',
  'Decision history': 'Review the reasoning behind architecture decisions.',
  'Create connection': 'Link this component to the selected target.',
  'Zoom in': 'Enlarge the diagram.',
  'Zoom out': 'See more of the diagram.',
  'Fit view': 'Center the entire diagram in the available space.',
  'Reset preview': 'Restore the original example layout.',
  'Reset example': 'Discard local edits and restore the example.',
  'Add project': 'Create a project for diagrams and documents.',
  'List view': 'Show architectures in a list.',
  'Grid view': 'Display architectures as cards.',
  'Log out': 'End your current session.',
  Dashboard: 'Browse and manage your project architectures.',
  'Generate with AI': 'Turn requirements into a proposed diagram.',
  'Requirements compliance': 'Check project requirements against the saved graph and review fixes.',
  'Knowledge base': 'Upload and search project documents.',
  Workspace: 'Edit components and connections on the canvas.',
  'Modify with AI': 'Request changes and review their impact.',
  'Evidence changes': 'Check the design against documented delivery requirements.',
  'Version history': 'Browse snapshots, manage branches or restore a version.',
  'Decision records': 'Record design choices and their trade-offs.',
  Comparison: 'Compare two saved architecture versions.',
  'Health report': 'Check the design for risks and missing information.',
  'Architecture drift': 'Compare configuration files with the saved design.',
  'Request flows': 'Play through a workflow one interaction at a time.',
  'Failure simulation': 'Explore how a hypothetical outage affects the system.',
  Documentation: 'Preview and export documentation for a saved version.',
  Settings: 'Manage workspace preferences.',
}

// One top-layer tooltip stays clear of scrolling toolbars, dialogs and transformed graph nodes.
export function Tooltips() {
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const tip = ref.current!
    if (!tip.showPopover) return
    let active: HTMLElement | null = null
    let described: Element | null = null
    let timer: number
    function hide() {
      clearTimeout(timer)
      described?.removeAttribute('aria-describedby')
      described = null
      active = null
      tip.hidePopover()
    }
    function show(event: PointerEvent | FocusEvent) {
      if ('pointerType' in event && (event.pointerType === 'touch' || event.buttons)) return
      const target = event.target
      if (!(target instanceof Element)) return
      if (tip.contains(target)) {
        clearTimeout(timer)
        return
      }
      const keyboard = event.type === 'focusin'
      if (keyboard && !target.matches(':focus-visible')) return
      const anchor =
        target.closest<HTMLElement>('[data-tip]') ??
        (keyboard ? target.querySelector<HTMLElement>('.glyph-box[data-tip]') : null)
      if (!anchor) return
      if (anchor === active && tip.matches(':popover-open')) {
        clearTimeout(timer)
        return
      }
      hide()
      active = anchor
      timer = window.setTimeout(
        () => {
          if (!anchor.isConnected) return hide()
          const rect = anchor.getBoundingClientRect()
          tip.textContent = anchor.dataset.tip!
          described = keyboard ? target : anchor
          described.setAttribute('aria-describedby', tip.id)
          tip.showPopover()
          const { width, height } = tip.getBoundingClientRect()
          const x = rect.left + (rect.width - width) / 2
          const y = rect.bottom + height + 14 <= innerHeight ? rect.bottom + 7 : rect.top - height - 7
          tip.style.left = Math.max(7, Math.min(x, innerWidth - width - 7)) + 'px'
          tip.style.top = Math.max(7, y) + 'px'
        },
        keyboard ? 0 : 300,
      )
    }
    function leave(event: PointerEvent | FocusEvent) {
      if (!active) return
      const next = event.relatedTarget
      if (next instanceof Node && (active.contains(next) || tip.contains(next))) return
      clearTimeout(timer)
      timer = window.setTimeout(hide, 100)
    }
    function escape(event: KeyboardEvent) {
      if (event.key === 'Escape' && tip.matches(':popover-open')) {
        event.preventDefault()
        event.stopPropagation()
        hide()
      }
    }
    const controller = new AbortController()
    const opts = { capture: true, signal: controller.signal }
    document.addEventListener('pointerover', show, opts)
    document.addEventListener('pointerout', leave, opts)
    document.addEventListener('focusin', show, opts)
    document.addEventListener('focusout', leave, opts)
    document.addEventListener('keydown', escape, opts)
    document.addEventListener('pointerdown', hide, opts)
    document.addEventListener('click', hide, opts)
    document.addEventListener('scroll', hide, opts)
    window.addEventListener('resize', hide, opts)
    window.addEventListener('blur', hide, opts)
    return () => {
      controller.abort()
      hide()
    }
  }, [])
  return <div id="icon-help" ref={ref} popover="manual" role="tooltip" />
}

import { useEffect, useRef, type ReactNode, type ButtonHTMLAttributes } from 'react'
import { Moon, Sun, X, AlertTriangle, LoaderCircle, RefreshCw, LockKeyhole } from 'lucide-react'
import { useApp, set, preference, message } from './state'
import { tips } from './Tooltips'

export function Logo() {
  return (
    <a href="#/" className="logo">
      <img width="32" height="32" src="/mark.svg" alt="" />
      DiagramForge<span>AI</span>
    </a>
  )
}
export function IconButton({
  label,
  children,
  className = '',
  ...props
}: { label: string } & ButtonHTMLAttributes<HTMLButtonElement>) {
  return (
    <button
      className={'icon-btn ' + className}
      data-tip={tips[label] || label}
      aria-label={label}
      type="button"
      {...props}
    >
      {children}
    </button>
  )
}
export function Theme() {
  const dark = useApp((s) => s.dark)
  return (
    <IconButton
      label={'Use ' + (dark ? 'light' : 'dark') + ' theme'}
      onClick={() => preference('dark', !dark)}
    >
      {dark ? <Sun /> : <Moon />}
    </IconButton>
  )
}
export function Modal({
  heading,
  close,
  children,
}: {
  heading: string
  close: () => void
  children: ReactNode
}) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const el = ref.current!
    el.showModal()
    el.querySelector('input')?.focus()
    return () => el.close()
  }, [])
  return (
    <dialog
      ref={ref}
      aria-label={heading}
      onCancel={(e) => {
        e.preventDefault()
        close()
      }}
      onClick={(e) => {
        if (e.target === ref.current) close()
      }}
    >
      <div className="modal-body">
        <div className="row spread">
          <h2>{heading}</h2>
          <IconButton label="Close dialog" onClick={close}>
            <X />
          </IconButton>
        </div>
        {children}
      </div>
    </dialog>
  )
}
export function Feedback() {
  const toast = useApp((s) => s.toast),
    q = useApp((s) => s.question)
  const reply = (v: boolean) => {
    set({ question: null })
    q?.done(v)
  }
  return (
    <>
      {toast && (
        <div className="toast row" role="status">
          {toast}
          <IconButton label="Dismiss" onClick={() => set({ toast: '' })}>
            <X />
          </IconButton>
        </div>
      )}
      {q && (
        <Modal heading={q.action + '?'} close={() => reply(false)}>
          <p>{q.text}</p>
          <div className="row end">
            <button className="btn" onClick={() => reply(false)}>
              Cancel
            </button>
            <button className="btn danger" onClick={() => reply(true)}>
              {q.action}
            </button>
          </div>
        </Modal>
      )}
    </>
  )
}
export function Busy({ text = 'Loading…' }: { text?: string }) {
  return (
    <div className="busy row" role="status">
      <LoaderCircle className="animate-spin" />
      {text}
    </div>
  )
}
export function Failure({ error, retry }: { error: unknown; retry?: () => void }) {
  return (
    <div className="failure" role="alert">
      <AlertTriangle />
      {message(error)}
      {retry && (
        <button className="btn small" onClick={retry}>
          <RefreshCw />
          Retry
        </button>
      )}
    </div>
  )
}
export function Unavailable({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div className="empty">
      <LockKeyhole />
      <h3>{name}</h3>
      <span className="tag">Unavailable</span>
      <p>{children}</p>
    </div>
  )
}

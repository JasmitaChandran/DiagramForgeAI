import { useEffect, useState } from 'react'
import { cache, useApp } from './state'
import { title } from './graph'
import { Busy } from './common'

type Progress = { seq: number; state: string; stage?: string; changedAt: string }

// Authenticated SSE cannot use EventSource's URL-only constructor.
// Replay from the beginning when the user reopens the panel.
export function Activity({ path, id, kind = 'Analysis' }: { path: string; id: string; kind?: string }) {
  const token = useApp((s) => s.session?.accessToken)
  const [steps, append] = useState<Progress[]>([])
  const [failed, fail] = useState(false)
  const [attempt, retry] = useState(0)
  useEffect(() => {
    if (!token) return
    const abort = new AbortController()
    async function follow() {
      let last = 0
      while (!abort.signal.aborted) {
        const response = await fetch('/api/v1' + path + '/' + id + '/events', {
          headers: {
            Authorization: 'Bearer ' + token,
            Accept: 'text/event-stream',
            'Last-Event-ID': String(last),
          },
          signal: abort.signal,
        })
        if (!response.ok || !response.body) throw Error('Stream unavailable')
        const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
        let buffer = ''
        try {
          for (;;) {
            const part = await reader.read()
            if (part.done) break
            buffer += part.value
            const lines = buffer.split('\n')
            buffer = lines.pop()!
            for (const line of lines) {
              if (!line.startsWith('data:')) continue
              const step: Progress = JSON.parse(line.slice(5))
              if (step.seq <= last) continue
              last = step.seq
              append((rows) => rows.concat(step))
              if (['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(step.state)) {
                void cache.invalidateQueries({ queryKey: [path, id] })
                return
              }
            }
          }
        } finally {
          await reader.cancel()
        }
        if (!last) throw Error('No progress received')
      }
    }
    append([])
    fail(false)
    follow().catch(() => {
      if (!abort.signal.aborted) fail(true)
    })
    return () => abort.abort()
  }, [token, path, id, attempt])
  return (
    <div className="history">
      <small>
        {kind} job · {id}
      </small>
      {steps.map((step) => (
        <div className="row" key={step.seq}>
          <code>{new Date(step.changedAt).toLocaleTimeString()}</code>
          <span className="tag">{title(step.stage || step.state)}</span>
        </div>
      ))}
      {failed ? (
        <div role="alert">
          Activity stream unavailable.{' '}
          <button className="text-link" onClick={() => retry(attempt + 1)}>
            Reconnect
          </button>
        </div>
      ) : (
        !steps.length && <Busy />
      )}
    </div>
  )
}

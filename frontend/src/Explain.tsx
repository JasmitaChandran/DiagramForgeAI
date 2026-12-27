import { useMutation, useQuery } from '@tanstack/react-query'
import { Sparkles } from 'lucide-react'
import { base, api, cache } from './state'
import { title, type Architecture } from './graph'
import { Failure } from './common'
import { Activity } from './Activity'
import './assessment.css'

type Job = {
  id: string
  state: string
  failure?: string
  result?: { model: string; advice: { explanation: string; improvement: string } }
}
export function Explain({ model, request }: { model: Architecture; request: Record<string, unknown> }) {
  const path = base(model.projectId) + '/jobs'
  const submit = useMutation({
    mutationFn: () => api<Job>(path + '/explain', 'POST', { architectureId: model.id, ...request }),
    onSuccess: (job) => cache.setQueryData([path, job.id], job),
  })
  const id = submit.data?.id
  if (id) return <Advice path={path} id={id} retry={submit.reset} />
  return (
    <div className="explain-action">
      <button
        className="text-link row"
        type="button"
        disabled={submit.isPending}
        onClick={() => submit.mutate()}
      >
        <Sparkles />
        Explain with local AI
      </button>
      {submit.error && <Failure error={submit.error} />}
    </div>
  )
}

function Advice({ path, id, retry }: { path: string; id: string; retry: () => void }) {
  const job = useQuery({
    queryKey: [path, id],
    queryFn: () => api<Job>(path + '/' + id),
    enabled: !!id,
    refetchInterval: (q) => (['QUEUED', 'RUNNING'].includes(q.state.data?.state || '') ? 4000 : false),
  })
  const data = job.data
  if (id && data?.result?.advice)
    return (
      <div className="assessment-advice" aria-live="polite">
        <strong>AI interpretation · {data.result.model}</strong>
        <p>{data.result.advice.explanation}</p>
        <p>{data.result.advice.improvement}</p>
        <small>Check this suggestion against your operating context.</small>
      </div>
    )
  if (id && !job.error && (!data || ['QUEUED', 'RUNNING'].includes(data.state)))
    return (
      <div role="status">
        Preparing an optional explanation…
        <details>
          <summary>Job activity</summary>
          <Activity path={path} id={id} kind="Explanation" />
        </details>
      </div>
    )
  return (
    <div className="explain-action">
      <button className="text-link" type="button" onClick={retry}>
        Dismiss
      </button>
      {data?.failure && (
        <small role="status">
          AI explanation unavailable · {title(data.failure)}. The deterministic results are unchanged.
        </small>
      )}
      {job.error && <Failure error={job.error} />}
    </div>
  )
}

import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { api, base } from './state'
import { Busy, Failure } from './common'
type Match = { architectureId: string; decisionId: string; versionId: string; title: string; excerpt: string }
export default function DecisionIndex({ project }: { project: string }) {
  const [query, search] = useState('')
  const data = useQuery({
    queryKey: ['decision-index', project, query],
    queryFn: () => api<Match[]>(base(project) + '/documents/decisions', 'POST', { query, topK: 20 }),
    staleTime: 0,
  })
  return (
    <details className="card decision-index">
      <summary>Accepted decisions · project index</summary>
      <form
        className="row"
        onSubmit={(e) => {
          e.preventDefault()
          const next = String(new FormData(e.currentTarget).get('q'))
          if (next === query) void data.refetch()
          else search(next)
        }}
      >
        <input
          name="q"
          aria-label="Search indexed decisions"
          maxLength={1000}
          placeholder="Search accepted decisions"
        />
        <button className="btn">Find decisions</button>
      </form>
      <small>Up to 20 results from main branches. Recent changes can take a moment to appear.</small>
      {data.error ? (
        <Failure error={data.error} />
      ) : !data.data ? (
        <Busy />
      ) : !data.data.length ? (
        <p>No indexed decisions found.</p>
      ) : (
        data.data.map((d) => (
          <article key={d.architectureId + d.decisionId}>
            <a className="text-link" href={'#/decisions/' + project + '/' + d.architectureId}>
              {d.title}
            </a>
            <p>{d.excerpt}</p>
          </article>
        ))
      )}
    </details>
  )
}

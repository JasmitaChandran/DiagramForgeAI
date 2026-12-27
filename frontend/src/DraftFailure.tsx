import { title } from './graph'

export type DraftIssue = { stage: string; attempt: number; code: string; path: string; message: string }

function suggestion(issue: DraftIssue) {
  if (issue.stage === 'REQUIREMENTS') return 'Use one short sentence per requirement.'
  switch (issue.code) {
    case 'MISSING_ENDPOINT':
    case 'DUPLICATE_KEY':
    case 'DUPLICATE_NAME':
    case 'DUPLICATE_LINK':
    case 'INVALID_KEY':
    case 'SELF_LINK':
      return 'Give each component a unique name and list each connection once using those names.'
    case 'UNKNOWN_CITATION':
      return 'Check the indexed documents in Knowledge base and describe the requirement in your own words.'
    case 'MISSING_ASYNC_LINK':
      return 'Name the producer, message broker and consumer for asynchronous delivery.'
    default:
      return 'Try a shorter description of the main flow, then add supporting services in the editor.'
  }
}

export function DraftFailure({ issues }: { issues?: DraftIssue[] }) {
  const last = issues?.at(-1)
  return (
    <section className="card column draft-failure" role="alert">
      <strong>
        {last?.stage === 'REQUIREMENTS' ? 'Requirement classification' : 'Architecture draft'} failed
        validation. No architecture was created.
      </strong>
      {last ? (
        <>
          <p>{last.message}</p>
          <p>{suggestion(last)}</p>
          <details>
            <summary>Validation details</summary>
            {issues?.map((issue) => (
              <p key={issue.attempt}>
                <strong>
                  {title(issue.stage)} · {issue.attempt === 1 ? 'Initial draft' : 'Repair'}
                </strong>
                <br />
                <code>
                  {issue.path} · {issue.code}
                </code>
                <br />
                {issue.message}
              </p>
            ))}
          </details>
        </>
      ) : (
        <p>This job has no recorded validation details. Submit a new request to run the latest checks.</p>
      )}
    </section>
  )
}

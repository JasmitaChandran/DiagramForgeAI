// Local-only k6 OSS benchmark. Run on a disposable stack. Creates synthetic accounts and projects.
import http from 'k6/http'
import { check, fail } from 'k6'
import { Trend } from 'k6/metrics'

const port = __ENV.WEB_PORT || '5173'
if (!/^[1-9]\d{0,4}$/.test(port)) throw Error('Invalid local web port')
const base = 'http://127.0.0.1:' + port + '/api/v1'
const seed = JSON.parse(open('../demo-data/orders.json'))
const measures = Object.fromEntries(
  ['list', 'head', 'audit', 'simulate'].map((k) => [k, new Trend('df_' + k, true)]),
)
export const options = {
  scenarios: { reads: { executor: 'per-vu-iterations', vus: 4, iterations: 20, maxDuration: '2m' } },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max', 'count'],
  thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'] },
}

function request(name, path, token, body, expected = 200, verify = () => true) {
  const headers = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = 'Bearer ' + token
  const result = http.request(body ? 'POST' : 'GET', base + path, body ? JSON.stringify(body) : null, {
    headers,
    tags: { name },
    redirects: 0,
    timeout: '10s',
  })
  if (!check(result, { [name]: (r) => r.status === expected && verify(r.json()) }))
    fail(name + ' failed (' + result.status + ')')
  if (measures[name]) measures[name].add(result.timings.duration)
  return result.json()
}

export function setup() {
  return Array.from({ length: 4 }, () => {
    const token = request(
      'register',
      '/auth/register',
      null,
      {
        email: crypto.randomUUID() + '@example.invalid',
        password: crypto.randomUUID() + crypto.randomUUID(),
      },
      201,
    ).accessToken
    const project = request('create', '/projects', token, { name: 'Synthetic k6 checkout' }, 201)
    const list = '/projects/' + project.id + '/architectures'
    const graph = request('import', list + '/import', token, seed, 201)
    const path = list + '/' + graph.id
    const versionId = graph.version.id
    request('warm', path + '/audit', token, { versionId })
    return { token, list, path, versionId }
  })
}

export default function (users) {
  const { token, list, path, versionId } = users[__VU - 1]
  request('list', list, token, null, 200, (rows) => rows.length === 1)
  request('head', path, token, null, 200, (data) => data.version.id === versionId)
  request(
    'audit',
    path + '/audit',
    token,
    { versionId },
    200,
    (data) => data.versionId === versionId && data.results.length >= 15,
  )
  request(
    'simulate',
    path + '/simulate',
    token,
    {
      versionId,
      scenario: { kind: 'DATABASE_OUTAGE', targetId: seed.graph.nodes[1].id },
    },
    200,
    (data) =>
      data.runs[0].versionId === versionId && data.runs[0].nodes.some((n) => n.state === 'UNAVAILABLE'),
  )
}

export function handleSummary(data) {
  const keys = [
    'checks',
    'http_req_failed',
    'iterations',
    'http_reqs',
    ...Object.keys(measures).map((k) => 'df_' + k),
  ]
  const report = Object.fromEntries(keys.map((k) => [k, data.metrics[k]?.values]))
  return { stdout: JSON.stringify(report, null, 2) + '\n' }
}

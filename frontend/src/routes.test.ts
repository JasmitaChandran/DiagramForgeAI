import { expect, it } from 'vitest'
import { blank, component, connection, template } from './graph'
import { reachable } from './routes'

it('suggests distinct routes to the cache and database using saved links', () => {
  const graph = template(2)
  const [browser, , cache, db] = graph.nodes
  const paths = reachable(graph, browser.id)
  expect(paths.get(cache.id)).toEqual([graph.edges[0], graph.edges[1]])
  expect(paths.get(db.id)).toEqual([graph.edges[0], graph.edges[2]])
  expect(reachable(graph, db.id).size).toBe(0)
})
it('terminates on cycles, choosing the shortest route and first parallel connection', () => {
  const graph = template(2)
  const [browser, app, , db] = graph.nodes
  const direct = connection(browser.id, db)
  graph.edges.push(connection(app.id, browser), direct, connection(browser.id, db))
  const paths = reachable(graph, browser.id)
  expect(paths.has(browser.id)).toBe(false)
  expect(paths.get(db.id)).toEqual([direct])
})
it('respects the service limit of 40 steps', () => {
  const graph = blank()
  for (let i = 0; i < 42; i++) {
    const n = component('MICROSERVICE', { x: 0, y: i })
    if (i) graph.edges.push(connection(graph.nodes[i - 1].id, n))
    graph.nodes.push(n)
  }
  expect(reachable(graph, graph.nodes[0].id).size).toBe(40)
})

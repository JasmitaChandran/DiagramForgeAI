import { test, expect, type Page } from '@playwright/test'
import { readFile, writeFile } from 'node:fs/promises'
import type { Graph } from '../src/graph'

const input =
  'Design a notification management system that supports email, SMS and push notifications using asynchronous message processing.'
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })

test('a rejected draft shows both validation attempts and keeps the request editable', async ({ page }) => {
  await page.goto('/')
  await button(page, 'Try demo').click()
  await button(page, 'Workspace menu').click()
  await page.getByRole('link', { name: 'Project dashboard' }).click()
  await page.getByRole('link', { name: 'Generate with AI' }).click()
  const id = 'fe06d8d7-254b-40fb-9fab-a03b26539355'
  const job = {
    id,
    state: 'FAILED',
    failure: 'INVALID_DRAFT',
    result: null,
    diagnostics: [
      {
        stage: 'GENERATION',
        attempt: 1,
        path: '$.nodes[0].type',
        code: 'SCHEMA_MISMATCH',
        message: 'Use a supported value from the schema.',
      },
      {
        stage: 'GENERATION',
        attempt: 2,
        path: '$.edges[3].to',
        code: 'MISSING_ENDPOINT',
        message: 'A connection refers to a missing component.',
      },
    ],
  }
  await page.route('**/jobs', (route) => route.fulfill({ json: job }))
  await page.route('**/jobs/' + id, (route) => route.fulfill({ json: job }))
  await page.route('**/jobs/' + id + '/events', (route) =>
    route.fulfill({
      contentType: 'text/event-stream',
      body: 'data: {"seq":1,"state":"FAILED","changedAt":"2026-01-01T00:00:00Z"}\n\n',
    }),
  )
  await page.getByLabel('System requirements').fill(input)
  await button(page, 'Generate proposal').click()
  const alert = page.getByRole('alert')
  await expect(alert).toContainText('A connection refers to a missing component.')
  await alert.getByText('Validation details').click()
  await expect(alert).toContainText('$.nodes[0].type')
  await expect(alert).toContainText('$.edges[3].to')
  await expect(button(page, 'Approve and save')).toHaveCount(0)
  await button(page, 'New request').click()
  await expect(page.getByLabel('System requirements')).toHaveValue(input)
})

test('ShopSphere with indexed business requirements generates a reviewable graph', async ({ page }) => {
  test.skip(process.env.E2E_OLLAMA !== 'true', 'Requires the local chat and embedding models')
  test.setTimeout(390000)
  await page.goto('/')
  await button(page, 'Try demo').click()
  await button(page, 'Workspace menu').click()
  await page.getByRole('link', { name: 'Project dashboard' }).click()
  await page.getByRole('link', { name: 'Knowledge base' }).click()
  await button(page, 'Upload document').click()
  await page.getByLabel('Document title').fill('ShopSphere Business Requirements')
  await page.getByLabel('Content', { exact: true }).fill(`ShopSphere Business Requirements

1. Customer Management

Customers must be able to register and log in securely.

2. Order Management

Customers must be able to place orders.
Order information must be stored permanently.
Customers must be able to retrieve their order history.

3. Payment Management

The application must support online payments.
Duplicate payment processing must be prevented.

4. Notification Management

Customers must receive email, SMS and push notifications
when an order is successfully placed.

Notifications must be delivered asynchronously.

5. Reliability

Failed notification delivery must be retried three times.

Messages that still fail after three retries must be
moved to a dead-letter queue.

Notification failures must not prevent order creation.

6. Technology Requirements

All backend application services must use Java Spring Boot.

PostgreSQL must be used for permanent relational storage.

All infrastructure must use open-source technologies.

7. Security

All external communication must use HTTPS.
Customer passwords must be securely hashed.
Sensitive customer information must not appear in logs.

8. Performance

Frequently accessed order information should be cached.`)
  await button(page, 'Upload and index').click()
  await expect(page.getByText('Indexed', { exact: true })).toBeVisible({ timeout: 60000 })
  await page.getByRole('link', { name: 'Generate with AI' }).click()
  await page.getByLabel('System requirements').fill(`Design an e-commerce platform named ShopSphere.

The application should support:

1. Customer registration and authentication.
2. Order creation and order history.
3. Online payment processing.
4. Asynchronous email, SMS and push notifications.
5. Reliable message delivery.

Include a web client, API gateway, Order Service,
Payment Service, Notification Service, a message
broker and appropriate databases.

Use RabbitMQ for asynchronous messaging.

Follow the uploaded ShopSphere business requirements.

Keep the architecture simple and avoid unnecessary
microservices.`)
  await page.getByLabel('Architecture style').selectOption('MICROSERVICES')
  await button(page, 'Generate proposal').click()
  const alert = page.locator('.generation [role=alert]')
  await expect(button(page, 'Approve and save').or(alert)).toBeVisible({ timeout: 310000 })
  await expect(alert).toHaveCount(0)
  const download = page.waitForEvent('download')
  await button(page, 'Proposal JSON').click()
  const proposal = JSON.parse(await readFile(await (await download).path(), 'utf8'))
  expect(proposal.context.status).toBe('RETRIEVED')
  expect(proposal.style).toBe('MICROSERVICES')
  expect(proposal.graph.nodes.length).toBeGreaterThan(1)
  const graph: Graph = proposal.graph
  const brokers = new Set(graph.nodes.filter((n) => n.componentType === 'MESSAGE_BROKER').map((n) => n.id))
  expect(
    graph.edges.some(
      (e) =>
        ['ASYNCHRONOUS', 'EVENT_DRIVEN'].includes(e.communicationType) &&
        (brokers.has(e.sourceNodeId) || brokers.has(e.targetNodeId)),
    ),
  ).toBe(true)
  await expect(page.locator('.proposal-board .react-flow__node')).toHaveCount(proposal.graph.nodes.length)
  await expect(page.locator('.proposal-board .react-flow__edge-path')).toHaveCount(
    proposal.graph.edges.length,
  )
  console.log(
    'ShopSphere',
    proposal.graph.nodes.length,
    'components,',
    proposal.graph.edges.length,
    'connections,',
    proposal.calls.length,
    'model calls',
  )
})

test('real local inference, proposal review, approval and editor persistence', async ({ page }) => {
  test.skip(process.env.E2E_OLLAMA !== 'true', 'Requires an enabled local model and the gateway')
  test.setTimeout(390000)
  const errors: string[] = []
  page.on('pageerror', (e) => errors.push(e.message))
  await page.goto('/')
  await button(page, 'Try demo').click()
  await button(page, 'Workspace menu').click()
  await page.getByRole('link', { name: 'Project dashboard' }).click()
  await page.getByRole('link', { name: 'Generate with AI' }).click()
  await page.getByLabel('System requirements').fill(input)
  await page.getByLabel('Architecture style').selectOption('EVENT_DRIVEN')
  let imports = 0
  page.on('request', (request) => {
    if (request.url().endsWith('/import')) imports++
  })
  await button(page, 'Generate proposal').click()
  await expect(
    page.getByText('Succeeded', { exact: true }).or(page.locator('.generation [role=alert]')),
  ).toBeVisible({ timeout: 340000 })
  await expect(page.locator('.generation [role=alert]')).toHaveCount(0)
  await expect(button(page, 'Approve and save')).toBeVisible()
  const download = page.waitForEvent('download')
  await button(page, 'Proposal JSON').click()
  const raw = await readFile(await (await download).path(), 'utf8')
  const { graph }: { graph: Graph } = JSON.parse(raw)
  expect(graph.nodes.length).toBeGreaterThan(1)
  expect(graph.edges.some((e) => ['ASYNCHRONOUS', 'EVENT_DRIVEN'].includes(e.communicationType))).toBeTruthy()
  for (const channel of ['email', 'sms', 'push']) expect(raw.toLowerCase()).toContain(channel)
  await writeFile('test-results/notification.json', raw)
  const rendered = async (area: string) => {
    const nodes = page.locator(area + ' .react-flow__node')
    await expect(nodes).toHaveCount(graph.nodes.length)
    await expect(page.locator(area + ' .react-flow__edge-path')).toHaveCount(graph.edges.length)
    for (const n of graph.nodes)
      await expect(page.locator(area + ' [data-id="' + n.id + '"] .tile strong')).toHaveText(n.displayName)
    for (const edge of graph.edges) {
      const path = page.locator(area + ' [data-id="' + edge.id + '"] .react-flow__edge-path')
      await expect(path).toHaveAttribute('d', /^M/)
    }
  }
  await rendered('.proposal-board')
  const png = page.waitForEvent('download')
  await button(page, 'Download PNG').click()
  expect((await png).suggestedFilename()).toMatch(/-proposal\.png$/)
  expect(imports).toBe(0)
  await page.screenshot({ path: 'test-results/generation-review.png' })
  await button(page, 'Approve and save').click()
  await expect(page.getByRole('dialog')).toBeVisible()
  expect(imports).toBe(0)
  await button(page, 'Create architecture').click()
  await rendered('.editor')
  expect(imports).toBe(1)
  await page.reload()
  await rendered('.editor')
  await page.screenshot({ path: 'test-results/generated-workspace.png' })
  expect(errors).toEqual([])
})

test('only the owner can cancel, and retrieval uses indexed project excerpts', async ({ request }) => {
  test.skip(process.env.E2E_OLLAMA !== 'true', 'Requires an enabled local model and the gateway')
  test.setTimeout(390000)
  const { randomUUID } = await import('node:crypto')
  const register = async () => {
    const response = await request.post('/api/v1/auth/register', {
      data: { email: randomUUID() + '@example.invalid', password: randomUUID() + randomUUID() },
    })
    expect(response.status()).toBe(201)
    return { Authorization: 'Bearer ' + (await response.json()).accessToken }
  }
  const headers = await register(),
    foreign = await register()
  const project = await request.post('/api/v1/projects', { headers, data: { name: 'Notification evidence' } })
  const path = '/api/v1/projects/' + (await project.json()).id
  const document = await request.post(path + '/documents', {
    headers,
    data: {
      title: 'Queue decision',
      content:
        'Our notification system routes asynchronous email, SMS and push notifications through RabbitMQ.',
    },
  })
  expect(document.status()).toBe(202)
  const doc = await document.json()
  await expect
    .poll(async () => (await (await request.get(path + '/documents/' + doc.id, { headers })).json()).state, {
      timeout: 15000,
    })
    .toBe('INDEXED')
  async function submit() {
    const result = await request.post(path + '/jobs', {
      headers,
      data: { kind: 'GENERATION', style: 'EVENT_DRIVEN', prompt: input },
    })
    expect(result.status()).toBe(202)
    return path + '/jobs/' + (await result.json()).id
  }
  const first = await submit()
  await expect.poll(async () => (await (await request.get(first, { headers })).json()).state).toBe('RUNNING')
  expect((await request.delete(first, { headers: foreign })).status()).toBe(404)
  expect((await request.get(first + '/events', { headers: foreign })).status()).toBe(404)
  for (let i = 0; i < 2; i++)
    expect((await (await request.delete(first, { headers })).json()).state).toBe('CANCELLED')
  expect(await (await request.get(first + '/events', { headers })).text()).toContain('CANCELLED')
  const next = await submit()
  const read = async (url: string) => (await request.get(url, { headers })).json()
  await expect
    .poll(async () => (await read(next)).state, { timeout: 330000, intervals: [1000, 2000, 4000] })
    .toMatch(/SUCCEEDED|FAILED/)
  const job = await read(next)
  expect(job.failure).toBeNull()
  expect(job.result.context.status).toBe('RETRIEVED')
  expect(job.result.context.sources).toMatchObject([
    { documentId: doc.id, excerpt: doc.content, documentRevision: '1' },
  ])
  expect((await request.delete(next, { headers })).status()).toBe(409)
  expect((await read(first)).state).toBe('CANCELLED')
  expect(await read(path + '/architectures')).toEqual([])
})

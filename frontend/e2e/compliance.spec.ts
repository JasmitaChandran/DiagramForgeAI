import { test, expect } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { template } from '../src/graph'

test('single default RAG job, prompt fallback, draft fix and explicit creation', async ({ page }) => {
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  await page.goto('/')
  await button('Try demo').click()
  await button('Workspace menu').click()
  await page.getByRole('link', { name: 'Project dashboard' }).click()
  await expect(page.getByRole('link', { name: 'RAG comparison' })).toHaveCount(0)
  await page.getByRole('link', { name: 'Generate with AI' }).click()
  const requests: unknown[] = []
  let imports = 0
  page.on('request', (r) => {
    if (r.url().endsWith('/import')) imports++
  })
  const id = randomUUID()
  const job = {
    id,
    state: 'SUCCEEDED',
    result: {
      name: 'Ride booking',
      model: 'test',
      promptVersion: 'test',
      style: 'MONOLITH',
      summary: 'Test ride',
      requirements: { functional: ['Must use Kafka.'], nonFunctional: [] },
      graph: template(2),
      context: { status: 'NO_MATCH', sources: [] },
      calls: [],
      assumptions: [],
      risks: [],
    },
  }
  await page.route('**/jobs', (route) => {
    requests.push(route.request().postDataJSON())
    return route.fulfill({ json: job })
  })
  await page.route('**/jobs/' + id, (route) => route.fulfill({ json: job }))
  await page.route('**/jobs/' + id + '/events', (route) =>
    route.fulfill({
      contentType: 'text/event-stream',
      body: 'data: {"seq":1,"state":"SUCCEEDED","changedAt":"2026-01-01T00:00:00Z"}\n\n',
    }),
  )
  await page.getByLabel('System requirements').fill('Design ride booking. Must use Kafka.')
  await button('Generate proposal').click()
  await expect(page.getByText(/No matching indexed evidence/)).toBeVisible()
  await button('Review fix').click()
  await button('Apply to draft').click()
  await expect(page.locator('.proposal-board .tile')).toHaveCount(5)
  await expect(button('Satisfied 1')).toBeVisible()
  expect(imports).toBe(0)
  await button('Approve and save').click()
  await button('Create architecture').click()
  await expect(page.locator('.editor .tile')).toHaveCount(5)
  expect(imports).toBe(1)
  expect(requests).toEqual([expect.objectContaining({ kind: 'GENERATION', rag: true })])
})

test('indexed source to reviewed version, cancel, approve, recheck and reload', async ({ page }) => {
  test.setTimeout(90000)
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const link = (name: string) => page.getByRole('link', { name, exact: true })
  await page.goto('/')
  await button('Try demo').click()
  await button('Workspace menu').click()
  await link('Knowledge base').click()
  await button('Upload document').click()
  await page.locator('input[type=file]').setInputFiles({
    name: 'requirements.md',
    mimeType: 'text/markdown',
    buffer: Buffer.from('# Messaging\nApache Kafka must be used. RabbitMQ must not be used.'),
  })
  await button('Upload and index').click()
  await expect(page.getByText('Indexed', { exact: true })).toBeVisible({ timeout: 40000 })
  let commits = 0,
    jobs = 0
  page.on('request', (r) => {
    if (r.method() !== 'POST') return
    if (r.url().endsWith('/commits')) commits++
    if (r.url().endsWith('/jobs')) jobs++
  })
  await link('Requirements compliance').click()
  await expect(button('Conflict 2')).toBeVisible()
  await button('requirements.md · v1').first().click()
  await expect(page.getByRole('dialog')).toContainText('Apache Kafka must be used.')
  await button('Close dialog').click()
  await button('Review fix').click()
  await button('Cancel').click()
  expect(commits).toBe(0)
  await button('Review fix').click()
  await expect(page.getByRole('dialog')).toContainText('RabbitMQ → Kafka')
  // A changed source set invalidates the open review before any commit.
  await page.route(
    '**/documents/search',
    (route) => route.fulfill({ json: { hits: [], mode: 'LEXICAL', latencyMs: 1 } }),
    { times: 1 },
  )
  await button('Approve and save version').click()
  await expect(page.getByRole('dialog')).toContainText('The evidence changed')
  expect(commits).toBe(0)
  await button('Cancel').click()
  await button('Review fix').click()
  await button('Approve and save version').click()
  await expect(button('Satisfied 2')).toBeVisible()
  await page.reload()
  await expect(button('Satisfied 2')).toBeVisible()
  await expect(page.getByText(/main · v2/)).toBeVisible()
  expect(commits).toBe(1)
  expect(jobs).toBe(0)
})

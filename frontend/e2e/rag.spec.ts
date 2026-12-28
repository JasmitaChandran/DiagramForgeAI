import { expect, test } from '@playwright/test'
import { writeFile } from 'node:fs/promises'

test('real hybrid evidence, single generation, clickable excerpts and revision-safe changes', async ({
  page,
}) => {
  test.skip(process.env.E2E_OLLAMA !== 'true', 'Requires local MiniLM and Qwen')
  test.setTimeout(420000)
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const link = (name: string) => page.getByRole('link', { name, exact: true })
  const text = 'The notification platform must use asynchronous message delivery with three retry attempts.'
  const prompt =
    'Design a notification management system that supports email, SMS and push notifications using asynchronous message processing.'
  const results = new Map()
  const errors: string[] = []
  page.on('pageerror', (e) => errors.push(e.message))
  page.on('response', async (r) => {
    if (r.request().method() === 'GET' && /\/jobs\/[a-f0-9-]+$/.test(r.url()) && r.ok()) {
      const j = await r.json()
      if (j.result) results.set(j.id, j.result)
    }
  })
  await page.goto('/')
  await button('Try demo').click()
  await button('Workspace menu').click()
  await link('Project dashboard').click()
  await link('Knowledge base').click()
  await button('Upload document').click()
  await page.locator('input[type=file]').setInputFiles({
    name: 'delivery.md',
    mimeType: 'text/markdown',
    buffer: Buffer.from('# Delivery guarantees\n' + text),
  })
  await button('Upload and index').click()
  await expect(page.getByText('Indexed', { exact: true })).toBeVisible({ timeout: 40000 })
  await page.getByLabel('Search project evidence').fill('asynchronous delivery')
  await button('Search evidence').click()
  await button('D1 · delivery.md').click()
  await expect(page.getByRole('dialog').locator('pre')).toContainText(text)
  await button('Close dialog').click()
  await page.screenshot({ path: 'test-results/knowledge.png' })
  await link('Generate with AI').click()
  await page.getByLabel('System requirements').fill(prompt)
  await button('Generate proposal').click()
  await expect(button('Approve and save')).toBeVisible({ timeout: 300000 })
  await expect(page.getByRole('heading', { name: 'Requirements compliance' })).toBeVisible()
  expect(results.size).toBe(1)
  const withDocs = Array.from(results.values())[0]
  expect(withDocs.context.status).toBe('RETRIEVED')
  expect(withDocs.context.sources[0].excerpt).toContain(text)
  const broker = withDocs.graph.nodes.find(
    (n: { componentType: string }) => n.componentType === 'MESSAGE_BROKER',
  )
  expect(broker.evidenceReferences[0].chunkId).toBe(withDocs.context.sources[0].chunkId)
  expect(broker.configuration.technologyBasis).toBe('AI_RECOMMENDATION')
  expect(
    withDocs.graph.edges.some(
      (e: { retryPolicy?: { maxAttempts: number } }) => e.retryPolicy?.maxAttempts === 4,
    ),
  ).toBe(true)
  for (const decision of withDocs.graph.decisions) {
    for (const ref of decision.evidenceReferences)
      expect(ref.chunkId).toEqual(withDocs.context.sources[0].chunkId)
  }
  expect(
    withDocs.graph.decisions.find((d: { title: string }) => d.title === 'Asynchronous delivery and retries')
      .evidenceReferences[0].chunkId,
  ).toEqual(withDocs.context.sources[0].chunkId)
  await writeFile('test-results/rag-generation.json', JSON.stringify({ prompt, withDocs }, null, 2) + '\n')
  await page.screenshot({ path: 'test-results/requirements-compliance.png', fullPage: true })
  await button('D1 · delivery.md').click()
  await expect(page.getByRole('dialog').locator('pre')).toContainText(text)
  await button('Close dialog').click()
  await page.getByRole('button', { name: 'All tools', exact: true }).click()
  await link('Evidence changes').click()
  await page.getByLabel('Ask local AI to review the change').check()
  await button('Find supported changes').click()
  await expect(button('Review source').or(page.getByRole('alert'))).toBeVisible({ timeout: 120000 })
  await expect(page.getByRole('alert')).toHaveCount(0)
  await button('Review source').click()
  const review = Array.from(results.values()).find((r) => r.evidence)
  expect(review.evidence.chunkId).toBe(withDocs.context.sources[0].chunkId)
  expect(review.target.retry.maxAttempts).toBe(4)
  expect(review.risk).not.toMatch(/maxAttempts|exceeds/)
  await writeFile('test-results/rag-review.json', JSON.stringify(review, null, 2) + '\n')
  await expect(page.getByRole('dialog').locator('pre')).toContainText(text)
  await button('Close dialog').click()
  await button('Approve evidence changes').click({ timeout: 20000 })
  await button('Save new version').click()
  await expect(page.locator('.editor')).toBeVisible()
  await button('Source citations').click()
  await page.getByRole('button', { name: 'View excerpt · v1' }).first().click()
  await expect(page.getByRole('dialog').locator('pre')).toContainText(text)
  await button('Close dialog').click()
  await button('Workspace menu').click()
  await link('Project dashboard').click()
  await link('Evidence changes').click()
  await button('Find supported changes').click()
  await expect(page.getByText('No unambiguous messaging change for this graph.')).toBeVisible()
  await expect(button('Approve evidence changes')).toHaveCount(0)
  expect(errors).toEqual([])
})

import { expect, test } from '@playwright/test'

test('scoped AI edits, impact, selective approval and rejection on a saved graph', async ({ page }) => {
  test.skip(process.env.E2E_OLLAMA !== 'true', 'Requires enabled local Ollama')
  test.setTimeout(360000)
  const btn = (name: string) => page.getByRole('button', { name, exact: true })
  const link = (name: string) => page.getByRole('link', { name, exact: true })
  const errors: string[] = []
  page.on('pageerror', (err) => errors.push(err.message))
  await page.goto('/')
  await btn('Try demo').click()
  await expect(page.locator('.editor .tile')).toHaveCount(7)
  async function modify(text: string) {
    await btn('AI assistant').first().click()
    await link('Modify with AI').click()
    await page.getByLabel('Requested change').fill(text)
    await btn('Propose changes').click()
    await expect(page.getByText('Deterministic impact').or(page.getByRole('alert')).first()).toBeVisible({
      timeout: 140000,
    })
    await expect(page.getByRole('alert')).toHaveCount(0)
  }
  await modify('Add Redis caching to Order Service.')
  await expect(page.getByLabel('Original architecture').locator('.tile')).toHaveCount(7)
  await expect(page.getByLabel('Proposed architecture').locator('.tile')).toHaveCount(8)
  await expect(page.locator('.react-flow__node.added')).toHaveCount(1)
  await expect(page.locator('.react-flow__edge.added')).toHaveCount(1)
  await expect(page.locator('.react-flow__node.added .tile')).toHaveCSS('border-top-color', 'rgb(8, 126, 89)')
  await expect(page.getByText('Web Client → API Gateway → Order Service')).toHaveCount(2)
  const decision = page.getByRole('checkbox', { name: /Add Decision/i })
  await decision.click()
  await expect(decision).not.toBeChecked()
  await expect(page.getByText('2 of 3 selected')).toBeVisible()
  await page.evaluate(() => document.fonts.ready)
  await page.evaluate(() => window.scrollTo(0, 0))
  await page.screenshot({ path: 'test-results/change-review.png', fullPage: true })
  const saved = page.waitForResponse((r) => r.url().endsWith('/accept'))
  await btn('Accept selected changes').click()
  await btn('Save new version').click()
  const response = await saved
  expect(response.status()).toBe(200)
  const head = await response.json()
  expect(head.version.graph.decisions).toHaveLength(0)
  expect(head.branch.revision).toBe(1)
  await expect(page.locator('.editor .tile')).toHaveCount(8)
  await modify('Replace RabbitMQ with Kafka.')
  await expect(page.locator('.react-flow__node.modified')).toHaveCount(2)
  await expect(page.locator('.react-flow__node.modified .tile').first()).toHaveCSS(
    'border-top-color',
    'rgb(173, 101, 3)',
  )
  await expect(page.getByText('Potentially broken dependencies')).toBeVisible()
  await btn('Reject proposal').click()
  await btn('Confirm rejection').click()
  await expect(page.getByText('Proposal rejected')).toBeVisible()
  await link('Workspace').click()
  await expect(page.locator('.editor .tile').getByText('RabbitMQ')).toHaveCount(1)
  await modify('Remove Orders DB.')
  await expect(page.locator('.react-flow__node.removed')).toHaveCount(1)
  await expect(page.locator('.react-flow__node.removed .tile')).toHaveCSS(
    'border-top-color',
    'rgb(187, 53, 63)',
  )
  await page.setViewportSize({ width: 390, height: 844 })
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  await btn('Reject proposal').click()
  await btn('Confirm rejection').click()
  await expect(page.getByText('Proposal rejected')).toBeVisible()
  expect(errors).toEqual([])
})

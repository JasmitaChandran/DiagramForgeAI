import { expect, test, type Page } from '@playwright/test'
import { readFile } from 'node:fs/promises'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const select = (page: Page, name: string) => page.getByRole('combobox', { name, exact: true })

async function openDemo(page: Page, section: string) {
  await page.goto('/')
  await button(page, 'Try demo').click()
  await expect(page.locator('.editor .tile')).toHaveCount(7)
  await button(page, 'Workspace menu').click()
  await page.getByRole('link', { name: section, exact: true }).click()
  await expect(page.getByRole('heading', { name: section, exact: true })).toBeVisible()
}

test('configuration uploads, manual mapping, secret redaction and reviewed drift approval', async ({
  page,
}) => {
  await openDemo(page, 'Architecture drift')
  const marker = 'redact-' + Date.now()
  await page.getByLabel('Configuration files').setInputFiles({
    name: 'compose.yml',
    mimeType: 'application/yaml',
    buffer: Buffer.from(
      [
        'services:',
        '  orders-app:',
        '    ports: ["18080:8080"]',
        '    depends_on: [new-worker]',
        '    environment:',
        '      DB_PASSWORD: ' + marker,
        '  new-worker:',
        '    image: postgres:17',
      ].join('\n'),
    ),
  })
  await button(page, 'Compare configuration').click()
  await expect(page.getByRole('heading', { name: 'Drift findings' })).toBeVisible()
  await page.getByText('Extracted configuration facts', { exact: true }).click()
  await expect(page.getByText(/18080\/tcp/)).toBeVisible()
  await expect(page.getByText(marker, { exact: false })).toHaveCount(0)
  await page.getByText('Map architecture components', { exact: true }).click()
  await select(page, 'Map Order Service').selectOption('orders-app')
  await button(page, 'Compare configuration').click()
  await expect(page.getByText('Mapped intended component to a configuration entity.')).toBeVisible()
  await page.getByText('Map architecture components', { exact: true }).click()
  await page.getByText('Extracted configuration facts', { exact: true }).click()
  await page
    .getByLabel('Configuration comparison', { exact: true })
    .screenshot({ path: 'test-results/drift-report.png' })
  await page
    .locator('.finding')
    .filter({ hasText: 'Additional Service' })
    .filter({ hasText: 'new-worker' })
    .getByRole('checkbox')
    .check()
  await button(page, 'Create drift proposal (1)').click()
  await expect(page.getByRole('heading', { name: 'Drift proposal review' })).toBeVisible()
  const proposed = page.getByLabel('Proposed architecture', { exact: true })
  await expect(proposed.getByText('new-worker', { exact: true })).toBeVisible()
  await expect(page.getByLabel('Original architecture', { exact: true }).getByText('new-worker')).toHaveCount(
    0,
  )
  await button(page, 'Apply drift proposal').click()
  await button(page, 'Apply proposal').click()
  await expect(page.getByText('Drift proposal applied')).toBeVisible()
  await page.reload()
  await expect(page.getByRole('button', { name: /main · Accepted/ })).toBeVisible()
})

test('persistent request flow, playback, simulated fallback and Mermaid download', async ({ page }) => {
  await openDemo(page, 'Request flows')
  await page.getByLabel('Workflow name').fill('Send notification')
  await button(page, 'Add main step').click()
  await page.getByLabel('Interaction label').first().fill('Submit notification')
  await button(page, 'Add main step').click()
  await button(page, 'Add main step').click()
  await select(page, 'Main step 3').selectOption({ label: 'Order Service → Event Bus · AMQP' })
  await page.getByLabel('Interaction label').nth(2).fill('Publish notification')
  await page.getByLabel('Assumed latency (ms)').nth(2).fill('45')
  await button(page, 'Add branch').click()
  await page.getByLabel('Branch name').fill('Keep request for later')
  await select(page, 'Trigger').selectOption('ON_FAILURE')
  await select(page, 'Fork at main step').selectOption('2')
  await button(page, 'Add branch 1 step').click()
  await button(page, 'Save workflow').click()
  await expect(page.getByText('Workflow saved')).toBeVisible()
  await page.reload()
  await button(page, 'Send notification').click()
  await button(page, 'Preview playback').click()
  await expect(page.getByText('Step 1 of 3 · Submit notification')).toBeVisible()
  await button(page, 'Play').click()
  await expect(page.getByText(/Step 2 of 3/)).toBeVisible()
  await button(page, 'Pause').click()
  await button(page, 'Next').click()
  await expect(page.getByText('Assumed latency · 45 ms')).toBeVisible()
  await expect(page.getByText(/AMQP · Event Driven/)).toBeVisible()
  await expect(page.locator('.explore-canvas .react-flow__edge.animated')).toHaveCount(1)
  await page
    .getByRole('region', { name: 'Request flow playback' })
    .screenshot({ path: 'test-results/request-flow.png' })
  const file = page.waitForEvent('download')
  await button(page, 'Export Mermaid').click()
  const downloaded = await file
  expect(downloaded.suggestedFilename()).toBe('Send notification.mmd')
  const content = await readFile((await downloaded.path())!, 'utf8')
  expect(content).toContain('sequenceDiagram')
  expect(content).toContain('-)')
  expect(content).toContain('else Failure at step 3')
  await page.getByText('Failure scenario', { exact: true }).click()
  await select(page, 'Fault target').selectOption({ label: 'Order Service → Event Bus · AMQP' })
  await button(page, 'Preview playback').click()
  await expect(page.getByText(/Step 1 of 3/)).toBeVisible()
  await button(page, 'Next').click()
  await button(page, 'Next').click()
  await expect(page.getByText(/Simulation · Unavailable/)).toBeVisible()
  await expect(button(page, 'Next')).toBeDisabled()
  await button(page, 'Keep request for later · Follow failure path').click()
  await expect(page.getByText(/Step 3 of 3 · Call Orders DB/)).toBeVisible()
  await page.setViewportSize({ width: 390, height: 844 })
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
})

import { expect, test, type Page } from '@playwright/test'
import { readFile } from 'node:fs/promises'

const btn = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
async function open(page: Page) {
  await page.goto('/')
  await btn(page, 'Try demo').click()
  await expect(page.locator('.editor .tile')).toHaveCount(7)
  await btn(page, 'Workspace menu').click()
  await page.getByRole('link', { name: 'Documentation', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Document preview' })).toBeVisible()
  return page.getByLabel('Saved architecture version')
}

test('versioned documentation, section selection, export actions and JSON round trip', async ({
  page,
  context,
}) => {
  test.setTimeout(100000)
  await context.grantPermissions(['clipboard-read', 'clipboard-write'])
  const version = await open(page)
  const initial = await version.inputValue()
  await btn(page, 'Edit requirements').click()
  await page
    .getByRole('textbox', { name: 'Functional requirements', exact: true })
    .fill('Record successful orders <script>unsafe()</script>')
  await page
    .getByRole('textbox', { name: 'Non-functional requirements', exact: true })
    .fill('Record recovery expectations')
  await btn(page, 'Save requirements').click()
  await expect(page.getByText('Requirements saved in a new version')).toBeVisible()
  const head = await version.inputValue()
  expect(head).not.toBe(initial)
  await expect(page.getByText(/Record successful orders/)).toBeVisible()
  await version.selectOption(initial)
  await expect(page.getByText(/Record successful orders/)).toHaveCount(0)
  await version.selectOption(head)
  await expect(page.getByText(/Record successful orders/)).toBeVisible()
  await page.getByText('Select sections', { exact: false }).first().click()
  await page.getByRole('checkbox', { name: 'Technology stack', exact: true }).uncheck()
  await expect(page.getByRole('heading', { name: 'Technology stack', exact: true })).toHaveCount(0)
  await btn(page, 'Copy to clipboard').click()
  await expect(page.getByText('Copied to clipboard')).toBeVisible()
  const clipboard = await page.evaluate(() => navigator.clipboard.readText())
  expect(clipboard).toContain(head)
  expect(clipboard).not.toContain('## Technology stack')
  expect(clipboard).not.toContain('<script>')
  await page.getByText('Select sections', { exact: false }).first().click()
  const preview = page.getByRole('article', { name: 'Documentation preview' })
  await preview.scrollIntoViewIfNeeded()
  await page.screenshot({ path: 'test-results/documentation-preview.png' })
  const format = page.getByLabel('Export format')
  async function file(id: string, name: string) {
    await format.selectOption(id)
    const waiting = page.waitForEvent('download')
    await btn(page, 'Download ' + name).click()
    const file = await waiting
    expect(file.suggestedFilename()).toContain(head)
    return readFile((await file.path())!)
  }
  const markdown = await file('MARKDOWN', 'Markdown')
  expect(markdown.toString()).toContain('Functional requirements')
  for (const [id, name] of [
    ['MERMAID', 'Mermaid'],
    ['PLANTUML', 'PlantUML'],
    ['SVG', 'SVG'],
    ['HTML', 'HTML'],
  ]) {
    const content = (await file(id, name)).toString()
    expect(content).toContain(head)
    expect(content).not.toContain('<script>')
    if (id === 'HTML') {
      const printable = await context.newPage()
      await printable.setContent(content)
      const pdf = await printable.pdf({ format: 'A4', printBackground: true })
      expect(pdf.subarray(0, 5).toString()).toBe('%PDF-')
      await printable.close()
    }
  }
  const png = await file('PNG', 'PNG')
  expect([...png.subarray(0, 8)]).toEqual([137, 80, 78, 71, 13, 10, 26, 10])
  await btn(page, 'Copy to clipboard').click()
  await expect
    .poll(async () =>
      page.evaluate(async () => (await navigator.clipboard.read()).flatMap((item) => item.types)),
    )
    .toContain('image/png')
  await format.selectOption('PDF')
  await btn(page, 'Print / Save as PDF').click()
  await expect(page.getByText('Print dialog opened')).toBeVisible()
  const json = await file('JSON', 'JSON')
  expect(JSON.parse(json.toString()).versionId).toBe(head)
  await page.getByText('Export history', { exact: true }).click()
  await expect(page.locator('.docs-card li').filter({ hasText: /JSON · Download/ })).toContainText(head)
  await page
    .getByLabel('DiagramForge JSON file')
    .setInputFiles({ name: 'round-trip.json', mimeType: 'application/json', buffer: json })
  await btn(page, 'Import as new architecture').click()
  await btn(page, 'Import JSON').click()
  await expect(page.locator('.editor .tile')).toHaveCount(7)
  await btn(page, 'Workspace menu').click()
  await page.getByRole('link', { name: 'Documentation', exact: true }).click()
  await expect(page.getByText(/Record successful orders/)).toBeVisible()
})

test('live local documentation commentary uses the saved version and constrained prose', async ({ page }) => {
  test.skip(process.env.E2E_OLLAMA !== 'true', 'Requires local Ollama')
  test.setTimeout(120000)
  await open(page)
  await btn(page, 'Evidence, simulation and commentary').click()
  await page.getByLabel('Component to explain').selectOption({ label: 'Order Service' })
  await btn(page, 'Generate commentary').click()
  await expect(page.getByText(/qwen3:4b-instruct · prompt v6/)).toBeVisible({ timeout: 90000 })
  await expect(page.getByText(/The selected component (has|lists|declares)/)).toBeVisible()
  const project = new URL(page.url()).hash.split('/')[2]
  const token = await page.evaluate(
    () => JSON.parse(sessionStorage.getItem('df-session')!).accessToken as string,
  )
  const headers = { Authorization: 'Bearer ' + token }
  const documents = '/api/v1/projects/' + project + '/documents'
  const uploaded = await page.request.post(documents, {
    headers,
    data: {
      title: 'Delivery evidence',
      content: 'Checkout delivery requires recoverable notification queues.',
    },
  })
  expect(uploaded.ok()).toBeTruthy()
  const document = await uploaded.json()
  await expect
    .poll(
      async () => (await (await page.request.get(documents + '/' + document.id, { headers })).json()).state,
      { timeout: 25000 },
    )
    .toBe('INDEXED')
  await page.getByLabel('Evidence query').fill('recoverable notification queues')
  await btn(page, 'Retrieve evidence').click()
  await expect(page.getByText(/Retrieved evidence · review applicability/)).toBeVisible({ timeout: 20000 })
  await expect(page.getByText(/Checkout delivery requires recoverable notification queues/)).toBeVisible()
  await page.getByLabel('Fault target').selectOption({ label: 'Web Client → API Gateway · HTTPS' })
  await btn(page, 'Include simulation').click()
  await expect(page.getByText(/Simulated Network Timeout · Web Client/)).toBeVisible()
})

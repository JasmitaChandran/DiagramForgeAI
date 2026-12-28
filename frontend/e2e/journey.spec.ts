import { test, expect } from '@playwright/test'

test('the guided plan keeps every original tool available and does not disturb an active request', async ({
  page,
}) => {
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const link = (name: string) => page.getByRole('link', { name, exact: true })
  const plan = page.getByRole('navigation', { name: 'Project steps' })
  await page.goto('/')
  await button('Try demo').click()
  await button('Workspace menu').click()
  await link('Project dashboard').click()
  await expect(plan.locator('li')).toHaveCount(6)
  await expect(plan.locator('[aria-current=step]')).toContainText('Edit and save')
  await expect(link('Modify with AI')).toHaveCount(0)
  await link('Generate with AI').click()
  await expect(plan.locator('[aria-current=step]')).toContainText('Create a diagram')
  await button('Basic flow').click()
  const field = page.getByLabel('System requirements')
  await expect(field).toBeFocused()
  const prompt = await field.inputValue()
  await page.getByLabel('Architecture style').selectOption('EVENT_DRIVEN')
  await page.screenshot({ path: 'test-results/write-requirements.png' })
  const before = page.url()
  await button('All tools').click()
  await expect(plan).toHaveCount(0)
  expect(page.url()).toBe(before)
  const tools: Record<string, string> = {
    Dashboard: 'dashboard',
    'Knowledge base': 'knowledge',
    Workspace: 'editor',
    'Generate with AI': 'generate',
    'Modify with AI': 'modify',
    'Request flows': 'workflows',
    'Health report': 'health',
    'Failure simulation': 'simulation',
    'Requirements compliance': 'compliance',
    'Architecture drift': 'drift',
    'Evidence changes': 'ground',
    'Version history': 'history',
    Comparison: 'compare',
    'Decision records': 'decisions',
    Documentation: 'documentation',
    Settings: 'settings',
  }
  for (const [label, route] of Object.entries(tools)) {
    const item = page.locator('.sidebar').getByRole('link', { name: label, exact: true })
    await expect(item).toBeVisible()
    await expect(item).toHaveAttribute('href', new RegExp('^#/' + route + '/'))
  }
  await expect(field).toHaveValue(prompt)
  await expect(page.getByLabel('Architecture style')).toHaveValue('EVENT_DRIVEN')
  await link('Knowledge base').click()
  await expect(link('Continue to diagram')).toHaveCount(0)
  await expect(page.getByRole('heading', { name: 'Knowledge base', exact: true })).toBeVisible()
  await page.reload()
  await expect(button('All tools')).toHaveAttribute('aria-pressed', 'true')
  await button('Guided').click()
  await link('Continue to diagram').click()
  await expect(field).toHaveValue(prompt)
  await expect(page.getByLabel('Architecture style')).toHaveValue('EVENT_DRIVEN')
  await page.reload()
  await expect(field).toHaveValue(prompt)
  await expect(button('Guided')).toHaveAttribute('aria-pressed', 'true')
  await button('New project').click()
  await page.getByLabel('Project name').fill('Other project')
  await button('Create project').click()
  await page.getByRole('link', { name: /Write requirements/ }).click()
  await expect(field).toHaveValue('')
  await expect(page.getByLabel('Architecture style')).toHaveValue('AUTO')
  await page.getByLabel('Switch project').selectOption({ label: 'Demo project' })
  await expect(field).toHaveValue(prompt)
  await expect(page.getByLabel('Architecture style')).toHaveValue('EVENT_DRIVEN')
})

test('follow a saved diagram through playback, health and documentation', async ({ page }) => {
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const link = (name: string) => page.getByRole('link', { name, exact: true })
  await page.goto('/')
  await button('Try demo').click()
  await expect(page.getByText(/Step 3 of 6/)).toBeVisible()
  await link('Trace a request').click()
  await button('Use suggested path').click()
  await button('Preview playback').click()
  await expect(page.getByRole('region', { name: 'Request flow playback' })).toBeVisible()
  await expect(link('Next · Check design')).toHaveCount(0)
  await button('Save workflow').click()
  await link('Next · Check design').click()
  await expect(page.locator('.audit-rule')).toHaveCount(15)
  await link('Next · Export').click()
  await expect(button('Download Markdown')).toBeVisible()
  await expect(page.getByText(/Step 6 of 6/)).toBeVisible()
  await link('Back to dashboard').click()
  await expect(button('New architecture')).toBeVisible()
  await expect(button('Import')).toBeVisible()
})

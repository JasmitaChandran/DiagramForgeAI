import { test, expect } from '@playwright/test'
import { writeFile } from 'node:fs/promises'

test.use({ actionTimeout: 7000 })

test('audit coverage, editable rubric and isolated simulation across saved versions', async ({ page }) => {
  test.setTimeout(190000)
  const errors: string[] = []
  const advice = new Map()
  page.on('response',async response=>{
    if(response.ok() && response.request().method()==='GET' && /\/jobs\/[a-f0-9-]+$/.test(response.url())) {
      const job=await response.json()
      if(job.result?.advice)advice.set(job.id,job.result)
    }
  })
  page.on('pageerror', (e) => errors.push(e.message))
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const link = (name: string) => page.getByRole('link', { name, exact: true })
  const field = (name: string) =>
    page.getByLabel(name, { exact: true }).or(page.getByRole('combobox', { name, exact: true }))
  await page.goto('/')
  await button('Try demo').click()
  await page.locator('.editor .tile').getByText('Primary DB').click()
  await page.getByText('Runtime metadata', { exact: true }).click()
  await field('Deployment').check()
  await page.getByRole('spinbutton', { name: /replicas/i }).fill('2')
  await field('Availability').check()
  await field('Redundancy').selectOption('ACTIVE_PASSIVE')
  await field('Business workflow').fill('Checkout')
  await button('Save version').click()
  await expect(page.getByText('Version 2 saved')).toBeVisible()
  await button('Workspace menu').click()
  const report = page.waitForResponse((r) => r.url().endsWith('/audit'))
  await link('Health report').click()
  const res = await report
  expect(res.status()).toBe(200)
  const audit = await res.json()
  await expect(page.locator('.audit-rule')).toHaveCount(15)
  expect(audit.overall.unknownChecks).toBeGreaterThan(0)
  await page.locator('.audit-rule').getByText('Dead-letter handling', { exact: true }).click()
  await expect(page.getByText(/No dead-letter path/).first()).toBeVisible()
  if (process.env.E2E_OLLAMA === 'true') {
    await button('Explain with local AI').first().click()
    await expect(
      page.locator('.assessment-advice').or(page.locator('.explain-action [role=status]')).first(),
    ).toBeVisible({ timeout: 135000 })
    await expect(page.locator('.assessment-advice')).toHaveCount(1)
  }
  await page.evaluate(() => window.scrollTo(0, 0))
  await page.screenshot({ path: 'test-results/audit.png', fullPage: true })
  await page.getByText('Scoring formula and rule settings').click()
  await expect(page.getByText(/passing weight/)).toBeVisible()
  await page.getByRole('spinbutton', { name: 'Dead-letter handling' }).fill('0')
  await field('Maximum fan-out').fill('1')
  await button('Apply settings').click()
  await expect(page.locator('.audit-rule').filter({ hasText: 'Dead-letter handling' })).toContainText(
    'Disabled',
  )
  await expect(page.locator('.audit-rule').filter({ hasText: 'Service coupling' })).toContainText('Review')
  await link('Failure simulation').click()
  await field('Failure scenario').selectOption('DATABASE_OUTAGE')
  await field('Failure scope').selectOption('REPLICA')
  await expect(field('Compare with').locator('option')).toHaveCount(2)
  await field('Compare with').selectOption('1')
  const request = page.waitForResponse((r) => r.url().endsWith('/simulate'))
  await button('Run simulation').click()
  const sim = await (await request).json()
  await expect(page.locator('.scenario-board')).toHaveCount(2)
  await expect(page.locator('.scenario-board').first().locator('.react-flow__node.DEGRADED')).toHaveCount(4)
  await expect(page.locator('.scenario-board').last().locator('.react-flow__edge.UNKNOWN')).toHaveCount(3)
  await expect(page.getByText('State changes between versions')).toBeVisible()
  await expect(page.getByText(/Checkout/).first()).toBeVisible()
  await page.evaluate(() => window.scrollTo(0, 0))
  await page.screenshot({ path: 'test-results/simulation.png', fullPage: true })
  if(process.env.E2E_OLLAMA==='true'){
    await button('Explain with local AI').first().click()
    await expect(page.locator('.assessment-advice')).toHaveCount(1,{timeout:100000})
    await expect.poll(()=>advice.size).toBe(2)
  }
  await writeFile('test-results/assessment.json', JSON.stringify({ audit, simulation: sim, interpretations:[...advice.values()] }, null, 2) + '\n')
  await field('Failure scope').selectOption('COMPONENT')
  await expect(page.locator('.run-details')).toHaveCount(0)
  await button('Run simulation').click()
  await expect(page.getByText(/Checkout · Blocked/)).toBeVisible()
  await page.setViewportSize({ width: 390, height: 844 })
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  await link('Open workspace').click()
  await expect(page.locator('.editor .tile')).toHaveCount(7)
  await button('Versions').click()
  await expect(page.locator('.history .row')).toHaveCount(2)
  expect(errors).toEqual([])
})

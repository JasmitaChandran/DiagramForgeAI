import { expect, test } from '@playwright/test'
import { readFile } from 'node:fs/promises'

test('static project site works inside a repository path with no API calls', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('request', request => {
    if (request.resourceType() === 'image' && request.url().startsWith('blob:http://127.0.0.1:4182/')) return
    if (!request.url().startsWith('http://127.0.0.1:4182/showcase/') ||
      ['fetch', 'xhr', 'eventsource'].includes(request.resourceType())) errors.push(request.url())
  })
  const button = (name: string) => page.getByRole('button',{ name, exact:true })
  await page.goto('./')
  await expect(page.getByText('Static demo')).toBeVisible()
  if (process.env.VITE_GITHUB_URL)
    await expect(page.getByRole('link',{name:'GitHub'})).toHaveAttribute('href', process.env.VITE_GITHUB_URL)
  const tiles = page.locator('.tile:visible')
  await expect(tiles).toHaveCount(5)
  await page.screenshot({path:'portfolio-results/canvas.png', fullPage:true})
  await button('Use dark theme').click()
  await expect(page.locator('html')).toHaveAttribute('data-theme','dark')
  await button('Use light theme').click()
  const first = tiles.first()
  const start = (await first.boundingBox())!
  await page.mouse.move(start.x+50,start.y+28)
  await page.mouse.down()
  await page.mouse.move(start.x+48,start.y+125,{steps:12})
  await page.mouse.up()
  await expect.poll(async()=> (await first.boundingBox())!.y).toBeGreaterThan(start.y+25)
  await page.locator('.parts button').filter({hasText:'Cache'}).dragTo(page.locator('.drawing .diagram'),{targetPosition:{x:110,y:130}})
  await expect(tiles).toHaveCount(6)
  await page.getByLabel('Display name').fill('Local cache')
  const pending=page.waitForEvent('download')
  await button('JSON').click()
  const file=await pending
  const data=JSON.parse(await readFile(await file.path(),'utf-8'))
  expect(data.graph.nodes.at(-1).displayName).toBe('Local cache')
  const png = page.waitForEvent('download')
  await button('Download PNG').click()
  expect((await readFile(await (await png).path())).subarray(0,8).toString('hex')).toBe('89504e470d0a1a0a')
  await button('Evidence').click()
  await expect(page.getByText(/Recorded AI response/)).toBeVisible()
  await expect(page.getByText(/three retry attempts/).first()).toBeVisible()
  await button('Proposals').click()
  await expect(page.getByText('Template Service Cache',{exact:true})).toBeVisible()
  await button('Original').click()
  await expect(tiles).toHaveCount(7)
  await page.getByLabel('Recorded proposal').selectOption('1')
  await button('Proposed').click()
  await expect(tiles.getByText('Kafka').first()).toBeVisible()
  await button('Failures').click()
  await expect(page.locator('.state.UNAVAILABLE')).toHaveCount(1)
  await button('Two replicas').click()
  await expect(page.locator('.state.DEGRADED')).toHaveCount(5)
  await button('Versions').click()
  await expect(page.getByText('1 → 2')).toBeVisible()
  await expect(tiles).toHaveCount(10)
  await button('Canvas').click()
  await expect(tiles).toHaveCount(6)
  await button('Reset example').click()
  await page.getByLabel('Example architecture').selectOption('1')
  await expect(tiles).toHaveCount(2)
  await page.setViewportSize({width:390,height:844})
  for (const tab of ['Canvas','Evidence','Proposals','Failures','Versions']) {
    await button(tab).click()
    if (tab==='Canvas') {
      await expect(button('Versions')).toBeInViewport({ratio:1})
      await expect(tiles.last()).toBeInViewport({ratio:0.98})
      await page.screenshot({path:'portfolio-results/mobile.png',fullPage:true})
    }
    await expect.poll(()=>page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  }
  expect(errors).toEqual([])
})

import { afterEach, beforeEach, expect, test, vi } from 'vitest'

beforeEach(() => {
  vi.stubGlobal('sessionStorage', { getItem: () => null })
  vi.stubGlobal('localStorage', { getItem: () => null })
})
afterEach(() => vi.unstubAllGlobals())

test('follows the next workflow page and preserves existing filters', async () => {
  const { pages } = await import('./state')
  const first = Array.from({ length: 100 }, (_, i) => i)
  const request = vi
    .fn()
    .mockResolvedValueOnce(Response.json(first))
    .mockResolvedValueOnce(Response.json([100]))
  vi.stubGlobal('fetch', request)
  expect(await pages<number>('/workflows?branch=main')).toEqual([...first, 100])
  expect(request.mock.calls.map(([url]) => url)).toEqual([
    '/api/v1/workflows?branch=main&offset=0',
    '/api/v1/workflows?branch=main&offset=100',
  ])
})

test('surfaces a refused job with the server delay without automatically resubmitting', async () => {
  const { api } = await import('./state')
  const request = vi
    .fn()
    .mockResolvedValue(Response.json({ status: 429 }, { status: 429, headers: { 'Retry-After': '5' } }))
  vi.stubGlobal('fetch', request)
  await expect(api('/projects/fixture/jobs', 'POST', {})).rejects.toMatchObject({
    status: 429,
    message: 'Request limit reached. Retry in 5 seconds.',
  })
  expect(request).toHaveBeenCalledTimes(1)
})

import { afterEach, expect, it, vi } from 'vitest'
import { checkService, services } from './services'

afterEach(() => vi.unstubAllGlobals())

it('reads the version from the matching gateway route', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json({ service: 'architecture-service', version: '0.1.0' }))
  vi.stubGlobal('fetch', fetch)
  await expect(checkService(services[1])).resolves.toBe('0.1.0')
  expect(fetch).toHaveBeenCalledWith('/api/v1/architecture/status', expect.any(Object))
})

it.each([
  [503, { status: 503 }],
  [200, { service: 'wrong', version: '0.1.0' }],
  [200, { service: 'api-gateway', version: '' }],
  [200, null],
] as const)('does not report invalid responses as online (%s, %j)', async (status, body) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(body, { status })))
  await expect(checkService(services[0])).rejects.toThrow()
})

import { BookOpen, Boxes, Route, Sparkles } from 'lucide-react'
import { create } from 'zustand'

export const services = [
  {
    id: 'gateway', artifact: 'api-gateway', title: 'API Gateway', icon: Route,
    port: 8080, stack: 'Spring Cloud Gateway',
    description: 'Checks bearer tokens, applies shared request limits and routes calls to the three backend services.',
  },
  {
    id: 'architecture', artifact: 'architecture-service', title: 'Architecture', icon: Boxes,
    port: 8081, stack: 'Spring Data JPA',
    description: 'Owns accounts, projects and immutable graph snapshots. Runs analysis jobs against saved versions.',
  },
  {
    id: 'ai', artifact: 'ai-orchestration-service', title: 'AI Orchestration', icon: Sparkles,
    port: 8082, stack: 'Spring AI · Ollama',
    description: 'Tracks asynchronous jobs and streams progress. Local Qwen drafts require the optional model runtime.',
  },
  {
    id: 'knowledge', artifact: 'knowledge-service', title: 'Knowledge', icon: BookOpen,
    port: 8083, stack: 'Spring AI · pgvector',
    description: 'Stores project documents and builds a PostgreSQL full-text index. Vector retrieval is planned.',
  },
] as const

export type Service = (typeof services)[number]
export type Id = Service['id']
export type State = 'Checking' | 'Online' | 'Unreachable'
export type Probe = { state: State; version?: string }
export const pathFor = (id: Id) => '/api/v1/' + id + '/status'

export const useSelection = create<{ id: Id; select: (id: Id) => void }>(set => ({
  id: 'gateway',
  select: (id) => set({ id }),
}))

export async function checkService(service: Service): Promise<string> {
  const response = await fetch(pathFor(service.id), {
    headers: { Accept: 'application/json' },
    signal: AbortSignal.timeout(6000),
    cache: 'no-store',
  })
  if (!response.ok) throw new Error('HTTP ' + response.status)
  const payload: unknown = await response.json()
  if (!payload || typeof payload !== 'object' ||
      !('service' in payload) || payload.service !== service.artifact ||
      !('version' in payload) || typeof payload.version !== 'string' || !payload.version.trim()) {
    throw new Error('Unexpected status response')
  }
  return payload.version
}

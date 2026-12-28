import { create } from 'zustand'
import { QueryClient, useQuery } from '@tanstack/react-query'
import type { Architecture, DocumentInfo, Project, Summary, Issue } from './graph'
import { template, templates, uuid, title } from './graph'

export const cache = new QueryClient({
  defaultOptions: { queries: { retry: false, refetchOnWindowFocus: false, staleTime: 15000 } },
})
type Session = { accessToken: string; email: string; demo: boolean; expires: number }
type Question = { text: string; action: string; done: (answer: boolean) => void }
type State = {
  session: Session | null
  guided: boolean
  dark: boolean
  snap: boolean
  minimap: boolean
  dirty: boolean
  toast: string
  question: Question | null
}
export const useApp = create<State>(() => ({
  session: import.meta.env.MODE === 'portfolio' ? null : JSON.parse(sessionStorage.getItem('df-session') || 'null'),
  guided: localStorage.getItem('df-guided') !== 'false',
  dark: localStorage.getItem('df-dark') === 'true',
  snap: localStorage.getItem('df-snap') !== 'false',
  minimap: localStorage.getItem('df-minimap') !== 'false',
  dirty: false,
  toast: '',
  question: null,
}))
export const set = useApp.setState
export function preference(key: 'guided' | 'dark' | 'snap' | 'minimap', value: boolean) {
  localStorage.setItem('df-' + key, String(value))
  set({ [key]: value })
}
let timer = 0
export function notify(message: string) {
  clearTimeout(timer)
  set({ toast: message })
  timer = window.setTimeout(() => set({ toast: '' }), 4500)
}
export const ask = (text: string, action = 'Discard changes') =>
  new Promise<boolean>((done) => set({ question: { text, action, done } }))
export const go = (path: string) => {
  location.hash = '/' + path
}
export const base = (project: string) => '/projects/' + project
export const collection = (project: string) => base(project) + '/architectures'
export const resource = (p: string, a: string) => collection(p) + '/' + a
export function logout(destination: '' | 'login' = '') {
  sessionStorage.removeItem('df-session')
  Object.keys(sessionStorage)
    .filter((k) => k.startsWith('df-job-'))
    .forEach((k) => sessionStorage.removeItem(k))
  set({ session: null, dirty: false })
  cache.clear()
  go(destination)
}
export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message)
  }
}
export async function api<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const session = useApp.getState().session
  const response = await fetch('/api/v1' + path, {
    method,
    headers: {
      ...(session && !path.startsWith('/auth/') ? { Authorization: 'Bearer ' + session.accessToken } : {}),
      ...(body === undefined || body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
    },
    body: body instanceof FormData ? body : JSON.stringify(body),
    signal: AbortSignal.timeout(15000),
  })
  if (response.status === 204) return undefined as T
  const data = await response.json().catch(() => null)
  if (!response.ok) {
    const status = response.status
    const messages: Record<number, string> = {
      400: 'Check the required fields and data format.',
      401: path.startsWith('/auth/')
        ? 'Incorrect email or password.'
        : 'Your session expired. Sign in again.',
      403: 'Access denied.',
      404: 'This resource is missing or private.',
      409: path.startsWith('/auth/')
        ? 'This email is already registered.'
        : 'A newer version exists. Reload before saving again.',
      413: 'This file is too large.',
      422: 'The graph contains invalid data.',
      429: 'Request limit reached. Retry in ' + (response.headers.get('Retry-After') || 60) + ' seconds.',
      503: 'Service unavailable. Try again shortly.',
    }
    if (status === 401 && session && !path.startsWith('/auth/') && session === useApp.getState().session)
      set({ session: { ...session, expires: 0 } })
    throw new ApiError(
      data?.issues?.map((i: Issue) => title(i.code)).join(', ') ||
        messages[status] ||
        'The request failed. Please retry.',
      status,
    )
  }
  if (data === null) throw Error('Invalid response from the gateway.')
  return data
}
export async function authenticate(mode: 'login' | 'register' | 'demo', email = '', password = '') {
  const demo = mode === 'demo'
  if (demo) {
    email = uuid() + '@example.invalid'
    password = uuid() + uuid()
  }
  const token = await api<{ accessToken: string; expiresIn: number }>(
    '/auth/' + (demo ? 'register' : mode),
    'POST',
    { email, password },
  )
  const session = {
    accessToken: token.accessToken,
    demo,
    email,
    expires: Date.now() + token.expiresIn * 1000,
  }
  cache.clear()
  sessionStorage.setItem('df-session', JSON.stringify(session))
  set({ session })
  if (demo) {
    const project = await api<Project>('/projects', 'POST', { name: 'Demo project' })
    const architecture = await api<Architecture>(collection(project.id) + '/import', 'POST', {
      schemaVersion: 1,
      name: templates[0],
      description: 'Request routing, storage and messaging',
      graph: template(),
    })
    await cache.invalidateQueries({ queryKey: ['/projects'] })
    cache.setQueryData([resource(project.id, architecture.id)], architecture)
    go('editor/' + project.id + '/' + architecture.id)
  } else go('dashboard')
}
export const message = (e: unknown) =>
  e instanceof TypeError
    ? 'Unable to reach the service. Check your connection.'
    : e instanceof Error
      ? e.message
      : 'Something went wrong.'
export async function pages<T>(path: string) {
  const result: T[] = []
  for (;;) {
    const page = await api<T[]>(path + (path.includes('?') ? '&' : '?') + 'offset=' + result.length)
    result.push(...page)
    if (page.length < 100) return result
  }
}
export function useList<T>(path: string, enabled = true) {
  return useQuery({ queryKey: [path], queryFn: () => pages<T>(path), enabled })
}
export const useProjects = () => useList<Project>('/projects')
export const useArchitectures = (p: string) => useList<Summary>(collection(p), !!p)
export function useDocuments(p: string) {
  const path = base(p) + '/documents'
  return useQuery({
    queryKey: [path],
    queryFn: () => pages<DocumentInfo>(path),
    enabled: !!p,
    refetchInterval: (q) => (q.state.data?.some((d) => d.state === 'QUEUED') ? 2500 : false),
  })
}
export function download(name: string, body: string | Blob, type = 'application/json') {
  const link = document.createElement('a')
  const url = URL.createObjectURL(body instanceof Blob ? body : new Blob([body], { type }))
  link.href = url
  link.download = name
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
